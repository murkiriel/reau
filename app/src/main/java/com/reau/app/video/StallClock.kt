package com.reau.app.video

import com.reau.app.dash.video.DashEncoder

/**
 * The video clock after a stall of the compositor's thread. The ticks count one for the whole stall, but the encoder, given nothing, repeats the frame before it every
 * [REPEAT_MS], each repeat stamped that much later; a frame stamped in that past is dropped, and so was every one after it until the clock caught up (about 9 s with no picture).
 */
internal object StallClock {
    /** How long the encoder waits for a frame before it repeats the last one. */
    private const val REPEAT_MS = DashEncoder.REPEAT_AFTER_US / 1_000L

    /** What a tick of the clock, a slow draw or the handing of a frame may be late by with no stall in it. */
    private const val SLACK_MS = 100L

    /**
     * The clock of the frame about to go out ([counted], by [CompositorRules.advance], from the [countedMs] of the ticks), [realMs] after the output took the one before it (stamped
     * [lastStampMs]). A frame the repeats have reached is stamped at the real time since that one plus [SLACK_MS]: once, with no frames to make up for the lost ones. Anything else comes
     * back as it came: ticks no more than [SLACK_MS] behind the real time (no stall, whatever the clock knob then takes off them), or a stamp the repeats have not reached.
     */
    fun pastTheRepeats(counted: CompositorRules.VideoClock, lastStampMs: Long, countedMs: Long, realMs: Long): CompositorRules.VideoClock {
        val repeatedMs = (realMs + SLACK_MS) / REPEAT_MS * REPEAT_MS
        if (realMs - countedMs <= SLACK_MS || counted.stampMs - lastStampMs > repeatedMs) return counted
        val stamp = lastStampMs + realMs + SLACK_MS
        return CompositorRules.VideoClock(stamp.toDouble(), stamp)
    }
}
