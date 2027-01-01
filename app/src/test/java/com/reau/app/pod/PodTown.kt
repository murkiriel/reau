package com.reau.app.pod

import com.reau.app.data.KeystoreBackedPrefsTest
import java.time.LocalTime

/** A made-up address of the form [PodStore] takes, put together here because no address is written in the versioned files (PrivacyGuardTest). */
fun townAddress(n: Int): String = List(5) { "AA" }.joinToString(":") + ":0$n"

/** A device near the phone that offers the pod's service. */
class TownDevice(val address: String, var name: String?) {
    var advertising = true

    /** Whether it answers the PIN at all, and the one it takes. */
    var answersPin = true
    var pin = "123456"

    /** How long it takes to answer the PIN (a real one takes some tens of milliseconds). */
    var pinAnswerDelayMs = 0L

    /** It ends each link this long after it came up (a device that does not hold the handshake). */
    var dropAfterMs: Long? = null

    /** A connection to it never comes up. */
    var refuses = false
    var links = 0
    val received = ArrayList<PodRx>()
}

/**
 * Several devices with the pod's service around one phone, for what [PodSession] does before the pod is known: the scan goes through the real [PodGatt.ScanPicker] and the address is kept in the real
 * [PodStore], in the steps [AndroidPodTransport] takes (AndroidPodTransportIsWiredTest holds that one to them). Everything it tells is posted, as a real stack does.
 */
class PodTown(
    private val clock: VirtualClock, val store: PodStore, val devices: List<TownDevice>, left: PodGatt.LeftDevices = PodGatt.LeftDevices(),
    /** What the real one asks [PodPassOver]. */
    private val passedOver: () -> Set<String> = { emptySet() },
) : PodTransport {
    override var listener: PodTransport.Listener? = null
    private val picker = PodGatt.ScanPicker<TownDevice>(left)
    private var scanning = false
    private var told = false
    private var found: TownDevice? = null
    private var foundAtMs: Long? = null
    private var tried: TownDevice? = null
    private var linked: TownDevice? = null
    private var link = 0
    private var nextAdvertMs = 0L

    private class Event(val atMs: Long, val run: () -> Unit)
    private val events = ArrayList<Event>()
    private fun post(delayMs: Long, run: () -> Unit) { events += Event(clock.nowMs + delayMs, run) }

    /** The addresses connected to, in order. */
    val connects = ArrayList<String>()
    val connected: TownDevice? get() = linked

    override val hasKnownPod: Boolean get() = PodGatt.foundIsFresh(foundAtMs, clock.nowMs)
    override val podKept: Boolean get() = store.hasPod

    override fun newSearch() = picker.newSearch()

    override fun podLeft() {
        if (!podKept) tried?.let { picker.left(it.address, clock.nowMs) }
    }

    override fun confirmPod() {
        if (!podKept) tried?.let { store.remember(it.address) }
    }

    override fun podFailed(atPin: Boolean) {
        val device = tried ?: return
        if (podKept) return
        picker.failed(device.address, atPin)
        tried = null
        found = null
        foundAtMs = null
    }

    override fun startScan() {
        picker.newWindow()
        told = false
        scanning = true
        nextAdvertMs = clock.nowMs + ADVERT_MS
    }

    override fun stopScan() {
        scanning = false
    }

    private fun advertise() {
        val now = clock.nowMs
        for (device in devices) {
            if (!device.advertising || device === linked || store.address?.let { it != device.address } == true) continue
            if (device.address in passedOver()) continue
            picker.offer(device.address, device.name, device, now)
        }
        val pick = picker.chosen(now) ?: return
        found = pick.device
        foundAtMs = now
        if (told) return
        told = true
        post(1) { listener?.onPodFound() }
    }

    override fun connect() {
        val device = found ?: return post(1) { listener?.onDisconnected(PodDropCause.OTHER) }
        connects += device.address
        tried = device
        picker.trying(device.address)
        val mine = ++link
        post(CONNECT_MS) {
            if (mine != link) return@post
            if (device.refuses || !device.advertising) return@post listener?.onDisconnected(PodDropCause.OTHER) ?: Unit
            linked = device
            device.links++
            listener?.onConnected()
            device.dropAfterMs?.let { after -> post(after) { if (mine == link) drop() } }
        }
    }

    /** The device ends the link. */
    fun drop() {
        linked = null
        link++
        post(1) { listener?.onDisconnected(PodDropCause.POD) }
    }

    override fun disconnect() {
        linked = null
        link++
    }

    override fun write(frame: ByteArray): Boolean {
        val device = linked ?: return false
        val copy = frame.copyOf()
        val mine = link
        post(WRITE_MS) {
            if (mine != link) return@post
            device.received += PodRx(clock.nowMs, copy)
            listener?.onWritten(true)
            answer(device, copy)?.let { said ->
                val late = if (frame[0].toInt() and 0xFF == PodProtocol.OP_PIN) device.pinAnswerDelayMs else 0L
                if (late == 0L) listener?.onReceived(PodProtocol.seal(said)) else post(late) { if (mine == link) listener?.onReceived(PodProtocol.seal(said)) }
            }
        }
        return true
    }

    private fun answer(device: TownDevice, frame: ByteArray): ByteArray? = when (frame[0].toInt() and 0xFF) {
        PodProtocol.OP_PIN -> if (!device.answersPin) null else byteArrayOf(PodProtocol.RX_AUTH.toByte(), if (frame.contentEquals(PodProtocol.pin(device.pin))) 1 else 0)
        PodProtocol.OP_PING_VERSION -> byteArrayOf(PodProtocol.RX_VERSION.toByte(), 1, 2, 1)
        else -> null
    }

    fun step() {
        if (scanning && clock.nowMs >= nextAdvertMs) {
            nextAdvertMs = clock.nowMs + ADVERT_MS
            advertise()
        }
        while (true) {
            val due = events.filter { it.atMs <= clock.nowMs }.minByOrNull { it.atMs } ?: return
            events.remove(due)
            due.run()
        }
    }

    private companion object {
        const val ADVERT_MS = 100L
        const val CONNECT_MS = 300L
        const val WRITE_MS = 5L
    }
}

/** One run of the app over a [store] that outlives it: a new one over the same preferences is the app started again after its process died. */
class TownRig(
    vararg devices: TownDevice,
    val prefs: KeystoreBackedPrefsTest.FakePrefs = KeystoreBackedPrefsTest.FakePrefs(),
    val clock: VirtualClock = VirtualClock(),
    /** The process's memory of the devices the rider left: handed to the rig of the next Ligar. */
    val left: PodGatt.LeftDevices = PodGatt.LeftDevices(),
    passedOver: () -> Set<String> = { emptySet() },
) {
    val store = PodStore(prefs)
    val town = PodTown(clock, store, devices.toList(), left, passedOver)
    val recorder = PodRecorder(clock::read)
    val session = PodSession(town, clock::read, { LocalTime.of(14, 5) }, paired = store.paired)

    init {
        // As PodSideEvents does: kept as paired only when the pod confirmed it.
        session.events = object : PodSession.Events by recorder {
            override fun onPaired(confirmed: Boolean) {
                recorder.onPaired(confirmed)
                if (confirmed) store.markPaired()
            }
        }
        session.show(PodScreen.Status(PodManeuverMap.RECALCULATING, false))
    }

    fun run(ms: Long) {
        val end = clock.nowMs + ms
        while (clock.nowMs < end) {
            clock.nowMs += PodRig.SLICE_MS
            town.step()
            session.tick()
        }
    }

    fun runUntil(limitMs: Long = 60_000L, done: () -> Boolean): Boolean {
        val end = clock.nowMs + limitMs
        while (clock.nowMs < end && !done()) run(PodRig.SLICE_MS)
        return done()
    }

    fun askedForPin(): Boolean = session.state == PodState.PIN_NEEDED

    /** Until the PIN is asked by a link with [device]. */
    fun pinOf(device: TownDevice, limitMs: Long = 60_000L): Boolean = runUntil(limitMs) { askedForPin() && town.connected === device }
}
