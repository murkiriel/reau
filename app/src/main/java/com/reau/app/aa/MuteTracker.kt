package com.reau.app.aa

/**
 * What the dialling thread remembers about Android Auto not answering, in one place: where the mutes come from ([UsbOrigin]), how far apart the next dials are
 * ([DialPace]) and whether the rider is asked to repair it by hand ([GuidedRepair]). The receiver asks it at each end of a negotiation and the JVM tests drive it
 * with the same calls, with a made-up clock. Only the dialling thread uses it.
 */
internal class MuteTracker(private val usb: UsbSessionEnd, baseMs: Long = DialPace.BASE_MS, capMs: Long = DialPace.CAP_MS) {
    private val origin = UsbOrigin(usb)
    private val pace = DialPace(baseMs, capMs)
    private val repair = GuidedRepair()

    /** Whether a change of the USB explains the mutes now (since the last answer). */
    val fromUsb: Boolean get() = origin.fromUsb

    /** Whether the rider is asked to repair Android Auto by hand now. */
    val repairNeeded: Boolean get() = repair.needed

    /** A negotiation got no answer at all: the request to repair, when this one makes it (true) and null otherwise. */
    fun muted(): Boolean? = repair.mute(origin.fromUsb)

    /** Android Auto answered a handshake: everything starts clean; false when the request to repair was up. */
    fun answered(): Boolean? {
        pace.answered()
        origin.answered()
        return repair.clear()
    }

    /** The port refused the dial: the server is off, which is another notice; false when the request to repair was up. */
    fun refused(): Boolean? = repair.clear()

    /**
     * The wait before the next dial after a negotiation that went unanswered and is no longer a plain drop: spaced ([DialPace]) while Android Auto is stuck
     * ([AaLinkState.UNRESPONSIVE]), [flatMs] while it may still be closing the previous session (which clears by itself and wants no spacing).
     */
    fun slowWaitMs(kind: AaLinkState, flatMs: Long): Long = if (kind == AaLinkState.UNRESPONSIVE) pace.afterMute(usb.changeCount) else flatMs

    /** The rider is back from Android Auto's settings, or the USB changed during the wait: the spacing starts again. */
    fun hurry() = pace.hurry()

    /** Whether a USB change explains the end of the session at [endedAtMs] (or the mutes since): then [AaWake] does not wake Android Auto. */
    fun usbExplains(endedAtMs: Long?): Boolean =
        origin.fromUsb || (endedAtMs != null && usb.changedSince(endedAtMs - UsbSessionEnd.WINDOW_MS))
}
