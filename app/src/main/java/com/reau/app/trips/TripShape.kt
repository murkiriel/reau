package com.reau.app.trips

import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/** A place on the drawing of a trip, in metres to the east and to the north of the drawing's lower left corner. Where on Earth that is, it does not know. */
internal data class TripPlace(val east: Double, val north: Double) {
    override fun toString(): String = "TripPlace"
}

/** Some of the path in one stroke: ridden through these [places], or, when it is not [known], from the first to the second by a way that the GPS did not see. */
internal class TripLine(val places: List<TripPlace>, val known: Boolean)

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
        fun of(points: List<TripPoint>): TripShape? {
            if (points.size < 2) return null
            val plane = TripPlane(points)
            val places = points.map(plane::placeOf)
            val wide = places.maxOf { it.east }
            val high = places.maxOf { it.north }
            val size = max(wide, high)
            var lines = linesOf(points, places)
            var off = size / PART
            do {
                lines = lines.map { if (it.known) TripLine(simplified(it.places, off), known = true) else it }
                off *= 2
            } while (lines.sumOf { it.places.size } > MOST_PLACES && off < size)
            return TripShape(lines, wide, high, plane)
        }

        private fun linesOf(points: List<TripPoint>, places: List<TripPlace>): List<TripLine> {
            val lines = ArrayList<TripLine>()
            var way = arrayListOf(places.first())
            for (i in 1 until points.size) {
                if (points[i].kind == TripKind.JUMP || TripStretch.between(points[i - 1], points[i]) == TripStretch.LOST) {
                    lines += TripLine(way, known = true)
                    lines += TripLine(listOf(places[i - 1], places[i]), known = false)
                    way = arrayListOf()
                }
                way += places[i]
            }
            lines += TripLine(way, known = true)
            // A place alone between two stretches with no GPS is no line.
            return lines.filter { it.places.size > 1 }
        }

        /** [places] with none of the ones that the line would pass within [off] of anyway (Douglas and Peucker's way, with no recursion: a day's ride would be too deep for it). */
        private fun simplified(places: List<TripPlace>, off: Double): List<TripPlace> {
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
            return places.filterIndexed { i, _ -> kept[i] }
        }

        /** How far it is from the straight line that goes from [a] to [b] and no further. */
        private fun TripPlace.awayFrom(a: TripPlace, b: TripPlace): Double {
            val east = b.east - a.east
            val north = b.north - a.north
            val length2 = east * east + north * north
            val along = if (length2 == 0.0) 0.0 else ((this.east - a.east) * east + (this.north - a.north) * north) / length2
            val near = max(0.0, min(1.0, along))
            return hypot(this.east - a.east - near * east, this.north - a.north - near * north)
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

/** Where the metres of [shape] go in an area of [wide] by [high] pixels: the same scale both ways, north up, the path in the middle. One smaller than [LEAST_M] is not blown up to fill it. */
internal class TripFrame(shape: TripShape, wide: Float, high: Float) {
    /** Never 0, also before the screen has a size. */
    val pxPerMetre: Double = min(max(wide, 1f) / max(shape.wide, LEAST_M), max(high, 1f) / max(shape.high, LEAST_M))
    private val left = (wide - shape.wide * pxPerMetre) / 2
    private val bottom = (high + shape.high * pxPerMetre) / 2

    fun x(place: TripPlace): Float = (left + place.east * pxPerMetre).toFloat()

    fun y(place: TripPlace): Float = (bottom - place.north * pxPerMetre).toFloat()

    companion object {
        const val LEAST_M = 100.0

        /** How high the area of [shape] would be, for each pixel of its width, to be filled both ways. */
        fun proportion(shape: TripShape): Float = (max(shape.high, LEAST_M) / max(shape.wide, LEAST_M)).toFloat()
    }
}
