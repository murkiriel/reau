package com.reau.app.card

import com.reau.app.data.MoonClock
import com.reau.app.service.DayNight
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * The moon to draw on a road at night: how far it is from the new one ([elongationDeg], 0 to 180, the full one) and where its lit side turns ([litDeg], from the right up), both in steps, so
 * the road is drawn again only when the moon looks another. It goes with the road's name ([suffix], [of]): a road with another moon is another picture.
 */
data class RoadMoon(val elongationDeg: Int, val litDeg: Int) {
    /** Full to the eye: the road with the large moon on the horizon, painted full, is right for it. */
    val full: Boolean get() = elongationDeg >= FULL_FROM

    /** Bright enough to wash out the Milky Way. */
    val bright: Boolean get() = elongationDeg > THIN_UNTIL

    val suffix: String get() = "$MARK$elongationDeg,$litDeg"

    /** The part of the disc that is lit, 0 to 1. */
    val lit: Double get() = (1 - cos(Math.toRadians(elongationDeg.toDouble()))) / 2

    /** The edge of the lit part, as points of a disc of radius 1 around 0, y down: the half circle on the lit side and back by the shadow's edge, which is half an ellipse. */
    fun outline(): List<Pair<Double, Double>> {
        val shadow = cos(Math.toRadians(elongationDeg.toDouble()))
        val turn = -Math.toRadians(litDeg.toDouble())
        val angles = (0..POINTS).map { -PI / 2 + PI * it / POINTS }
        return (angles.map { cos(it) to sin(it) } + angles.reversed().map { shadow * cos(it) to sin(it) })
            .map { (x, y) -> x * cos(turn) - y * sin(turn) to x * sin(turn) + y * cos(turn) }
    }

    companion object {
        private const val MARK = '+'
        private const val POINTS = 48

        /** Half a day of the moon. */
        private const val STEP = 6
        private const val TURN_STEP = 15
        private const val FULL_CIRCLE = 360

        /** Nearer to the sun than this it is a new moon: nothing of it is seen. */
        private const val SEEN_FROM = 12
        private const val THIN_UNTIL = 60
        private const val FULL_FROM = 162

        /** The moon over [place] at [epochMs]; null when it is new or under the horizon. */
        fun over(place: DayNight.Place, epochMs: Long): RoadMoon? {
            val moon = MoonClock.at(place.lat, place.lng, epochMs)
            val elongation = (moon.elongationDeg / STEP).roundToInt() * STEP
            if (moon.elevationDeg <= 0 || elongation < SEEN_FROM) return null
            return RoadMoon(elongation, ((moon.litDeg / TURN_STEP).roundToInt() * TURN_STEP).mod(FULL_CIRCLE))
        }

        /** The moon in a road's [name]; null for one with none. */
        fun of(name: String): RoadMoon? {
            val parts = name.substringAfter(MARK, "").split(',').mapNotNull(String::toIntOrNull)
            return if (parts.size == 2) RoadMoon(parts[0], parts[1]) else null
        }

        /** The road's [name] with no moon: its picture's. */
        fun without(name: String): String = name.substringBefore(MARK)
    }
}

/** Where the moon goes on a road's picture, in its pixels, and how much of it the air lets through. */
data class MoonSpot(val x: Float, val y: Float, val radius: Float, val strength: Float)
