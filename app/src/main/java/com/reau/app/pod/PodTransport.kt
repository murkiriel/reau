package com.reau.app.pod

/** Why a link to the pod ended, as the transport can tell. It decides how soon [PodSession] tries again. */
enum class PodDropCause {
    /** The pod ended it (its own watchdog, or the rider switched it off): it advertises again at once, so a new connection is tried soon. */
    POD,

    /** The phone ended it ([PodTransport.disconnect]): the pod does not show up in a scan after that, until it is switched off and on. */
    LOCAL,

    /** Anything else: the link was lost, or a connection never came up. */
    OTHER,
}

/**
 * What [PodSession] needs of Bluetooth, and nothing else: find the pod, connect, write one 20-byte frame at a time, hear what the pod says, and
 * be told when the link ends. The real one (Android's GATT client and server) comes later; tests use a fake.
 *
 * [PodSession] takes its own lock in every callback of the [listener] and runs its events inside it, so the transport must not hold a lock of its own
 * while it calls the listener (a lock taken the other way round would deadlock).
 *
 * The transport calls its [listener] from one thread only, never from inside one of its own methods that [PodSession] called (a callback that
 * comes out of [write] must be posted, not nested), and lets only one write be in flight: [write] is not called again before [Listener.onWritten].
 */
interface PodTransport : PodRadio {
    interface Listener {
        /** A scan found the pod. */
        fun onPodFound()

        /** The link is up and the pod's characteristic is ready to write (services discovered): [PodSession] waits its own settling time before the first frame. */
        fun onConnected()

        /** The link ended, or a connection that was asked for did not come up. */
        fun onDisconnected(cause: PodDropCause)

        /** The write that was in flight ended: [ok] when the stack took it. */
        fun onWritten(ok: Boolean)

        /** The pod said something (through the local server or a notification: the session does not care which). */
        fun onReceived(bytes: ByteArray)

        /** What came of [PodRadio.askSignal]. */
        fun onSignal(signal: PodSignal) {}
    }

    var listener: Listener?

    /**
     * Whether the phone's Bluetooth is on, read when [PodSession] starts a search: with it off nothing can be scanned or connected, and the session waits for [PodSession.bluetoothChanged] instead of
     * scanning for nothing. A phone with no Bluetooth at all counts as on (there is nothing to wait for; the scan says it is not there).
     */
    val bluetoothOn: Boolean get() = true

    /** Whether a scan found a pod recently (30 s or less), so that [connect] has a device to go to; an older result is not one (the pod advertises for about 30 s after the ignition). */
    val hasKnownPod: Boolean

    /**
     * Whether a pod is kept from before (or was proved in this run): the scan then looks for that one alone. While none is, the device connected to is only a candidate, whose address is kept
     * nowhere until [confirmPod]; a transport that keeps nothing says true.
     */
    val podKept: Boolean get() = true

    /** The device connected to is the pod (it took the PIN it shows): from now on it is the pod kept. Done before it returns. Nothing changes when a pod is kept already. */
    fun confirmPod() {}

    /**
     * The candidate connected to (or that did not come up) proved nothing: it is forgotten and goes to the end of the line of this search. [atPin]: its PIN was refused or never typed, so it is
     * not taken again before another device was tried. Nothing changes when a pod is kept.
     */
    fun podFailed(atPin: Boolean) {}

    /** The session was stopped with the device connected to showing its PIN: for a while ([PodGatt.LEFT_HOLD_MS]) a candidate named as a pod comes behind the others so named, and one not named as a pod is not taken. Nothing changes when a pod is kept. */
    fun podLeft() {}

    /** The rider started a search: the line of candidates starts from zero. */
    fun newSearch() {}

    /** Starts a scan for the devices that offer the pod's service. Results arrive as [Listener.onPodFound]. */
    fun startScan()

    /** As [startScan], with less of the radio: for a pod with nothing to show on it, looked for all through a ride ([PodRestSearch]). It may take a second or two more to find it. */
    fun startQuietScan() = startScan()

    /**
     * Whether the scan last asked for could find a pod at all: Android took it, and nothing that can be told keeps its results back. Read at the end of a window that found none, which with false says nothing of the pod
     * ([PodRestSearch]).
     */
    val scanSees: Boolean get() = true

    fun stopScan()

    /** Connects to the pod that was found; the answer is [Listener.onConnected] or [Listener.onDisconnected]. */
    fun connect()

    /** Starts writing [frame]; false when it cannot be started (no link). The end is [Listener.onWritten]. */
    fun write(frame: ByteArray): Boolean

    /** Ends the link (and a connection under way). */
    fun disconnect()
}
