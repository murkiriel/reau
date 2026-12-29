package com.reau.app.trips

import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** What of a trip others are let see: its [parts], each some of its points in a row, and the numbers of them alone, as of a trip that never had the rest. */
internal class TripSeen(val parts: List<List<TripPoint>>, val totals: TripTotals) {
    val first: TripPoint get() = parts.first().first()
    val last: TripPoint get() = parts.last().last()

    /** The parts cut again wherever the way was not seen: each of these was ridden from its first point to its last. */
    fun runs(): List<List<TripPoint>> = parts.flatMap { part ->
        val runs = arrayListOf(arrayListOf(part.first()))
        for (i in 1 until part.size) if (TripStretch.isKnown(part[i - 1], part[i])) runs.last() += part[i] else runs += arrayListOf(part[i])
        runs
    }
}

/**
 * Keeps to the rider, in what is shared, where trips start and end ([ends]): one of the two is often a home. All that is within [meters] of any of them is taken out, wherever in a trip it is, with its times and its
 * distance; with 0 nothing is.
 *
 * A circle with the home in its middle would give it away: from where the paths of two trips are cut, anybody works the middle out. So the circle is that of the square the place is in, on a grid that is always the
 * same and as wide as [meters]: a trip that is shared says only in which square it started. A home right at the edge of two squares is in one of them on some days and in the other on others, as the GPS has it, so many
 * trips together may still say that it is near that edge.
 */
internal class TripHiding(ends: List<TripPoint>, private val meters: Int) {
    private val circles = if (meters <= 0) emptyList() else ends.map(::circleOf).distinct()

    /** What may be seen of the trip with these [points], or null when that is less than a trip has at least. The points that its numbers leave out (a damaged file) are left out here too. */
    fun of(points: List<TripPoint>): TripSeen? {
        val whole = TripSum()
        val parts = ArrayList<ArrayList<TripPoint>>()
        for (point in points.filter(whole::add)) {
            val before = parts.lastOrNull()?.lastOrNull()
            // Not even the straight line from one point to the next goes through a circle; so a point inside one is alone.
            if (before == null || isHidden(before, point)) parts += arrayListOf(point) else parts.last() += point
        }
        val seen = parts.filter { it.size > 1 }
        if (circles.isEmpty()) return seen.takeIf { it.isNotEmpty() }?.let { TripSeen(it, whole.totals) }
        return TripSeen(seen, totalsOf(seen)).takeIf { it.totals.meters >= TripRules.LEAST_TRIP_M }
    }

    private fun isHidden(from: TripPoint, to: TripPoint): Boolean = circles.any { it.isCrossed(from, to) }

    private fun circleOf(place: TripPoint): Circle {
        val side = meters.toDouble()
        val lat = middle(place.lat * TripGeo.DEGREE_M, side) / TripGeo.DEGREE_M
        // As wide as they are high all over the Earth: the squares of a row have the width that they have at the row's middle.
        val eastM = TripGeo.DEGREE_M * max(LEAST_COS, cos(Math.toRadians(lat)))
        return Circle(lat, middle(place.lon * eastM, side) / eastM, eastM, side * (1 + sqrt(0.5)) * SURE)
    }

    private fun middle(at: Double, side: Double) = (floor(at / side) + 0.5) * side

    private fun totalsOf(parts: List<List<TripPoint>>): TripTotals {
        val each = parts.map { part -> TripSum(begun = true).apply { part.forEach(::add) }.totals }
        return TripTotals(
            each.sumOf { it.meters }, each.sumOf { it.movingMeters }, each.sumOf { it.movingMs }, each.sumOf { it.standingMs }, each.sumOf { it.lostMs },
            each.maxOfOrNull { it.topCms } ?: 0, each.mapNotNull { it.climbM }.takeIf { it.isNotEmpty() }?.sum(),
        )
    }

    /** All that is less than [radius] metres from a place is hidden. The Earth is flat over so little. */
    private data class Circle(val lat: Double, val lon: Double, val eastM: Double, val radius: Double) {
        fun isCrossed(from: TripPoint, to: TripPoint): Boolean {
            val a = (from.lat - lat) * TripGeo.DEGREE_M
            val b = (to.lat - lat) * TripGeo.DEGREE_M
            // With years of trips there are hundreds of circles, and nearly every point is far to the north or to the south of nearly all of them.
            return min(a, b) < radius && max(a, b) > -radius && MIDDLE.awayFrom(TripPlace(eastOf(from), a), TripPlace(eastOf(to), b)) < radius
        }

        private fun eastOf(point: TripPoint) = Math.IEEEremainder(point.lon - lon, FULL_TURN) * eastM

        override fun toString(): String = "Circle"
    }

    companion object {
        private val MIDDLE = TripPlace(0.0, 0.0)
        private const val FULL_TURN = 360.0

        /** For the little that the Earth is not flat, up to the last towns before the poles. */
        private const val SURE = 1.01
        private const val LEAST_COS = 0.01

        /** Where the trip with these [points] starts and where it ends, none when it has none. A damaged file may have points out of their time, which are nowhere shown: neither of the two is one of them. */
        fun endsOf(points: List<TripPoint>): List<TripPoint> {
            val sum = TripSum()
            return points.filter(sum::add).let { listOfNotNull(it.firstOrNull(), it.lastOrNull()) }
        }
    }
}
