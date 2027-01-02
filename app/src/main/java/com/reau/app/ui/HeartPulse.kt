package com.reau.app.ui

import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.platform.InfiniteAnimationPolicy
import kotlin.coroutines.coroutineContext

/**
 * The beat of the donation heart in the main bar: a soft double beat, "tum-tum", 1.00 → 1.10 → 1.00 → 1.06 → 1.00 in [BEAT_MS], then [PAUSE_MS] of rest, in a loop.
 *
 * It is made by hand and not with Compose's animation API on purpose: that API followed Android's "remove animations" (scale 0) until [FullMotion], and the owner
 * wants the heart to beat anyway (16/12/2026: "o coração é pequeno então não vai ter problema"). Here the scale is a function of the milliseconds that went by, read from the
 * frames, so no setting of the system changes it. The frames are asked with `withInfiniteAnimationFrameNanos` (see [nextFrameMs]), which the test rules of Compose
 * cancel, so that a screen test is never kept waiting by a beat that never ends; and in the rest between two beats no frame is asked at all.
 */
object HeartPulse {
    /** The double beat, from its first frame to the last. */
    const val BEAT_MS = 600L

    /** The rest between two double beats. */
    const val PAUSE_MS = 2000L

    /** The first beat's top, the dip between the beats, the second beat's top (softer), and the end, as (time in ms, scale). */
    private val KEYS = listOf(0L to 1.00f, 150L to 1.10f, 300L to 1.00f, 420L to 1.06f, BEAT_MS to 1.00f)

    /** The scale [ms] after the beat began: 1 outside the beat, and between two keys a smooth step from one to the other. */
    fun scaleAt(ms: Long): Float {
        if (ms <= 0L || ms >= BEAT_MS) return 1f
        val to = KEYS.indexOfFirst { it.first >= ms }
        val (t0, s0) = KEYS[to - 1]
        val (t1, s1) = KEYS[to]
        val t = (ms - t0).toFloat() / (t1 - t0)
        val smooth = t * t * (3f - 2f * t)
        return s0 + (s1 - s0) * smooth
    }

    /**
     * Runs the beat for ever: [onScale] gets the scale once in each turn of [CalmLoop], [frameMs] suspends to the next frame and answers its time in ms, and [pause] waits the rest. It ends only
     * when the coroutine is cancelled (the heart leaves the screen, or a test rule cancels the frames).
     */
    suspend fun run(onScale: (Float) -> Unit, frameMs: suspend () -> Long, pause: suspend (Long) -> Unit) {
        while (true) {
            val start = frameMs()
            var at = 0L
            var turn: Long? = null
            while (at < BEAT_MS) {
                // No more often than what else moves, and in the same frames: each one draws the whole window.
                val now = CalmLoop.turnOf(start + at)
                if (now != turn) onScale(scaleAt(at))
                turn = now
                at = frameMs() - start
            }
            onScale(1f)
            pause(PAUSE_MS)
        }
    }
}

private const val NANOS_PER_MS = 1_000_000L

/**
 * The time of the next frame, in ms, asked as an infinite animation does (Compose's own `withInfiniteAnimationFrameNanos` is internal, this is its body): a test rule of Compose
 * puts an [InfiniteAnimationPolicy] in the coroutine and cancels the beat, which is how a screen test is never kept waiting by it. Without a policy it is a plain frame.
 */
internal suspend fun nextFrameMs(): Long {
    val frame: suspend () -> Long = { withFrameNanos { it / NANOS_PER_MS } }
    return coroutineContext[InfiniteAnimationPolicy]?.onInfiniteOperation(frame) ?: frame()
}
