package com.reau.app.debug

import com.reau.app.pod.AndroidPodTransport
import com.reau.app.pod.PodBottom
import com.reau.app.pod.PodClockFormat
import com.reau.app.pod.PodDistance
import com.reau.app.pod.PodDropCause
import com.reau.app.pod.PodGatt
import com.reau.app.pod.PodManeuverMap
import com.reau.app.pod.PodProtocol
import com.reau.app.pod.PodReply
import com.reau.app.pod.PodRxPath
import com.reau.app.pod.PodScreen
import com.reau.app.pod.PodStore
import com.reau.app.pod.PodTransport
import com.reau.app.pod.PodUnit
import com.reau.app.pod.PodWriteKind
import java.time.LocalTime
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

/** Where the lab's link to the pod stands. */
enum class PodLabStage { IDLE, SCANNING, FOUND, CONNECTING, READY, ENDED }

/** What the lab screen draws. Every line is text of the lab's own; the pod's address is never in any of them. */
data class PodLabState(
    val stage: PodLabStage = PodLabStage.IDLE,
    /** What the store knows of the pod ([PodStore.describe]). */
    val known: String = "",
    /** Whether a pod is kept: then a scan looks only for it, and another is found only after "Forget the pod". */
    val kept: Boolean = false,
    /** How many other devices that offer the pod's service a scan has seen: a count, never a name. */
    val others: Int = 0,
    /** The characteristic's properties, once the services were found. */
    val properties: String? = null,
    /** The descriptors the characteristic has, once the services were found. */
    val descriptors: String? = null,
    /** What was heard from the pod, newest first, each with the path it came by. */
    val heard: List<String> = emptyList(),
    /** What the lab sent and what the link did, newest first. */
    val notes: List<String> = emptyList(),
)

/**
 * The state of the pod's lab screen and what its buttons do, over a [PodTransport] (the real one on the phone, a fake in the tests): a scan, a connection,
 * the PIN, a frame of test, and what comes back with the path it came by (a notification, or a write to the phone's own server). It sends only when asked:
 * it keeps no keepalive and no session, which is [com.reau.app.pod.PodSession]'s. The pod ends the link by itself a few seconds after the last frame, so a frame
 * is sent soon after the link is up. The lab never writes the pod's address into a line; [PodStore.describe] is all it says of it.
 */
@Suppress("TooManyFunctions") // one small function per button of the screen and per event of the transport
class PodLabModel(
    private val transport: PodTransport,
    private val store: PodStore,
    private val stamp: () -> String = { LocalTime.now().withNano(0).toString() },
    private val wallClock: () -> LocalTime = { LocalTime.now() },
    /** The format the pod's clock is set in: the phone's own ([PodClockFormat.ofPhone]), the only source of it. */
    private val clockFormat: () -> PodClockFormat = { PodClockFormat.H24 },
) : PodTransport.Listener, AndroidPodTransport.Observer {
    private val flow = MutableStateFlow(PodLabState(known = store.describe(), kept = store.hasPod))
    val state: StateFlow<PodLabState> = flow

    init {
        transport.listener = this
    }

    private fun stage(new: PodLabStage) = flow.update { it.copy(stage = new, known = store.describe(), kept = store.hasPod) }

    private fun note(text: String) = flow.update { it.copy(notes = (listOf("${stamp()} $text") + it.notes).take(MAX_LINES)) }

    // ---- The buttons ----

    fun scan() {
        stage(PodLabStage.SCANNING)
        note("scan asked")
        transport.startScan()
    }

    fun stopScan() {
        transport.stopScan()
        if (flow.value.stage == PodLabStage.SCANNING) stage(PodLabStage.IDLE)
        note("scan stopped")
    }

    fun connect() {
        stage(PodLabStage.CONNECTING)
        note("connect asked")
        transport.connect()
    }

    fun disconnect() {
        transport.stopScan()
        transport.disconnect()
        stage(PodLabStage.IDLE)
        note("disconnect asked")
    }

    /** Forgets the pod the store kept (the next connection is a new one). */
    fun forget() {
        store.forget()
        flow.update { it.copy(known = store.describe(), kept = store.hasPod) }
        note("the pod was forgotten")
    }

    /** `21 01`: the pod shows its PIN. */
    fun showPin(): Boolean = send("21 01 (show the PIN)", PodProtocol.showPin())

    /** `21 00`: the pod is one that was paired. */
    fun resume(): Boolean = send("21 00 (resume)", PodProtocol.resume())

    /** `03`: the version ping. */
    fun ping(): Boolean = send("03 (version ping)", PodProtocol.pingVersion())

    /** `50`: the pod's clock, set to the phone's time in the phone's own format. */
    fun setClock(): Boolean {
        val now = wallClock()
        val format = clockFormat()
        return send("50 (clock ${now.hour}:${now.minute}, $format)", PodProtocol.setTime(now.hour, now.minute, format))
    }

    /** `20 ...`: the PIN the pod shows; false when it is not 1 to 6 digits. */
    fun sendPin(digits: String): Boolean {
        if (!PodProtocol.isValidPin(digits)) {
            note("the PIN is 1 to ${PodProtocol.PIN_MAX} digits")
            return false
        }
        return send("20 (the PIN)", PodProtocol.pin(digits))
    }

    /** A navigation frame to look at on the pod: a left turn in 200 m, by day, nothing after it. */
    fun sendTestFrame(): Boolean {
        val screen = PodScreen.Nav(PodManeuverMap.TURN_LEFT, PodDistance(TEST_METERS, PodUnit.METERS), 0, false, PodScreen.NO_NEXT, PodBottom.None)
        return send("10 11 (a left turn in $TEST_METERS m)", checkNotNull(PodProtocol.screen(screen)))
    }

    private fun send(what: String, frame: ByteArray): Boolean {
        val started = transport.write(frame)
        note(if (started) "sent $what: ${shown(frame, outgoing = true)}" else "not sent $what: no link, or a write is not over")
        return started
    }

    // ---- What the transport says ----

    override fun onPodFound() {
        stage(PodLabStage.FOUND)
        note("a pod was found")
    }

    override fun onConnected() {
        stage(PodLabStage.READY)
        note("link ready: the pod ends it a few seconds after its last frame")
    }

    override fun onDisconnected(cause: PodDropCause) {
        stage(PodLabStage.ENDED)
        note("link ended: $cause")
    }

    override fun onWritten(ok: Boolean) = note(if (ok) "write done" else "write failed")

    override fun onReceived(bytes: ByteArray) = Unit

    override fun onNote(text: String) = note(text)

    override fun onRx(path: PodRxPath, bytes: ByteArray) {
        val reply = PodProtocol.parse(bytes)
        val line = "${stamp()} [$path] ${shown(bytes, outgoing = false)} (${describe(reply)})"
        flow.update { it.copy(heard = (listOf(line) + it.heard).take(MAX_LINES)) }
        // The pod said it took the PIN (`20 01`): kept as paired, as the projection mode does when the session confirms it ([PodSession.Events.onPaired]).
        if (reply == PodReply.Auth(accepted = true)) paired()
    }

    /** The pod took the PIN: the store keeps it as paired, and the screen says so. */
    private fun paired() {
        transport.confirmPod()
        store.markPaired()
        flow.update { it.copy(known = store.describe(), kept = store.hasPod) }
        note("paired: the pod took the PIN")
    }

    override fun onOthersSeen(count: Int) = flow.update { it.copy(others = count) }

    override fun onCharacteristic(properties: Int, writeKind: PodWriteKind?, descriptors: List<UUID>) {
        flow.update {
            it.copy(
                properties = "${PodGatt.describeProperties(properties)}, write ${writeKind ?: "none"}",
                descriptors = descriptors.joinToString(", ") { id -> id.toString().substring(0, UUID_SHORT) }.ifEmpty { "none" },
                known = store.describe(),
            )
        }
    }

    companion object {
        private const val MAX_LINES = 200
        private const val TEST_METERS = 200
        private const val UUID_SHORT = 8

        /** [bytes] as `21 00 ..`. */
        fun hex(bytes: ByteArray): String = bytes.joinToString(" ") { "%02X".format(it) }

        /**
         * [bytes] as the screen shows them: what identifies something is masked as `**`. The PIN of an outgoing `20` frame (bytes 1 to 6) and the serial of an incoming `30` frame (bytes 1 to 9), and
         * the CRC of both (which is a function of them). Nothing else is.
         */
        fun shown(bytes: ByteArray, outgoing: Boolean): String {
            val op = if (bytes.isEmpty()) -1 else bytes[0].toInt() and 0xFF
            val masked = when {
                outgoing && op == PodProtocol.OP_PIN -> (1..PodProtocol.PIN_MAX) + CRC_BYTES
                !outgoing && op == PodProtocol.RX_SERIAL -> (1..SERIAL_LAST) + CRC_BYTES
                else -> emptyList()
            }
            return bytes.withIndex().joinToString(" ") { (i, b) -> if (i in masked) "**" else "%02X".format(b) }
        }

        /** What the pod's reply means, in words, with no serial in it. */
        fun describe(reply: PodReply): String = if (reply is PodReply.Serial) "Serial" else reply.toString()

        private val CRC_BYTES = listOf(PodProtocol.FRAME_SIZE - 2, PodProtocol.FRAME_SIZE - 1)
        private const val SERIAL_LAST = 9
    }
}
