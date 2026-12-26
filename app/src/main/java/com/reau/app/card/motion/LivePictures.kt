package com.reau.app.card.motion

/**
 * The pace of a piece being watched: the pictures of one reading of the file, each shown at its own instant ([show] is given its JPEG), with no Android in it. When the phone does not keep
 * up, a picture whose time is already over is not made at all ([drops]), so the piece runs at its real pace and not in slow motion; one is shown all the same after [STALE_MS] without any.
 * [check] throws to stop, and is asked while waiting. Nothing is kept but what is being shown.
 */
internal class LivePictures(
    private val show: (ByteArray) -> Unit,
    private val nowMs: () -> Long,
    private val check: () -> Unit = {},
    private val pause: (Long) -> Unit = { Thread.sleep(it) },
) {
    private var originMs: Long? = null
    private var shownMs = 0L
    private var lastFromUs = -1L
    private var endUs = 0L

    /** Whether the picture that would be on the screen until [untilUs] of the piece is left out: its time is over and another was shown a short while ago. */
    fun drops(untilUs: Long): Boolean {
        val origin = originMs ?: return false
        val now = nowMs()
        val late = untilUs > lastFromUs && now - origin >= untilUs / US_PER_MS && now - shownMs < STALE_MS
        if (late) endUs = untilUs
        return late
    }

    /** Shows [jpeg] at [fromUs] of the piece, waiting for it; it stays until [untilUs]. The first one, and the first of a reading begun again, starts the clock. */
    fun show(fromUs: Long, untilUs: Long, jpeg: ByteArray) {
        if (originMs == null || fromUs <= lastFromUs) originMs = nowMs() - fromUs / US_PER_MS
        waitFor(fromUs)
        show(jpeg)
        shownMs = nowMs()
        lastFromUs = fromUs
        endUs = untilUs
    }

    /** Waits for the last picture's time to be over, at the end of a round. */
    fun finish() = waitFor(endUs)

    private fun waitFor(us: Long) {
        val origin = originMs ?: return
        while (true) {
            check()
            val left = origin + us / US_PER_MS - nowMs()
            if (left <= 0) return
            pause(minOf(left, SLICE_MS))
        }
    }

    companion object {
        const val STALE_MS = 500L
        private const val SLICE_MS = 10L
        private const val US_PER_MS = 1000L
    }
}
