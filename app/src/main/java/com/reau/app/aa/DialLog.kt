package com.reau.app.aa

/**
 * The lines the ride log gets about the dials to Android Auto after a change of the USB, to tell on the bike which wait works: how long after the
 * change each dial was made, how long it waited for the USB to settle, and how long Android Auto took to answer the handshake (or that it did not).
 * Text only: no name, no address.
 */
internal object DialLog {
    /** What the phrase "after the USB changed" says when it did not change: [sinceUsbMs] null. */
    private fun sinceUsb(sinceUsbMs: Long?) = if (sinceUsbMs == null) "no USB change since REau began" else "$sinceUsbMs ms after the USB last changed"

    /** A dial of the server was accepted: number [dial] of this link, [waitedMs] of waiting for the USB just before it, [quietMs] with no socket open since the last one. */
    fun accepted(dial: Int, sinceUsbMs: Long?, waitedMs: Long, quietMs: Long?) =
        "AaReceiver: dial $dial accepted ${sinceUsb(sinceUsbMs)} (waited $waitedMs ms for the USB to settle" +
            (quietMs?.let { "; no socket open for $it ms before it" } ?: "") + ")"

    /** Android Auto answered the handshake [sinceDialMs] after the dial ("Handshake successful"). */
    fun answered(dial: Int, sinceDialMs: Long, sinceUsbMs: Long?) =
        "AaReceiver: Android Auto answered the handshake of dial $dial after $sinceDialMs ms, ${sinceUsb(sinceUsbMs)}"

    /** Android Auto left the negotiation of dial [dial] unanswered; [inARow] mutes in a row, the next dial after [nextMs]. */
    fun mute(dial: Int, heldMs: Long, inARow: Int, fromUsb: Boolean, nextMs: Long) =
        "AaReceiver: dial $dial got no answer in $heldMs ms (mute $inARow in a row" + (if (fromUsb) ", after a USB change" else "") +
            "); the next dial comes after $nextMs ms with no socket open"

    /** The wait before the next dial was cut short ([why]): the next mute counts from the first again. */
    fun hurried(why: String) = "AaReceiver: the wait between dials was cut short ($why): the spacing starts again from 5 s"
}
