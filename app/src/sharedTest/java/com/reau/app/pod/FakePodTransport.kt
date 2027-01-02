package com.reau.app.pod

/** A clock that only moves when the test says so. */
class VirtualClock(var nowMs: Long = 0L) {
    fun read(): Long = nowMs
}

/** A frame the fake pod received, with the time it came. */
data class PodRx(val atMs: Long, val bytes: ByteArray) {
    val opcode: Int get() = bytes[0].toInt() and 0xFF
    val second: Int get() = bytes[1].toInt() and 0xFF
    val hex: String get() = bytes.joinToString(" ") { "%02X".format(it) }
}

/**
 * A simple pod of our own and the Bluetooth in front of it, for the tests of [PodSession]: it advertises, takes a connection, checks every frame's
 * CRC (a bad one gets a NACK), answers the handshake and the PIN, draws the screens it is sent and drops the link by itself when no frame comes for
 * [watchdogMs] (and then advertises again at once). A link the phone ends makes it silent until [ignition]. Written from the protocol's facts alone. By default it is more eager
 * than a real one, which is found for a while only ([advertisesForMs]) and keeps a link on which nothing was drawn ([holdsIdleLink]).
 *
 * Everything the transport tells the session is delayed (it is posted, as a real stack does) and delivered by [step], which the test rig calls as the
 * virtual time goes on. The knobs are plain properties.
 */
class FakePodTransport(private val clock: VirtualClock) : PodTransport {
    override var listener: PodTransport.Listener? = null
    override var hasKnownPod: Boolean = false

    /** The phone's Bluetooth: off, nothing is found (the session does not scan then; the knob is read when it starts a search). */
    override var bluetoothOn: Boolean = true

    /** Off, a scan is taken and brings nothing, as on a phone that keeps its results back. */
    override var scanSees: Boolean = true

    /** Off, no pod is kept: any other may be the one found. */
    override var podKept: Boolean = true

    // The pod.
    var advertising = true

    /** How long it can be found after the ignition and after a link it ends, as a real one (some 30 s); null is for ever. */
    var advertisesForMs: Long? = null
    private var adverts = 0
    private var off = false
    var pin = "123456"
    var pairedWith = false
    var watchdogMs = 5_000L

    /** The watchdog counts only on a link on which a screen or a call was drawn: one that got nothing but the handshake stays up. */
    var holdsIdleLink = false
    private var drawn = false
    var answerPin = true
    var answerNav = true

    /** The pod answers the serial request (`30 00`) with [serial]; off, it stays silent. */
    var answerSerial = true
    var serial = "TESTSER01"
    var ackWrites = true
    var failWrites = false
    var nackEverything = false
    var connectDelayMs = 300L
    var scanDelayMs = 200L
    var writeDelayMs = 5L
    var postDelayMs = 2L

    /** A connection that is asked for fails at once (out of range) instead of coming up. */
    var refuseConnect = false

    /** When set, the pod ends each link this long after it came up (a pod that cannot hold a handshake). */
    var dropAfterLinkMs: Long? = null

    /** What comes of asking the phone's radio about a link that is up ([askSignal]), and how long after; null is no answer, which is all there is of a link that is not up. */
    var signal: PodSignal? = PodSignal.HEARD
    var signalDelayMs = 20L

    /** What [confirmPod] does (nothing: this one keeps no pod). */
    var onConfirm: () -> Unit = {}

    override fun confirmPod() = onConfirm()

    /** The virtual time of each [connect], each [startScan], each [startQuietScan] and each [askSignal]. */
    val connectAts = ArrayList<Long>()
    val scanAts = ArrayList<Long>()
    val quietScanAts = ArrayList<Long>()
    val signalAts = ArrayList<Long>()

    // What the pod saw and shows.
    val received = ArrayList<PodRx>()

    /** The virtual time each write was started at (the session's side of the link; [received] is when the pod got them). */
    val writeStarts = ArrayList<Long>()
    var linked = false
        private set
    var showingPin = false
        private set
    var screen: ByteArray? = null
        private set
    var callOverlay = false
        private set
    val connectCalls get() = connects
    var scans = 0
        private set
    var scanning = false
        private set
    var localDisconnects = 0
        private set
    var podDrops = 0
        private set
    private var connects = 0

    /** Counts the connections asked for and ended: one that was ended while under way does not come up. */
    private var dials = 0
    private var lastRxMs = 0L
    private var lastScreenMs = -1L

    private class Event(var atMs: Long, val run: () -> Unit)
    private val events = ArrayList<Event>()

    private fun post(delayMs: Long, run: () -> Unit) {
        events += Event(clock.nowMs + delayMs, run)
    }

    /** The pod's own clock face: no link or no screen written in the last [watchdogMs]. */
    val onClock: Boolean get() = !linked || screen == null

    // ---- PodTransport ----

    override fun startScan() {
        scans++
        scanAts += clock.nowMs
        listen()
    }

    override fun startQuietScan() {
        quietScanAts += clock.nowMs
        listen()
    }

    private fun listen() {
        scanning = true
        if (advertising && !linked) hear()
    }

    private fun hear() {
        post(scanDelayMs) {
            if (scanning && scanSees && advertising && !linked) {
                hasKnownPod = true
                listener?.onPodFound()
            }
        }
    }

    override fun stopScan() {
        scanning = false
    }

    override fun connect() {
        connects++
        connectAts += clock.nowMs
        if (refuseConnect) {
            post(connectDelayMs) { listener?.onDisconnected(PodDropCause.OTHER) }
            return
        }
        if (!advertising || linked) return
        val mine = ++dials
        post(connectDelayMs) {
            if (mine == dials && advertising && !linked) {
                linked = true
                advertising = false
                lastRxMs = clock.nowMs
                showingPin = false
                drawn = false
                listener?.onConnected()
                dropAfterLinkMs?.let { after -> post(after) { dropByPod() } }
            }
        }
    }

    override fun write(frame: ByteArray): Boolean {
        if (!linked) return false
        writeStarts += clock.nowMs
        val copy = frame.copyOf()
        post(writeDelayMs) {
            if (linked) {
                if (failWrites) {
                    listener?.onWritten(false)
                } else {
                    if (ackWrites) listener?.onWritten(true)
                    arrived(copy)
                }
            }
        }
        return true
    }

    override fun askSignal() {
        signalAts += clock.nowMs
        val answer = signal ?: return
        // A question that was not taken is told with no link too.
        post(signalDelayMs) { if (linked || answer == PodSignal.NOT_ASKED) listener?.onSignal(answer) }
    }

    override fun disconnect() {
        dials++
        if (linked) {
            linked = false
            advertising = false
            screen = null
            callOverlay = false
            localDisconnects++
            post(postDelayMs) { listener?.onDisconnected(PodDropCause.LOCAL) }
        }
    }

    // ---- The pod ----

    private fun advertise() {
        val mine = ++adverts
        advertising = !off
        advertisesForMs?.let { ms -> post(ms) { if (mine == adverts) advertising = false } }
    }

    /** Switches the pod on, or off and on: it advertises again. */
    fun ignition() {
        off = false
        advertise()
        if (scanning && !linked) hear()
    }

    /** Switches the pod off: it is not found until [ignition], and the phone takes its link, if there is one, as lost [noticedMs] later. */
    fun ignitionOff(noticedMs: Long = 5_000L) {
        off = true
        advertising = false
        if (linked) post(noticedMs) { loseLink() }
    }

    /** The pod ends the link itself (its watchdog, or the rider switches it off) and advertises again at once. */
    fun dropByPod(advertiseAgain: Boolean = true) {
        if (!linked) return
        linked = false
        if (advertiseAgain) advertise() else advertising = false
        screen = null
        callOverlay = false
        podDrops++
        post(postDelayMs) { listener?.onDisconnected(PodDropCause.POD) }
    }

    /** The link goes away with no callback (the writes after it are refused, and nothing answers [askSignal]). */
    fun silentLoss() {
        linked = false
    }

    /** The link is lost (out of range). */
    fun loseLink() {
        if (!linked) return
        linked = false
        advertise()
        screen = null
        post(postDelayMs) { listener?.onDisconnected(PodDropCause.OTHER) }
    }

    /** The pod says [bytes] to the phone. */
    fun say(bytes: ByteArray) {
        post(postDelayMs) { listener?.onReceived(bytes) }
    }

    private fun arrived(bytes: ByteArray) {
        received += PodRx(clock.nowMs, bytes)
        lastRxMs = clock.nowMs
        if (nackEverything || !PodProtocol.isValid(bytes)) {
            say(PodProtocol.seal(byteArrayOf(PodProtocol.RX_02.toByte())))
            return
        }
        when (bytes[0].toInt() and 0xFF) {
            PodProtocol.OP_HANDSHAKE -> handshake(bytes)
            PodProtocol.OP_PIN -> if (answerPin) say(PodProtocol.seal(byteArrayOf(PodProtocol.RX_AUTH.toByte(), if (pinOk(bytes)) 1 else 0)))
            PodProtocol.OP_PING_VERSION -> say(PodProtocol.seal(byteArrayOf(PodProtocol.RX_VERSION.toByte(), 1, 2, 1)))
            PodProtocol.OP_SERIAL -> if (answerSerial) say(PodProtocol.seal(byteArrayOf(PodProtocol.RX_SERIAL.toByte()) + serial.toByteArray()))
            PodProtocol.OP_SET_TIME -> say(PodProtocol.seal(byteArrayOf(PodProtocol.RX_TIME_ACK.toByte())))
            PodProtocol.OP_NAV -> {
                screen = bytes
                callOverlay = false
                drawn = true
                lastScreenMs = clock.nowMs
                if (answerNav) say(PodProtocol.seal(byteArrayOf(PodProtocol.RX_NAV_ACK.toByte())))
            }
            PodProtocol.OP_CALL -> {
                callOverlay = bytes[1].toInt() == PodCallState.RINGING.code
                drawn = true
            }
        }
    }

    private fun handshake(bytes: ByteArray) {
        if (bytes[1].toInt() == 1) showingPin = true else say(bytes)
    }

    private fun pinOk(bytes: ByteArray): Boolean {
        val typed = bytes.drop(1).take(PodProtocol.PIN_MAX).takeWhile { it.toInt() != 0 }.map { it.toInt().toChar() }.joinToString("")
        val ok = typed == pin
        if (ok) {
            pairedWith = true
            showingPin = false
        }
        return ok
    }

    /** The phone's clock is set back by [ms]: what the pod world has pending (and its watchdog) moves back with it, as if it had happened that much earlier. */
    fun clockSetBack(ms: Long) {
        clock.nowMs -= ms
        events.forEach { it.atMs -= ms }
        lastRxMs -= ms
    }

    /** The time of the next thing that will happen on its own (an event posted, or the watchdog), [Long.MAX_VALUE] when nothing. */
    fun nextEventMs(): Long {
        val posted = events.minOfOrNull { it.atMs } ?: Long.MAX_VALUE
        val watchdog = if (watched) lastRxMs + watchdogMs else Long.MAX_VALUE
        return minOf(posted, watchdog)
    }

    private val watched get() = linked && !off && (drawn || !holdsIdleLink)

    /** Runs what is due at the current virtual time, then the pod's watchdog. */
    fun step() {
        while (true) {
            val due = events.filter { it.atMs <= clock.nowMs }.minByOrNull { it.atMs } ?: break
            events.remove(due)
            due.run()
        }
        if (watched && clock.nowMs - lastRxMs >= watchdogMs) dropByPod()
    }
}
