package com.reau.app.trips

import kotlin.math.abs

/**
 * From where the drawing in three dimensions is seen: turned [yaw] degrees, against the clock as seen from above, looked down on at [pitch] degrees over the ground, [zoom] times as near, and moved by [panX] and
 * [panY] of the drawing's size. It moves only when the rider moves it. As it is made, it is the view from the south, with the north up as in the flat drawing.
 */
internal data class TripView(val yaw: Float = 0f, val pitch: Float = HOME_PITCH, val zoom: Float = 1f, val panX: Float = 0f, val panY: Float = 0f) {
    val isHome: Boolean get() = this == TripView()

    /** After a finger went [dx] to the right and [dy] down, in dp. */
    fun turned(dx: Float, dy: Float): TripView =
        copy(yaw = (yaw + dx * YAW_PER_DP).mod(FULL_TURN), pitch = (pitch + dy * PITCH_PER_DP).coerceIn(LOWEST_PITCH, HIGHEST_PITCH))

    /** After two fingers got [factor] times as far apart and went [dx] and [dy] of the drawing's size. The more it is near, the further it can be moved, and not at all when it is not. */
    fun pinched(factor: Float, dx: Float, dy: Float): TripView {
        val near = (zoom * factor).coerceIn(1f, MOST_ZOOM)
        val most = (near - 1) / 2
        // A zero with a sign would not be the zero of home.
        fun moved(to: Float) = if (most == 0f) 0f else to.coerceIn(-most, most)
        return copy(zoom = near, panX = moved(panX + dx), panY = moved(panY + dy))
    }

    companion object {
        const val HOME_PITCH = 35f
        const val LOWEST_PITCH = 15f
        const val HIGHEST_PITCH = 75f
        const val MOST_ZOOM = 8f
        private const val YAW_PER_DP = 0.5f
        private const val PITCH_PER_DP = 0.3f
        private const val FULL_TURN = 360f
    }
}

/** Whose the fingers on the drawing are, which is in a page that scrolls up and down. */
internal enum class TripGrip {
    UNDECIDED,

    /** One finger that set off sideways: it turns the drawing until it is lifted. */
    TURN,

    /** Two fingers: they bring it near and move it. */
    PINCH,

    /** Not the drawing's: the page scrolls with them. */
    PASS,
    ;

    /**
     * Whose they are now that there are [fingers] of them, [dx] and [dy] from where they came down, with [slop] to be crossed before a way is one. [taken]: something else has them already. One finger that sets off up
     * or down is the page's.
     */
    fun next(fingers: Int, dx: Float, dy: Float, slop: Float, taken: Boolean): TripGrip = when {
        this == PASS || this == UNDECIDED && taken -> PASS
        this == PINCH || fingers > 1 -> PINCH
        this == TURN -> TURN
        abs(dx) > slop && abs(dx) >= abs(dy) -> TURN
        abs(dy) > slop -> PASS
        else -> UNDECIDED
    }
}
