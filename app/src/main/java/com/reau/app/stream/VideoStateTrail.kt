package com.reau.app.stream

import java.util.Locale

/**
 * What the video looked like in the last seconds, in one short text for the ride log: the profile the pace was at, the frames a second, the kilobits a second and the
 * size of the last keyframes. Written when the rider presses "Recover the dash's picture" (a debug build's tool): the line says in what state the picture froze, so the
 * pilots' presses can be read against the conditions of each freeze.
 *
 * Fed by the video loop at each of its polls ([add]: the frames and bytes that went out since the last poll, and the biggest keyframe among them), pure and with the
 * clock passed in, so a JVM test covers it.
 */
internal class VideoStateTrail(
    private val spanMs: Long = SPAN_MS,
    private val keyframesKept: Int = KEYFRAMES_KEPT,
    /** Only a debug build keeps the trail (the tool it is for is a debug build's): in a release [add] does nothing and the loop spends nothing on it. */
    private val enabled: Boolean = com.reau.app.BuildConfig.DEBUG,
) {
    private class Poll(val atMs: Long, val lengthMs: Long, val frames: Int, val bytes: Long)

    private val polls = ArrayDeque<Poll>()
    private val keyframes = ArrayDeque<Int>()
    private var profile: String? = null
    private var lastAtMs: Long? = null

    /** A poll at [atMs]: [frames] and [bytes] went out since the last one, [keyframeBytes] is the biggest keyframe among them (0: none), at the [profile] now. */
    fun add(atMs: Long, profile: String, frames: Int, bytes: Long, keyframeBytes: Int) {
        if (!enabled) return
        val last = lastAtMs
        lastAtMs = atMs
        this.profile = profile
        if (keyframeBytes > 0) {
            keyframes.addLast(keyframeBytes)
            while (keyframes.size > keyframesKept) keyframes.removeFirst()
        }
        if (last == null || atMs <= last) return
        polls.addLast(Poll(atMs, atMs - last, frames, bytes))
        while (polls.isNotEmpty() && polls.first().atMs <= atMs - spanMs) polls.removeFirst()
    }

    /** The text for the log at [nowMs]: nothing went out in the last [spanMs] (or the video never began): says so. */
    fun text(nowMs: Long): String {
        val seen = polls.filter { it.atMs > nowMs - spanMs }
        val ms = seen.sumOf { it.lengthMs }
        if (ms <= 0L) return "no video in the last ${spanMs / MS_PER_S} s"
        val fps = seen.sumOf { it.frames } * MS_PER_S.toDouble() / ms
        val kbps = seen.sumOf { it.bytes } * BITS_PER_BYTE / ms
        val idr = if (keyframes.isEmpty()) "none yet" else keyframes.joinToString("/") + " B"
        val seconds = (ms + MS_PER_S / 2) / MS_PER_S
        return String.format(Locale.US, "profile %s, %.1f fps, %d kbps over the last %d s, last keyframes %s", profile.orEmpty(), fps, kbps, seconds, idr)
    }

    companion object {
        /** The seconds before the press that count. */
        const val SPAN_MS = 10_000L
        const val KEYFRAMES_KEPT = 3
        private const val MS_PER_S = 1_000L
        private const val BITS_PER_BYTE = 8
    }
}
