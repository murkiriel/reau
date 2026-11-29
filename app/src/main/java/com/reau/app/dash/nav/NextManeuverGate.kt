package com.reau.app.dash.nav

/**
 * When the maneuver after the next is on the dash's card (05 03): from [LIMIT_M] of the turn, with a hysteresis. Before, the maneuver was on or off by the one
 * distance, so a distance that wobbled around the limit (the figure Android Auto gives moves by tens of metres, forwards and back, as the route curves and the
 * GPS jitters) made it blink on the dash. Now it appears as the distance reaches [LIMIT_M] and goes away only when the distance passes [LIMIT_M] by more than
 * [MARGIN_M] the other way.
 *
 * One rule, pure: the caller keeps the state (whether it was on) and resets it with each new route.
 */
object NextManeuverGate {
    /** The distance to the turn, in metres, from which the maneuver after the next shows (the proximity bar below 5: up to 500 m). */
    const val LIMIT_M = 500

    /** How far past [LIMIT_M] the distance has to go for the maneuver that is on to go away. */
    const val MARGIN_M = 30

    /** Whether the maneuver after the next shows at [meters] to the turn, given whether it showed ([wasShown]) at the last figure of this route. */
    fun shown(meters: Int, wasShown: Boolean): Boolean = if (wasShown) meters <= LIMIT_M + MARGIN_M else meters <= LIMIT_M
}
