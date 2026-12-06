package com.reau.app.service

import kotlin.math.hypot

/**
 * The way out of the pocket's plan B that never depends on a sensor (0.4.1): ONE finger that goes a long way across the black screen, in a straight line, quickly.
 * Enough for a rider to find blind with a gloved hand, and something the cloth of a pocket does not do: the cloth presses (a long touch, many fingers at once, a
 * tap or two) but does not draw a clean line of [MIN_FRACTION] of the screen's width in under [MAX_MS] with a single contact. A long press was left out for that very
 * reason (a phone against the thigh on a seat presses the glass for as long as the ride lasts), and so was the double tap (a fold of cloth taps twice).
 *
 * Pure, with the finger's positions and the clock handed in. A second finger at any moment cancels the gesture until every finger is up. Not an edge swipe on
 * purpose: Android takes those for itself (the home and back gestures), and leaves the app, which is a way out too ([PocketDark.left]).
 */
internal class PocketSwipe(
    private val minFraction: Float = MIN_FRACTION,
    private val maxMs: Long = MAX_MS,
) {
    private var startX = 0f
    private var startY = 0f
    private var lastX = 0f
    private var lastY = 0f
    private var startMs = 0L
    private var spanPx = 0f
    private var path = 0f
    private var tracking = false
    private var cancelled = false

    /** A finger went down at ([x], [y]) at [nowMs], with the screen [widthPx] wide. */
    fun begin(x: Float, y: Float, nowMs: Long, widthPx: Float) {
        startX = x
        startY = y
        lastX = x
        lastY = y
        startMs = nowMs
        spanPx = widthPx
        path = 0f
        tracking = true
        cancelled = false
    }

    /** The finger(s) moved: [x], [y] the first one's position at [nowMs], [fingers] the number down. True once, when the gesture is done. */
    fun move(x: Float, y: Float, nowMs: Long, fingers: Int): Boolean {
        if (!tracking || cancelled) return false
        if (fingers != 1 || nowMs - startMs > maxMs) {
            cancelled = true
            return false
        }
        path += hypot(x - lastX, y - lastY)
        lastX = x
        lastY = y
        val straight = hypot(x - startX, y - startY)
        if (straight < minFraction * spanPx || path > straight * MAX_WINDING) return false
        tracking = false
        return true
    }

    /** Every finger is up (or the screen changed): the next touch begins again. */
    fun end() {
        tracking = false
        cancelled = false
    }

    /** Whether a gesture is being followed now. */
    val following: Boolean get() = tracking && !cancelled

    companion object {
        /** The straight distance from where the finger went down, as a fraction of the screen's width: about 4 cm on a phone of 6.7 cm. */
        const val MIN_FRACTION = 0.6f

        /** The whole gesture, from the finger down to the distance reached. */
        const val MAX_MS = 2_000L

        /** The path may be this many times the straight distance: a line, not a scribble. */
        const val MAX_WINDING = 1.6f
    }
}
