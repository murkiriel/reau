package com.reau.app.trips

import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** What of a trip others are let see: its [parts], each some of its points in a row, and the numbers of them alone, as of a trip that never had the rest. */
internal class TripSeen(val parts: List<List<TripPoint>>, val totals: TripTotals) {
    val first: TripPoint get() = parts.first().first()
    val last: TripPoint get() = parts.last().last()

    /**
     * Whether, somewhere in what is seen, the bike stayed [TripRules.LONG_STOP_MS] within [TripRules.AROUND_M] of a point, or was not heard of for that long and more than the way it made meanwhile takes, as in a trip made
     * of two: a place that whoever sees the drawing may take for a home or a job. A way with no GPS is no stop. Nothing is hidden for it: the rider is told.
     */
    fun hasLongStop(): Boolean = parts.any(::stays)

    private fun stays(part: List<TripPoint>): Boolean {
        var near = part.first()
        return part.zipWithNext().any { (from, to) ->
            if (TripGeo.meters(near, to) > TripRules.AROUND_M) near = to
            to.tMs - near.tMs >= TripRules.LONG_STOP_MS || isUnheardStop(from, to)
        }
    }

    private fun isUnheardStop(from: TripPoint, to: TripPoint): Boolean {
        val ms = to.tMs - from.tMs
        return ms >= TripRules.LONG_STOP_MS && ms - TripGeo.meters(from, to) / TripRules.UNSEEN_MPS * 1_000 >= TripRules.LONG_STOP_MS
    }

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
 * same: a trip that is shared says only in which square it started. The longer the distance, the larger the square ([TripCut.sideFor]), and the larger ones are made of whole smaller ones, so that files with several
 * distances say together no more than the one with the shortest says alone. A home right at the edge of two squares would be in one of them on some days and in the other on others, as the GPS has it, and many trips
 * together would say where that edge is: so the square that a place was first given is also that of what is near it, in every later file ([cuts], [TripCuts]).
 */
internal class TripHiding(
    ends: List<TripPoint>,
    private val meters: Int,
    cuts: List<TripCut> = TripCut.fix(ends.map(TripCut::at), emptyList(), emptyList(), meters),
) {
    private val circles = if (meters <= 0) emptyList() else cuts.map { circleOf(it.grown(meters), meters) }.distinct()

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

    /** Whether [place] is in a hidden area. */
    fun hides(place: TripPoint): Boolean = isHidden(place, place)

    private fun isHidden(from: TripPoint, to: TripPoint): Boolean = circles.any { it.isCrossed(from, to) }

    private fun totalsOf(parts: List<List<TripPoint>>): TripTotals = together(parts.map { part -> TripSum(begun = true).apply { part.forEach(::add) }.totals })

    /** All that is less than [radius] metres from a place is hidden. The Earth is flat over so little. */
    private data class Circle(val lat: Double, val lon: Double, val eastM: Double, val radius: Double) {
        fun isCrossed(from: TripPoint, to: TripPoint): Boolean {
            val a = (from.lat - lat) * TripGeo.DEGREE_M
            val b = (to.lat - lat) * TripGeo.DEGREE_M
            // With years of trips there are hundreds of circles, and nearly every point is far to the north or to the south of nearly all of them.
            return min(a, b) < radius && max(a, b) > -radius && MIDDLE.awayFrom(TripPlace(eastOf(from), a), TripPlace(eastOf(to), b)) < radius
        }

        fun awayFrom(atLat: Double, atLon: Double): Double = hypot(eastOf(atLon), (atLat - lat) * TripGeo.DEGREE_M)

        private fun eastOf(point: TripPoint) = eastOf(point.lon)

        private fun eastOf(atLon: Double) = Math.IEEEremainder(atLon - lon, FULL_TURN) * eastM

        override fun toString(): String = "Circle"
    }

    companion object {
        /** The circle of the square of [cut], for a distance of [meters]: nothing within that distance of any place that the cut covers ([TripCut.reach]) is outside of it. Its middle is the square's. */
        private fun circleOf(cut: TripCut, meters: Int): Circle {
            val side = cut.side.toDouble()
            val north = cut.latE7 / E7 * TripGeo.DEGREE_M
            // As wide as they are high all over the Earth: the squares have the width that they have at the middle of the row of the largest ones, whatever their side, or the small ones would not fill the large ones.
            val eastM = TripGeo.DEGREE_M * max(LEAST_COS, cos(Math.toRadians(middle(north, TripCut.LARGEST_SIDE) / TripGeo.DEGREE_M)))
            return Circle(middle(north, side) / TripGeo.DEGREE_M, middle(cut.lonE7 / E7 * eastM, side) / eastM, eastM, (cut.reach + meters) * SURE)
        }

        private fun middle(at: Double, side: Double) = (floor(at / side) + 0.5) * side

        /** The middle of the smallest of the squares that [place] is in: each of the larger ones that it is in has that too, and nothing else is needed to have them. */
        fun smallestSquare(place: TripCut): TripCut {
            // A square may go over the 180th meridian, where the longitudes end; that far it is still the same one.
            fun e7(degrees: Double, most: Int) = (degrees * E7).roundToInt().coerceIn(-most, most)
            val middle = circleOf(place.copy(side = TripCut.SMALLEST_SIDE), 0)
            return place.copy(latE7 = e7(middle.lat, TripCut.MOST_LAT), lonE7 = e7(middle.lon, TripCut.MOST_LON))
        }

        /** How far [place] is from the middle of the square of [cut], in metres. */
        fun awayFromSquare(cut: TripCut, place: TripCut): Double = circleOf(cut, 0).awayFrom(place.latE7 / E7, place.lonE7 / E7)

        private const val E7 = 1e7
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
