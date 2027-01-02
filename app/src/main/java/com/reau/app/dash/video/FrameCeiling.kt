package com.reau.app.dash.video

import java.util.concurrent.atomic.AtomicLong

/**
 * A prudent ceiling on the biggest frame that is sent: a frame over [LIMIT_BYTES] (what goes out: for a keyframe the SPS, PPS and picture) is dropped whole, the bitrate asked of the codec goes down
 * ([KeyframeCap.onOversizeFrame]) and a new, smaller keyframe is asked for; nothing goes out until it comes (the output's gate is closed), so no frame refers to one that was not sent. This class only
 * decides; [com.reau.app.stream.RtpOutput] does the holding. It must not leave the stream much worse than sending the frame:
 * - the third big frame in a row goes as it is ([Verdict.GIVE_UP]): no more than [MAX_HELD] are dropped. So does the next keyframe [MAX_WAIT_MS] after the first one dropped, or later: that time is not a
 *   deadline, it is only looked at when a keyframe arrives, so the real wait lasts until the first keyframe after it. The ceiling then rests [REST_AFTER_GIVE_UP_MS];
 * - a frame over [HARD_LIMIT_BYTES] gets neither of those: not as the third, not after [MAX_WAIT_MS] and not during a rest. It is held like the first one, so a scene that provokes it does not keep it
 *   going out. A codec that never gets under it does not stop the stream for good: the first such frame [HARD_WAIT_MS] or more after the picture stopped goes as it is, and holding starts again with the
 *   next one. A frame between the two limits follows the rules above;
 * - after a hold that ended with a keyframe that fitted, another big frame within [REST_AFTER_HOLD_MS] goes as it is, so the picture does not keep stopping;
 * - the keyframe is asked for at once for the first [MAX_HELD] frames dropped; in a longer stop only every [ASK_AGAIN_MS], so the requests do not pile up;
 * - two frames over [HARD_LIMIT_BYTES] held in a row ([hardHeld]) say the codec keeps making them: [restartDue] then asks the loop to build a software encoder anew, at most once every [RESTART_EVERY_MS];
 * - nothing turns it off for good: each rest ends by itself, and [reset] (suspension, restart, another encoder) forgets everything, a rest too.
 *
 * With no keyframe at all there is no recovery of its own: the codec's own keyframe interval and the request made again are relied on; a codec that ignores both stops the picture at any restart too.
 *
 * Pure: no codec and no clock here. [frame], [wantKeyframe] and [reset] belong to the sender (its owner calls them under its own lock); [takeAsk] may be called from any thread and never waits.
 */
class FrameCeiling(val limitBytes: Int = LIMIT_BYTES) {
    enum class Verdict {
        /** The frame goes out, as always. */
        SEND,

        /** The frame is dropped and a new keyframe is to be asked for ([wantKeyframe]). */
        HOLD,

        /** Over the ceiling, but holding has had its turn: it goes out as it is. */
        GIVE_UP,
    }

    // Big frames dropped since the picture stopped, 0 when it is not stopped, and when the first one was.
    private var held = 0
    private var sinceMs = 0L

    // Until when a big frame goes as it is.
    private var restUntilMs = Long.MIN_VALUE

    /** Frames over [HARD_LIMIT_BYTES] held in a row in the stop that is on, 0 with none; read by the video loop's poll. */
    @Volatile var hardHeld = 0
        private set

    // When the next keyframe is to be asked for: [NOT_HOLDING] with nothing held, 0 for at once.
    private val askDueMs = AtomicLong(NOT_HOLDING)

    private val holdLines = BigFrames.LineLimiter()
    private val giveUpLines = BigFrames.LineLimiter()

    /** A frame of [bytes] bytes is about to go out at [nowMs]; with the picture stopped only keyframes get here. */
    fun frame(bytes: Int, nowMs: Long): Verdict {
        val fits = bytes <= limitBytes
        val hard = bytes > HARD_LIMIT_BYTES
        // Whether holding has had its turn for a frame that is not over the hard limit.
        val stoppedMs = if (held > 0) nowMs - sinceMs else NOT_STOPPED
        val spent = nowMs < restUntilMs || held >= MAX_HELD || stoppedMs >= MAX_WAIT_MS
        return when {
            fits -> {
                if (held > 0) end(restUntil = nowMs + REST_AFTER_HOLD_MS)
                Verdict.SEND
            }
            spent && !hard && held == 0 -> Verdict.SEND
            (spent && !hard) || stoppedMs >= HARD_WAIT_MS -> {
                end(restUntil = nowMs + REST_AFTER_GIVE_UP_MS)
                Verdict.GIVE_UP
            }
            else -> {
                if (held == 0) sinceMs = nowMs
                held++
                hardHeld = if (hard) hardHeld + 1 else 0
                Verdict.HOLD
            }
        }
    }

    /** After a [Verdict.HOLD], once the bitrate was lowered: the keyframe is to be asked for at once; past [MAX_HELD] frames dropped, the request already scheduled stands. */
    fun wantKeyframe() {
        if (held <= MAX_HELD) askDueMs.set(0L)
    }

    private fun end(restUntil: Long) {
        held = 0
        hardHeld = 0
        restUntilMs = restUntil
        askDueMs.set(NOT_HOLDING)
    }

    /**
     * Whether a keyframe is to be asked for now: right after each frame dropped, and again every [ASK_AGAIN_MS] while the picture is stopped, in case the request was lost. [nowMs] is only
     * read while something is held.
     */
    fun takeAsk(nowMs: () -> Long): Boolean {
        val due = askDueMs.get()
        if (due == NOT_HOLDING) return false
        val now = nowMs()
        return now >= due && askDueMs.compareAndSet(due, now + ASK_AGAIN_MS)
    }

    /** The video was suspended or restarted, or another codec makes the frames from now on: nothing seen before is held against what comes. */
    fun reset() {
        end(restUntil = Long.MIN_VALUE)
    }

    /** The ride log's line for [verdict] on a frame of [bytes] bytes, at most one a second of each kind ([BigFrames.LineLimiter]); null when there is nothing to say. */
    fun line(verdict: Verdict, bytes: Int, key: Boolean, nowMs: Long): String? {
        val frame = "${if (key) "keyframe" else "P frame"} of $bytes B (ceiling $limitBytes B)"
        return when (verdict) {
            Verdict.SEND -> null
            Verdict.HOLD -> holdLines.say(nowMs, "frame ceiling: $frame dropped, a smaller keyframe asked for")
            Verdict.GIVE_UP -> giveUpLines.say(nowMs, "frame ceiling: given up, $frame goes as it is, " +
                "no holding of frames up to $HARD_LIMIT_BYTES B for ${REST_AFTER_GIVE_UP_MS / MS_PER_S} s " +
                "unless the video is suspended or restarted or the encoder changes")
        }
    }

    companion object {
        /** A prudent ceiling on the biggest frame that is sent, in bytes. */
        const val LIMIT_BYTES = 60_000

        /** A second prudent ceiling, over [LIMIT_BYTES]: a frame over it is held even when holding has had its turn. */
        const val HARD_LIMIT_BYTES = 65_000

        /** A frame over [HARD_LIMIT_BYTES] that arrives this long or more after the picture stopped goes as it is. */
        const val HARD_WAIT_MS = 5_000L

        /** Frames dropped in a row at the most, for frames up to [HARD_LIMIT_BYTES]. */
        const val MAX_HELD = 2

        /** A keyframe that arrives this long or more after the first frame dropped goes out whatever its size. */
        const val MAX_WAIT_MS = 1_500L

        /** How long big frames go as they are after the holding gave up. */
        const val REST_AFTER_GIVE_UP_MS = 60_000L

        /** How long big frames go as they are after a hold that ended well. */
        const val REST_AFTER_HOLD_MS = 10_000L

        /** The least time before a keyframe already asked for is asked for again. */
        const val ASK_AGAIN_MS = 500L

        /** [hardHeld] from which a software encoder is built anew. */
        const val RESTART_AFTER_HARD = 2

        /** The least time between two of those restarts. */
        const val RESTART_EVERY_MS = 20_000L

        /** Whether the encoder in use is to be built anew at [nowMs]: only a software one ([software]), with [hardHeld] frames held, and not within [RESTART_EVERY_MS] of the last time ([lastMs], null: never). */
        fun restartDue(hardHeld: Int, software: Boolean, nowMs: Long, lastMs: Long?): Boolean =
            software && hardHeld >= RESTART_AFTER_HARD && (lastMs == null || nowMs - lastMs >= RESTART_EVERY_MS)

        private const val NOT_STOPPED = -1L
        private const val NOT_HOLDING = Long.MAX_VALUE
        private const val MS_PER_S = 1_000L
    }
}
