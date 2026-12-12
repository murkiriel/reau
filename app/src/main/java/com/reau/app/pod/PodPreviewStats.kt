package com.reau.app.pod

/**
 * The line of the pod mode's picture on the phone, every [everyMs] and only while a screen is showing it: how many pictures the preview drew in the window and at what rate, which says in the
 * ride log whether the "Tela do Android Auto" really runs at Android Auto's own 30 a second. Counted from the preview's own total ([line] takes the count so far), so nothing is reset anywhere
 * else. A window starts when the preview comes on; one that ends with the preview is not written. Called from one thread (the pod's handler).
 */
class PodPreviewStats(private val everyMs: Long = EVERY_MS) {
    private var lastAtMs = NEVER
    private var lastFrames = 0

    /**
     * The line for the window that ends at [now], or null: the preview is off ([active] false, the window is dropped), it has only just come on, or [everyMs] have not passed.
     * [frames] is the preview's count of pictures drawn since it was made, [width]×[height] the frame Android Auto sends.
     */
    fun line(now: Long, frames: Int, active: Boolean, width: Int, height: Int): String? {
        if (!active) {
            lastAtMs = NEVER
            return null
        }
        if (lastAtMs == NEVER) {
            lastAtMs = now
            lastFrames = frames
            return null
        }
        if (now - lastAtMs < everyMs) return null
        val shown = frames - lastFrames
        val seconds = (now - lastAtMs) / MS_PER_S
        lastAtMs = now
        lastFrames = frames
        val rate = "%.1f".format(java.util.Locale.ROOT, shown / seconds)
        return "pod-preview ${"%.1f".format(java.util.Locale.ROOT, seconds)}s: shown=$shown ($rate/s) frame=${width}x$height"
    }

    companion object {
        const val EVERY_MS = 5_000L
        private const val NEVER = -1L
        private const val MS_PER_S = 1_000.0
    }
}
