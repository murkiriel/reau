package com.reau.app.stream

import com.reau.app.dash.DashConfig

/**
 * Pure decision helpers of the video stream to the dash: pace, bitrate, keyframes and the video clock. None touch instance state, so they run in a plain JVM unit test
 * ([DashLogicTest]). Their values were found on a real dash.
 */
@Suppress("TooManyFunctions") // flat set of pure helpers, each tested alone
internal object DashLogic {

    /**
     * Whether the stream runs at its full rate: only with the map changing AND the dash having confirmed the
     * first frame of this stream. Until then it keeps the still-map pace (half of the full one: 3 fps, the start ramp): on a real
     * dash, every stream that got its first frame confirmed had started at that pace; of the 36 that began at
     * 30 fps in motion, none was.
     */
    internal fun fullRate(mapChangedRecently: Boolean, firstFrameConfirmed: Boolean): Boolean = mapChangedRecently && firstFrameConfirmed

    /**
     * Real fps achieved over a window, from a frame count and the elapsed wall-clock time —
     * kept apart from the encoder's output callback so the arithmetic itself is
     * unit-testable without a real `MediaCodec` pipeline. [elapsedMs] `<= 0` returns `0.0` rather
     * than dividing by zero or a negative window (shouldn't happen — the caller only calls this
     * once [elapsedMs] has crossed its measurement window — but a diagnostic line must
     * never crash the stream over a clock edge case).
     */
    internal fun computeActualFps(frames: Int, elapsedMs: Long): Double =
        if (elapsedMs <= 0) 0.0 else frames * 1000.0 / elapsedMs

    /**
     * The video's own clock after one more frame: [ptsMs] plus the frame interval, shortened by [slowPercent]
     * (0..[MAX_CLOCK_SLOW_PERCENT]; a test knob, [com.reau.app.dash.DashConfig.streamClockSlowPercent]).
     * At 0 it is the frame interval exactly, as always. Above it the stamps fall behind real time little by little,
     * so every frame reaches the dash later than its own stamp says — which is what the loop that waited for the
     * encoder did by accident (15.4 fps delivered for 16 asked: about 5% slow), when the dash showed
     * no lag. The fraction of a millisecond is kept in the Double; the caller truncates only what it hands the encoder.
     */
    internal fun nextVideoPts(ptsMs: Double, frameMs: Long, slowPercent: Int): Double =
        ptsMs + frameMs * (100 - slowPercent.coerceIn(0, MAX_CLOCK_SLOW_PERCENT)) / 100.0

    internal const val MAX_CLOCK_SLOW_PERCENT = 10

    /**
     * The active/idle frame-interval pair for a chosen `DashConfig.streamFps` (rates other than the
     * proven one accept the risk of the picture freezing at extreme values), replacing the fixed
     * `FRAME_MS_ACTIVE`/`FRAME_MS_IDLE` pair the frame loop used to hard-code. Idle is always 2×
     * active — the same ratio the fixed 4fps-active/2fps-idle pair already had (see those
     * constants' own doc for why the dash's decoder never overran at that envelope) — so any
     * chosen base rate keeps the existing motion-adaptive shape (drop to half once the map's been
     * still for `MOTION_HOLD_MS`), just scaled. fps=4 must reproduce the original exact (250L, 500L)
     * pair byte for byte — `DashLogicTest`'s own golden test locks this in; every other fps is
     * genuinely new, untested-on-real-hardware territory outside the proven-stable 4fps envelope
     * the surrounding code's own comments describe at length.
     */
    internal fun frameIntervalsMsForFps(fps: Int): Pair<Long, Long> {
        val active = kotlin.math.round(1000.0 / fps.coerceAtLeast(1)).toLong().coerceAtLeast(1L)
        // A still map sends identical frames: never more than 4 of them a second, whatever the
        // moving rate (at a rate of 20+ "half" would still be 10+).
        return active to maxOf(active * 2, IDLE_MIN_FRAME_MS)
    }

    internal const val IDLE_MIN_FRAME_MS = 250L
    internal const val IDLE_SYNC_EVERY_MS = 2_000L

    /** The least time between two keyframes asked for because one was withheld (no SPS/PPS before it): an encoder that never gives the parameter sets must not be asked at every poll. */
    internal const val WITHHELD_ASK_EVERY_MS = 2_000L

    /** Whether a keyframe withheld at [nowMs] may ask for a new one: none was asked for yet ([lastAskMs] null), or [WITHHELD_ASK_EVERY_MS] has passed. */
    internal fun withheldAskDue(nowMs: Long, lastAskMs: Long?): Boolean = lastAskMs == null || nowMs - lastAskMs >= WITHHELD_ASK_EVERY_MS

    /**
     * Whether the encoder has missed its own keyframe: [framesSinceKey] frames went out after the last keyframe or request, two whole intervals of the ones it was built for
     * ([encoderFps] × [encoderKeyframeSec], counted in frames as the encoder counts them). One that keeps its interval never gets there, at any pace, so it is never asked; Android's old
     * software encoder was seen to make a keyframe only every 1000 frames, whatever it was asked for, which on a still picture was minutes with none (bench of 28/12/2026).
     */
    internal fun keyframeOverdue(framesSinceKey: Int, encoderFps: Int, encoderKeyframeSec: Int): Boolean =
        framesSinceKey >= OVERDUE_INTERVALS * encoderFps * encoderKeyframeSec

    /** The intervals with no keyframe before one is asked for: the slack over the encoder's own. Once they have gone by, the next ones are asked for at the interval. */
    internal const val OVERDUE_INTERVALS = 2
    internal const val OVERDUE = "overdue"

    /** How much before the interval an encoder that missed its own keyframes is asked: one poll of the loop, about what the answer takes. */
    internal const val MISSED_ASK_LEAD_MS = 250L

    /** An [OVERDUE] keyframe is not asked while the picture comes in a part at a time: it would be the big one that this avoids, and the refresh ends with a sync frame of its own. */
    internal fun syncWaits(reason: String, gradualOn: Boolean): Boolean = gradualOn && reason == OVERDUE

    /** Whether the loop must ask for keyframes itself while the map is still: the encoder
     *  places them every `hintFps × keyframeIntervalSec` FRAMES, so at the capped idle rate a high
     *  fps hint would space them further than [IDLE_SYNC_EVERY_MS] apart. 10% slack so interval
     *  rounding (6 fps idles at 334 ms → 2004 ms) doesn't trigger duplicate keyframes. */
    internal fun idleSyncNeeded(hintFps: Int, keyframeIntervalSec: Int, idleFrameMs: Long): Boolean =
        hintFps.toLong() * keyframeIntervalSec * idleFrameMs > IDLE_SYNC_EVERY_MS * 11 / 10

    /**
     * The `KEY_I_FRAME_INTERVAL` to ask the encoder for, in whole seconds. The encoder counts it in FRAMES at its own rate hint
     * (`encoderFps × seconds`), but the stream can run faster than the hint (the light screens' pace, [gopFps]): then the same
     * count of frames is a shorter time (4 frames at 6 fps are 0.67 s, not the rider's 1 s; measured 1.49 keyframes a second in the
     * logs of 31/10 and 01/11/2026). When the pace can be faster, the encoder's own interval is made LONGER than the rider's at
     * the fastest pace (`keyframeSec × gopFps / encoderFps`, and one more second when that is whole), so its own keyframes never come
     * first, and [paceSyncNeeded] has the loop ask for each keyframe by the clock. A whole number, not the fraction (1.5 s) that the
     * report of 03/11/2026 proposed: the Qualcomm encoder may round a fraction down, and then the 4-frame interval returns and no request
     * can bring it back; a whole number is not rounded.
     */
    internal fun encoderKeyframeSec(keyframeSec: Int, gopFps: Int, encoderFps: Int): Int =
        if (encoderFps <= 0 || gopFps <= encoderFps) keyframeSec else keyframeSec * gopFps / encoderFps + 1

    /**
     * Whether the loop must ask for the keyframes itself while the stream runs: the encoder's own count is right only when the
     * pace is the one it counts for. Below it (REDUCED, a still map) the keyframes would come further apart than the rider's
     * interval; and when the interval was lengthened for a faster pace ([gopFps] above [encoderFps], [encoderKeyframeSec]) the loop
     * asks at the interval at every pace, 6 fps included. With the pace at the encoder's and nothing lengthened, the encoder's own do.
     */
    internal fun paceSyncNeeded(fps: Int, encoderFps: Int, gopFps: Int): Boolean = fps < encoderFps || gopFps > encoderFps

    /**
     * How long a keyframe of the encoder's own is awaited past the interval before the loop asks for one (R59): the poll that sees it is up to one poll
     * (250 ms) later than the keyframe itself, so a codec that keeps the interval is never asked on top of its own. A codec that does not keep it is asked
     * within this much of the interval after its last keyframe.
     */
    internal const val OWN_KEYFRAME_GRACE_MS = 250L

    /** How long a request for a keyframe is waited for: an answer later than this was not the request's, and the next keyframe to come is counted as the encoder's own. */
    internal const val ASK_ANSWER_MS = 2_000L

    /**
     * Whether the loop asks for a keyframe by the clock now (R59), below the encoder's own pace, or at it with one that missed its own: the rider's interval ([intervalMs]) after the last keyframe that came out, of
     * either kind and whoever it answers ([lastKeyMs], the poll that saw it, -1 for none yet), or after the loop's own last request ([lastAskMs]) when that is later, so that a
     * codec that ignores the request is asked once an interval. A codec that does count its interval (at 3 fps it comes to one every 2 s with the count made for 6 fps) gets the
     * request only for the seconds it leaves bare, never a second keyframe on top of its own (36 to 44 % of the frames at 3 fps were keyframes, 1.1 to 1.3 of them a second,
     * when both were made). The clock never counts from a request that a keyframe came after (B3): the encoder's own keyframe that came before the answer is told as the answer,
     * and counted from the request it left another one due half an interval after itself. After the encoder's own ([lastKeyOwn]) the clock waits the [OWN_KEYFRAME_GRACE_MS] more;
     * after the answer to a request it does not, so the answer's own time (a poll or two) is part of the interval.
     */
    internal fun paceAskDue(nowMs: Long, lastAskMs: Long, lastKeyMs: Long, lastKeyOwn: Boolean, intervalMs: Long): Boolean {
        val ownIsLast = lastKeyOwn && lastKeyMs > lastAskMs
        return nowMs - maxOf(lastAskMs, lastKeyMs) >= intervalMs + if (ownIsLast) OWN_KEYFRAME_GRACE_MS else 0L
    }

    /**
     * How long after a keyframe starts to go out the next one is asked for, so that it comes [intervalMs] after it in whole frames of [frameMs] (1000 ms at 4 fps, 999 at 3, 1002 at 6): a request is
     * answered at the next frame, so it goes a quarter of a frame past the one before the wanted one, which leaves three quarters of a frame for what the encoder took to give the last one.
     * Null with no room for a frame between two keyframes (1 fps): the poll's clock ([paceAskDue]) does then.
     */
    internal fun keyframeAskDelayMs(intervalMs: Long, frameMs: Long): Long? {
        val frames = (intervalMs + frameMs / 2) / frameMs
        return if (frames < 2) null else (frames - 1) * frameMs + frameMs / 4
    }

    /**
     * No frame gets less than this many bits — the share 1024 kbps gives
     * each frame at 30 fps, the top of the range. Real-hardware
     * testing showed a fixed small budget spread over many frames blurs the map.
     */
    internal const val MIN_BITS_PER_FRAME = DashConfig.MAX_STREAM_BITRATE_BPS / DashConfig.MAX_STREAM_FPS

    /** Smallest bitrate slider stop that still gives [fps] its [MIN_BITS_PER_FRAME]. */
    internal fun minBitrateForFps(fps: Int): Int {
        val needed = fps.toLong() * MIN_BITS_PER_FRAME
        return DashConfig.STREAM_BITRATE_STEPS.firstOrNull { it >= needed } ?: DashConfig.MAX_STREAM_BITRATE_BPS
    }

    /** Bitrate actually fed to the encoder while moving: the rider's ceiling, raised if a fixed [fps]
     *  would otherwise starve its frames, never above [DashConfig.MAX_STREAM_BITRATE_BPS]. */
    internal fun effectiveActiveBitrate(ceilingBps: Int, fps: Int): Int =
        maxOf(ceilingBps, minBitrateForFps(fps)).coerceAtMost(DashConfig.MAX_STREAM_BITRATE_BPS)
}
