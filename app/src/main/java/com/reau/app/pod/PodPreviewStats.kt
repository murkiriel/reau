package com.reau.app.pod

/**
 * The line of the pod mode's picture on the phone, once a window of [everyMs] has passed, written only if the preview was on for part of it: how many pictures the preview drew and at what
 * rate, which says in the ride log whether the "Tela do Android Auto" really runs at Android Auto's own 30 a second. The rate is the pictures over the time the preview was ON inside the
 * window, not over the whole window: a screen opened for 2 s of the 5 says 30 a second, not 12. Counted from the preview's own total ([line] takes the count so far), looked at each time it is
 * called (about once a second, by the pod's loop): an interval counts when the preview was on at its start. A window starts at the first look with the preview on. Called from one thread
 * (the pod's handler).
 */
class PodPreviewStats(private val everyMs: Long = EVERY_MS) {
    private var lastAtMs = NEVER
    private var lastFrames = 0
    private var lastActive = false
    private var windowAtMs = NEVER
    private var shown = 0
    private var activeMs = 0L

    /**
     * The line for the window that ends at [now], or null: no window yet (the preview has not been on), [everyMs] have not passed, or the preview was on for none of the window.
     * [frames] is the preview's count of pictures drawn since it was made, [width]×[height] the frame Android Auto sends.
     */
    fun line(now: Long, frames: Int, active: Boolean, width: Int, height: Int): String? {
        if (lastAtMs != NEVER && lastActive) {
            shown += frames - lastFrames
            activeMs += now - lastAtMs
        }
        lastAtMs = now
        lastFrames = frames
        lastActive = active
        if (windowAtMs == NEVER) {
            if (active) windowAtMs = now
            return null
        }
        return if (now - windowAtMs < everyMs) null else closeWindow(now, active, width, height)
    }

    /** The window ends at [now]: its line (null when the preview was on for none of it), and the next window, which starts now if the preview is on. */
    private fun closeWindow(now: Long, active: Boolean, width: Int, height: Int): String? {
        val line = if (activeMs > 0) describe(now - windowAtMs, width, height) else null
        windowAtMs = if (active) now else NEVER
        shown = 0
        activeMs = 0L
        return line
    }

    private fun describe(windowMs: Long, width: Int, height: Int): String {
        val on = activeMs / MS_PER_S
        val rate = "%.1f".format(java.util.Locale.ROOT, shown / on)
        val whole = "%.1f".format(java.util.Locale.ROOT, windowMs / MS_PER_S)
        return "pod-preview ${whole}s: on ${"%.1f".format(java.util.Locale.ROOT, on)}s shown=$shown ($rate/s) frame=${width}x$height"
    }

    companion object {
        const val EVERY_MS = 5_000L
        private const val NEVER = -1L
        private const val MS_PER_S = 1_000.0
    }
}
