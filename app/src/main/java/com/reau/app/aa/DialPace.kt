package com.reau.app.aa

/**
 * How far apart the dials of an Android Auto that accepts the connection and answers nothing are. Each such dial holds a socket for the whole
 * handshake and leaves one more on the phone that Android Auto never serves or frees (the ride of 28/11/2026: 16 dials in 3 min 53 s, 15 s apart, and
 * the server was mute for all of them). From the third mute in a row the wait before the next dial grows: [baseMs], twice that, four times, up to
 * [capMs] (5, 10, 20, then 30 s), with no socket open in between: the last of them is also the "clean dial after a long quiet" that gives Android Auto
 * the chance to recover by itself.
 *
 * The hurry comes back with [hurry] (the rider is back from Android Auto's settings, or the USB changed during the wait) and with any change of the USB
 * counted between two mutes ([afterMute]'s `usbChanges`): the next dial is the first of a new stretch, at [baseMs]. An answered handshake ([answered])
 * ends the stretch too. Only the dialling thread uses it.
 */
internal class DialPace(private val baseMs: Long = BASE_MS, private val capMs: Long = CAP_MS) {
    private var streak = 0
    private var seenChanges = -1

    /** Mutes of this stretch, counting the one just asked about. */
    val mutes: Int get() = streak

    /** A negotiation got no answer: the wait before the next dial, [usbChanges] being [UsbSessionEnd.changeCount] now. */
    fun afterMute(usbChanges: Int): Long {
        if (usbChanges != seenChanges) {
            seenChanges = usbChanges
            streak = 0
        }
        streak++
        return waitFor(streak)
    }

    /** The wait after the [mute]th mute of a stretch (1 is the first). */
    fun waitFor(mute: Int): Long = (baseMs shl (mute - 1).coerceIn(0, MAX_DOUBLINGS)).coerceAtMost(capMs)

    /** The rider is back from Android Auto's settings, or the USB changed: the next mute is the first of a stretch again. */
    fun hurry() {
        streak = 0
    }

    /** Android Auto answered a handshake: the stretch is over. */
    fun answered() {
        streak = 0
    }

    companion object {
        const val BASE_MS = 5_000L
        const val CAP_MS = 30_000L
        private const val MAX_DOUBLINGS = 10
    }
}

/**
 * Whether a mute that Android Auto gives comes from a change of the USB, as far as REau can tell: the USB changed since the last handshake that
 * Android Auto answered, or, with none answered yet, within [windowMs] before the receiver was made (an ignition: the charger comes in, then REau starts).
 * Only then do the USB-specific measures apply (no wake by opening Android Auto's settings, which cured nothing, and the guided repair of
 * [GuidedRepair]); a mute that no USB change explains keeps what REau always did about it. Only the dialling thread uses it.
 */
internal class UsbOrigin(private val usb: UsbSessionEnd, windowMs: Long = WINDOW_MS) {
    private var baseline: Int =
        usb.changeCount.let { count -> if ((usb.sinceLastChangeMs() ?: Long.MAX_VALUE) <= windowMs) count - 1 else count }

    /** Android Auto answered a handshake: whatever the USB did before is no longer what is wrong. */
    fun answered() {
        baseline = usb.changeCount
    }

    /** The USB changed since the last answer (or, with none, just before the start). */
    val fromUsb: Boolean get() = usb.changeCount > baseline

    companion object {
        /** An ignition's charger is heard a moment before REau's dialling thread starts; a change this recent is the one that caused what follows. */
        const val WINDOW_MS = 120_000L
    }
}
