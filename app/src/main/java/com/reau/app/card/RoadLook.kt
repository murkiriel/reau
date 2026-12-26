package com.reau.app.card

/** What falls over a road: rain (a storm's always slanted) or [snow], how much and how the [wind] (0 to 2) carries it. */
data class RoadFall(val snow: Boolean, val storm: Boolean, val amount: FallAmount, val wind: Int)

/**
 * The default wallpaper as it is to be now: one of the pictures built in ([picture]) and what the app draws on it ([RoadPainter]). Two that are equal look the same, so the dash's is drawn again
 * only when one is not.
 */
data class RoadLook(
    val picture: String,
    val moon: RoadMoon? = null,
    val fall: RoadFall? = null,
    val haze: Int = 0,
    val rainbow: Boolean = false,
    val frost: Boolean = false,
) {
    /** Night to the eye: what is drawn is dimmer. */
    val night: Boolean get() = picture[0] == RoadMoment.NIGHT.key || picture[0] == RoadMoment.SMALL_HOURS.key
}
