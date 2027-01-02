package com.reau.app.stream

import com.reau.app.dash.video.FrameCeiling
import com.reau.app.data.RideDiagnostics

/**
 * A software encoder that goes on making frames far over the ceiling ([FrameCeiling.restartDue]) is built anew: the same codec by name and no other, at the
 * bitrate in force. A fresh one carries nothing of the old one's rate control, but nothing promises that its first keyframe is small: one over the ceiling is
 * held like any other.
 *
 * The encoder that was running stays heard and drawn on until the new one is open and the compositor has its surface ([Steps.offer]), so a try that fails
 * takes nothing from the picture. Called by the video loop's poll under the loop's lock, never on an output thread: a stop waits for a restart that is on and
 * then lets go of the encoder in use. Only the decision and the order are here; what needs Android is in [Steps], so the JVM tests cover this.
 */
internal class CeilingRestart(private val log: (String) -> Unit) {
    /** What is done with the new encoder, in the order it is asked for. */
    interface Steps<E : Any> {
        /** Opens the codec [name] and no other; null when it does not open. */
        fun open(name: String): E?

        /** Whether the compositor has the surface of [fresh], with nothing changed for the encoder that runs. False: refused, and [fresh] is being released. */
        fun offer(fresh: E): Boolean

        /** [fresh] takes the output of the compositor, and the old encoder is released once nothing is drawn on it. */
        fun swap(fresh: E)

        /** Asks the stream's bitrate of [fresh] again: until it was gone, the old one could still change what the regulator, which both share, makes of it. */
        fun askBitrate(fresh: E)
    }

    // When the last one was tried, whatever came of it.
    private var lastMs: Long? = null

    /**
     * One poll of the loop: with enough frames of [out] held, and the codec in use ([name]) a [software] one, [steps] build it anew; not within
     * [FrameCeiling.RESTART_EVERY_MS] of the last try. True when the new encoder took over; false when nothing was due or it failed, and the one that was
     * running goes on.
     */
    fun <E : Any> poll(out: RtpOutput, name: String?, software: Boolean, nowMs: Long, steps: () -> Steps<E>): Boolean {
        val held = out.hardHeld
        if (name == null || !FrameCeiling.restartDue(held, software, nowMs, lastMs)) return false
        lastMs = nowMs
        log("frame ceiling: $held frames over ${FrameCeiling.HARD_LIMIT_BYTES} B held in a row, restarting the software encoder $name")
        val next = steps()
        val fresh = next.open(name)?.takeIf { next.offer(it) }
        if (fresh == null) {
            log("${RideDiagnostics.WARN}frame ceiling: the software encoder was not restarted, the one that was running goes on")
        } else {
            // Heard before anything can be drawn on it: what it makes of the first frame is not lost.
            out.switchTo(fresh)
            next.swap(fresh)
            next.askBitrate(fresh)
        }
        return fresh != null
    }
}
