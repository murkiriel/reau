package com.reau.app.trips

import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** Distances on the ground. */
internal object TripGeo {
    /** The mean radius of the Earth (IUGG), in metres. */
    private const val EARTH_M = 6_371_008.8

    /** A degree of latitude, in metres. */
    const val DEGREE_M = EARTH_M * Math.PI / 180

    /** The distance between two places in metres, in a straight line over the ground (the haversine formula, exact for places close together and across the 180th meridian). */
    fun meters(latA: Double, lonA: Double, latB: Double, lonB: Double): Double {
        val a = Math.toRadians(latA)
        val b = Math.toRadians(latB)
        val north = sin((b - a) / 2)
        val east = sin(Math.toRadians(lonB - lonA) / 2)
        return 2 * EARTH_M * asin(min(1.0, sqrt(north * north + cos(a) * cos(b) * east * east)))
    }

    fun meters(a: TripFix, b: TripFix): Double = meters(a.lat, a.lon, b.lat, b.lon)

    fun meters(a: TripPoint, b: TripPoint): Double = meters(a.lat, a.lon, b.lat, b.lon)
}
