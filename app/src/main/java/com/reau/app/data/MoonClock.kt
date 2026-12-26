package com.reau.app.data

import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/**
 * The moon in the sky of a place at an instant, with no network: how high it stands, how much of it is lit and to which side the lit part turns. For a picture and nothing finer: the
 * largest terms of the moon's and the sun's motion (the low precision formulas of the Astronomical Almanac), good to about half a degree.
 */
object MoonClock {
    /**
     * [elevationDeg]: over the horizon, seen from the ground. [elongationDeg]: how far from the sun it is in the sky, 0 (new) to 180 (full). [litDeg]: where its lit side turns as one sees it
     * facing the moon, from the right (0) up (90) and round; it is this that lays the crescent on its back in the tropics and turns it over between the hemispheres.
     */
    data class Moon(val elevationDeg: Double, val elongationDeg: Double, val litDeg: Double)

    private class Vec(val x: Double, val y: Double, val z: Double) {
        infix fun dot(o: Vec) = x * o.x + y * o.y + z * o.z
        infix fun cross(o: Vec) = Vec(y * o.z - z * o.y, z * o.x - x * o.z, x * o.y - y * o.x)
    }

    private const val MS_PER_DAY = 86_400_000.0
    private const val J2000_MS = 946_728_000_000L // 2000-01-01 12:00 UTC

    /** How much lower than from the centre of the Earth the moon on the horizon is seen from the ground. */
    private const val PARALLAX_DEG = 0.95

    /** The moon at [lat]/[lng] (east positive) at [epochMs]. */
    fun at(lat: Double, lng: Double, epochMs: Long): Moon {
        val days = (epochMs - J2000_MS) / MS_PER_DAY
        val siderealDeg = 280.46062 + 360.98564737 * days + lng
        val moon = local(moonLongitude(days), 5.128 * sinDeg(93.272 + 13.229350 * days), days, siderealDeg, lat)
        val sun = local(sunLongitude(days), 0.0, days, siderealDeg, lat)
        val zenith = Vec(0.0, 0.0, 1.0)
        val right = moon cross zenith
        val up = right cross moon
        val elevation = Math.toDegrees(asin(moon.z.coerceIn(-1.0, 1.0)))
        return Moon(
            elevationDeg = elevation - PARALLAX_DEG * cosDeg(elevation),
            elongationDeg = Math.toDegrees(acos((moon dot sun).coerceIn(-1.0, 1.0))),
            litDeg = Math.toDegrees(atan2(sun dot up, sun dot right)).mod(360.0),
        )
    }

    /** How far ahead of the sun the moon is on its round, 0 (new) through 90 (first quarter) and 180 (full) to 360. The same everywhere on the Earth. */
    fun aheadOfSunDeg(epochMs: Long): Double {
        val days = (epochMs - J2000_MS) / MS_PER_DAY
        return (moonLongitude(days) - sunLongitude(days)).mod(360.0)
    }

    private fun moonLongitude(days: Double): Double {
        val anomaly = 134.963 + 13.064993 * days
        val twiceFromSun = 2 * (297.850 + 12.190749 * days)
        return 218.316 + 13.176396 * days + 6.289 * sinDeg(anomaly) + 1.274 * sinDeg(twiceFromSun - anomaly) + 0.658 * sinDeg(twiceFromSun) +
            0.214 * sinDeg(2 * anomaly) - 0.186 * sinDeg(357.529 + 0.98560028 * days)
    }

    private fun sunLongitude(days: Double): Double {
        val anomaly = 357.529 + 0.98560028 * days
        return 280.459 + 0.98564736 * days + 1.915 * sinDeg(anomaly) + 0.020 * sinDeg(2 * anomaly)
    }

    /** The direction of a point of the ecliptic, for who stands at [lat]: x to the east, y to the north, z up. */
    private fun local(longitude: Double, latitude: Double, days: Double, siderealDeg: Double, lat: Double): Vec {
        val tilt = 23.439 - 0.00000036 * days
        val x = cosDeg(latitude) * cosDeg(longitude)
        val y = cosDeg(tilt) * cosDeg(latitude) * sinDeg(longitude) - sinDeg(tilt) * sinDeg(latitude)
        val z = sinDeg(tilt) * cosDeg(latitude) * sinDeg(longitude) + cosDeg(tilt) * sinDeg(latitude)
        val south = cosDeg(siderealDeg) * x + sinDeg(siderealDeg) * y // towards the meridian on the equator
        val east = cosDeg(siderealDeg) * y - sinDeg(siderealDeg) * x
        return Vec(east, cosDeg(lat) * z - sinDeg(lat) * south, sinDeg(lat) * z + cosDeg(lat) * south)
    }

    private fun sinDeg(deg: Double) = sin(Math.toRadians(deg))
    private fun cosDeg(deg: Double) = cos(Math.toRadians(deg))
}
