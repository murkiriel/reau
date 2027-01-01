package com.reau.app.trips

import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/** A place on the drawing of a trip, in metres to the east and to the north of the drawing's lower left corner. Where on Earth that is, it does not know. */
internal data class TripPlace(val east: Double, val north: Double) {
    /** How far it is from the straight line that goes from [a] to [b] and no further. */
    fun awayFrom(a: TripPlace, b: TripPlace): Double {
        val lineEast = b.east - a.east
        val lineNorth = b.north - a.north
        val length2 = lineEast * lineEast + lineNorth * lineNorth
        val along = if (length2 == 0.0) 0.0 else ((east - a.east) * lineEast + (north - a.north) * lineNorth) / length2
        val near = max(0.0, min(1.0, along))
        return hypot(east - a.east - near * lineEast, north - a.north - near * lineNorth)
    }

    override fun toString(): String = "TripPlace"
}

/**
 * Some of the path in one stroke: ridden through these [places], or, when it is not [known], from the first to the second by a way that the GPS did not see. The bike was at each of them at its time in [times]
 * ([TripPoint.tMs]).
 */
internal class TripLine(val places: List<TripPlace>, val times: List<Int>, val known: Boolean) {
    /** What of it was behind the bike [tMs] after the start of the trip, when the bike was [here]; null when none was. A way that the GPS did not see is behind only when the bike is out of it. */
    fun until(tMs: Int, here: TripPlace): TripLine? {
        if (times.last() <= tMs) return this
        if (!known || times.first() >= tMs) return null
        val passed = times.binarySearch(tMs).let { if (it < 0) -it - 1 else it + 1 }
        return TripLine(places.subList(0, passed) + here, times.subList(0, passed) + tMs, known)
    }
}

/**
 * The path of a trip as it is drawn, with no map under it: flat, north up, [wide] by [high] metres, its [lines] in the order they were ridden. The Earth is taken as flat around the middle of the trip: over
 * a hundred kilometres that moves nothing by as much as the width of the line.
 */
internal class TripShape private constructor(val lines: List<TripLine>, val wide: Double, val high: Double, private val plane: TripPlane) {
    val start: TripPlace get() = lines.first().places.first()
    val end: TripPlace get() = lines.last().places.last()

    /** Some of the way is not known. */
    val hasGaps: Boolean get() = lines.any { !it.known }

    /** Where [point], one of the trip's, is on the drawing. */
    fun placeOf(point: TripPoint): TripPlace = plane.placeOf(point)

    companion object {
        /** No drawing needs more places than this; a ride of a whole day has forty thousand. */
        const val MOST_PLACES = 2_000

        /** What a line may be off, as a part of the drawing's size: less than a pixel of a phone. */
        private const val PART = 1_500

        /** The drawing of [points], or null when they are too few for one. */
        fun of(points: List<TripPoint>): TripShape? = ofParts(listOf(points))

        /** The drawing of a trip of which only these [parts] are to be seen, each some of its points in a row. Between one part and the next nothing is drawn, and its size is that of what is seen. */
        fun ofParts(parts: List<List<TripPoint>>): TripShape? {
            val points = parts.flatten()
            val plane = points.firstOrNull()?.let { TripPlane(points) }
            var lines = plane?.let { parts.flatMap { linesOf(it, it.map(plane::placeOf)) } }.orEmpty()
            if (plane == null || lines.isEmpty()) return null
            val places = points.map(plane::placeOf)
            val wide = places.maxOf { it.east }
            val high = places.maxOf { it.north }
            val size = max(wide, high)
            var off = size / PART
            do {
                lines = lines.map { if (it.known) simplified(it, off) else it }
                off *= 2
            } while (lines.sumOf { it.places.size } > MOST_PLACES && off < size)
            return TripShape(lines, wide, high, plane)
        }

        private fun linesOf(points: List<TripPoint>, places: List<TripPlace>): List<TripLine> {
            fun line(from: Int, to: Int, known: Boolean) = TripLine(places.subList(from, to + 1), (from..to).map { points[it].tMs }, known)
            val lines = ArrayList<TripLine>()
            var first = 0
            for (i in 1 until points.size) {
                if (!TripStretch.isKnown(points[i - 1], points[i])) {
                    lines += line(first, i - 1, known = true)
                    lines += line(i - 1, i, known = false)
                    first = i
                }
            }
            lines += line(first, points.lastIndex, known = true)
            // A place alone between two stretches with no GPS is no line.
            return lines.filter { it.places.size > 1 }
        }

        /** [line] with none of the places that it would pass within [off] of anyway (Douglas and Peucker's way, with no recursion: a day's ride would be too deep for it). */
        private fun simplified(line: TripLine, off: Double): TripLine {
            val places = line.places
            val kept = BooleanArray(places.size)
            kept[0] = true
            kept[places.lastIndex] = true
            val stretches = arrayListOf(0..places.lastIndex)
            while (stretches.isNotEmpty()) {
                val stretch = stretches.removeAt(stretches.lastIndex)
                fun away(i: Int) = places[i].awayFrom(places[stretch.first], places[stretch.last])
                val farthest = (stretch.first + 1 until stretch.last).maxByOrNull(::away)
                if (farthest != null && away(farthest) > off) {
                    kept[farthest] = true
                    stretches += stretch.first..farthest
                    stretches += farthest..stretch.last
                }
            }
            return TripLine(places.filterIndexed { i, _ -> kept[i] }, line.times.filterIndexed { i, _ -> kept[i] }, known = true)
        }
    }
}

/** The flat ground that [points] are drawn on. The longitude counts from the first point's, or a ride across the 180th meridian would go around the Earth. */
private class TripPlane(points: List<TripPoint>) {
    private val first = points.first().lon
    private val west = points.minOf(::lonOf)
    private val south = points.minOf { it.lat }
    private val eastM = TripGeo.DEGREE_M * cos(Math.toRadians((south + points.maxOf { it.lat }) / 2))

    fun placeOf(point: TripPoint) = TripPlace((lonOf(point) - west) * eastM, (point.lat - south) * TripGeo.DEGREE_M)

    private fun lonOf(point: TripPoint) = Math.IEEEremainder(point.lon - first, FULL_TURN)

    private companion object {
        const val FULL_TURN = 360.0
    }
}

/**
 * Where the metres of [shape] go in an area of [wide] by [high] pixels: the same scale both ways, north up, the path in the middle, with what is drawn beside it ([also], the places marked) within the area too.
 * One smaller than [LEAST_M] is not blown up to fill it.
 */
internal class TripFrame(shape: TripShape, wide: Float, high: Float, also: List<TripPlace> = emptyList()) {
    private val box = TripBox(shape, also)

    /** Never 0, also before the screen has a size. */
    val pxPerMetre: Double = min(max(wide, 1f) / max(box.east - box.west, LEAST_M), max(high, 1f) / max(box.north - box.south, LEAST_M))
    private val left = (wide - (box.east + box.west) * pxPerMetre) / 2
    private val bottom = (high + (box.north + box.south) * pxPerMetre) / 2

    fun x(place: TripPlace): Float = (left + place.east * pxPerMetre).toFloat()

    fun y(place: TripPlace): Float = (bottom - place.north * pxPerMetre).toFloat()

    companion object {
        const val LEAST_M = 100.0

        /** How high the area of [shape], with [also], would be, for each pixel of its width, to be filled both ways. */
        fun proportion(shape: TripShape, also: List<TripPlace> = emptyList()): Float =
            TripBox(shape, also).let { (max(it.north - it.south, LEAST_M) / max(it.east - it.west, LEAST_M)).toFloat() }
    }
}

/** What has to be within the drawing, in the metres of [shape], whose path starts at 0 both ways. */
private class TripBox(shape: TripShape, also: List<TripPlace>) {
    val west = min(0.0, also.minOfOrNull { it.east } ?: 0.0)
    val south = min(0.0, also.minOfOrNull { it.north } ?: 0.0)
    val east = max(shape.wide, also.maxOfOrNull { it.east } ?: 0.0)
    val north = max(shape.high, also.maxOfOrNull { it.north } ?: 0.0)
}
