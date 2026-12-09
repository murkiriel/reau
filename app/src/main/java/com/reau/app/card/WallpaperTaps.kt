package com.reau.app.card

import kotlin.math.hypot

/**
 * Tells a double tap from two single ones, for the editor's gestures: a tap is a touch that came up soon and near where it went down; the second tap within [maxGapMs] of the first and within
 * [maxDistancePx] of it is the double tap (and the pair is spent: a third tap starts again).
 */
class WallpaperTaps(private val maxGapMs: Long = GAP_MS, private val maxDistancePx: Float = DISTANCE_PX) {
    private var lastAtMs = NONE
    private var lastX = 0f
    private var lastY = 0f

    /** A tap at ([x], [y]) came up at [atMs]; true when it is the second of a double tap. */
    fun tapped(atMs: Long, x: Float, y: Float): Boolean {
        val second = lastAtMs != NONE && atMs - lastAtMs <= maxGapMs && hypot(x - lastX, y - lastY) <= maxDistancePx
        if (second) {
            lastAtMs = NONE
        } else {
            lastAtMs = atMs
            lastX = x
            lastY = y
        }
        return second
    }

    /** A touch that was no tap (it moved, or lasted): it breaks the pair. */
    fun broken() {
        lastAtMs = NONE
    }

    companion object {
        const val GAP_MS = 300L
        const val DISTANCE_PX = 60f
        private const val NONE = Long.MIN_VALUE

        /** Whether a touch that lasted [durationMs] and moved [movedPx] in all is a tap, as far as [slopPx] (the system's touch slop) says. */
        fun isTap(durationMs: Long, movedPx: Float, slopPx: Float): Boolean = durationMs <= TAP_MS && movedPx <= slopPx

        const val TAP_MS = 300L
    }
}
