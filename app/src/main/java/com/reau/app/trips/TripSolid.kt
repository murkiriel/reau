package com.reau.app.trips

import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sqrt

/** How the way from one node of a [TripSolid] to the next is drawn. */
internal enum class TripRib {
    /** With its altitude: the line up in the air, and the curtain under it. */
    RAISED,

    /** Ridden, with no altitude: only on the ground. */
    FLAT,

    /** A way that the GPS did not see: dashed, on the ground. */
    GAP,

    /** No way at all: what was between the two is kept to the rider ([TripHiding]), and nothing is drawn over it. */
    CUT,
}

/**
 * The nodes of a [TripSolid], each [east] and [north] of the middle of the drawing and [up] from its ground, in metres, and the time the bike was there. [up] is NaN where no altitude is known. The way from each
 * to the next is in [ribs], one fewer than the nodes.
 */
internal class TripNodes(val east: FloatArray, val north: FloatArray, val up: FloatArray, val times: IntArray, val ribs: Array<TripRib>) {
    val size: Int get() = times.size
}

/**
 * The path of a trip with its height, for the drawing in three dimensions: the same ground as the flat one ([TripShape]), and over it the smoothed altitude ([TripHeights]), made [taller] by a factor, since a road
 * rises little for how far it goes. It is made once, off the main thread, with no more nodes than a frame of a slow phone draws.
 */
internal class TripSolid private constructor(
    val nodes: TripNodes,
    /** How many times as high as it is the road is drawn, 1 or more. */
    val taller: Int,
    /** The height of the ground of the drawing, in metres of altitude. */
    private val ground: Float,
    private val middle: TripPlace,
    /** About [MOVING_NODES] of the [nodes] at the most (more when the way has many gaps), or all of them when there are no more: what is drawn while the drawing moves. */
    val few: TripNodes,
) {
    /** The farthest a node is from the middle, over the ground, and the highest one over it; neither is 0. */
    val radius: Float = max((0 until nodes.size).maxOf { hypot(nodes.east[it], nodes.north[it]) }, LEAST_RADIUS_M)
    val top: Float = (0 until nodes.size).maxOf { nodes.up[it].takeUnless(Float::isNaN) ?: 0f }

    /** Some of the way ridden has no altitude. */
    val hasFlat: Boolean = TripRib.FLAT in nodes.ribs

    fun east(place: TripPlace): Float = (place.east - middle.east).toFloat()

    fun north(place: TripPlace): Float = (place.north - middle.north).toFloat()

    /** How far from the middle of the drawing, over the ground, the farthest of [places] is; 0 with none. */
    fun reach(places: List<TripPlace>): Float = places.maxOfOrNull { hypot(east(it), north(it)) } ?: 0f

    /** How high over the ground of the drawing the altitude [metres] is drawn; NaN stays NaN. */
    fun up(metres: Float): Float = (metres - ground) * taller

    companion object {
        /** More than the eye tells apart on a phone, and few enough to be drawn again at each frame. */
        const val MOST_NODES = 700

        /**
         * As many as a slow phone draws some thirty times a second, while a finger turns the drawing. It is about so many when there are gaps: the nodes at each side of a gap or a cut stay, however coarse the rest
         * is made.
         */
        const val MOVING_NODES = 160

        /** The road is made taller until its relief is about this part of the drawing's size, never more than [MOST_TALLER] times. */
        private const val RELIEF_PART = 0.15
        const val MOST_TALLER = 50
        private val TALLER = listOf(1, 2, 3, 4, 5, 6, 8, 10, 12, 15, 20, 25, 30, 40, MOST_TALLER)

        /** A relief smaller than this is made taller as if it were this high: what is left of the noise does not become a mountain. */
        const val LEAST_RELIEF_M = 50f

        /** The ground is this part of the relief under the lowest of the road, so that the curtain is seen there too. */
        private const val GROUND_PART = 0.15f
        private const val LEAST_RADIUS_M = 50f

        /** What a node may be off, and how long the way from one to the next may be, as parts of the drawing's size. A long one would be drawn in the wrong order with what is near it. */
        private const val OFF_PART = 1_200.0
        private const val LONG_PART = 40.0

        /** The one of [points], on the ground of [shape] and as high as [heights] say; nothing is drawn across any of the times in [cuts]. */
        fun of(points: List<TripPoint>, shape: TripShape, heights: TripHeights, cuts: Set<Int> = emptySet()): TripSolid? {
            val sum = TripSum()
            val read = points.filter(sum::add)
            if (read.size < 2) return null
            val size = maxOf(shape.wide, shape.high, TripFrame.LEAST_M)
            val relief = max(heights.high - heights.low, LEAST_RELIEF_M)
            val taller = TALLER.lastOrNull { it <= RELIEF_PART * size / relief } ?: 1
            val ground = heights.low - relief * GROUND_PART
            val middle = TripPlace(shape.wide / 2, shape.high / 2)
            val whole = nodesOf(read, TripUnder(shape, middle, cuts), heights) { (it - ground) * taller }
            val nodes = reduced(whole, size, MOST_NODES)
            return TripSolid(nodes, taller, ground, middle, if (nodes.size > MOVING_NODES) reduced(nodes, size, MOVING_NODES) else nodes)
        }

        private fun nodesOf(read: List<TripPoint>, under: TripUnder, heights: TripHeights, upOf: (Float) -> Float): TripNodes {
            val east = FloatArray(read.size)
            val north = FloatArray(read.size)
            val up = FloatArray(read.size)
            read.forEachIndexed { i, point ->
                val place = under.shape.placeOf(point)
                east[i] = (place.east - under.middle.east).toFloat()
                north[i] = (place.north - under.middle.north).toFloat()
                up[i] = upOf(heights.at(point.tMs))
            }
            val ribs = Array(read.size - 1) { i ->
                val a = read[i]
                val b = read[i + 1]
                when {
                    under.cuts.any { it > a.tMs && it <= b.tMs } -> TripRib.CUT
                    !TripStretch.isKnown(a, b) -> TripRib.GAP
                    up[i].isNaN() || up[i + 1].isNaN() -> TripRib.FLAT
                    else -> TripRib.RAISED
                }
            }
            return TripNodes(east, north, up, IntArray(read.size) { read[it].tMs }, ribs)
        }

        /**
         * [whole] with only the nodes that are to be seen (Douglas and Peucker's way, as in [TripShape], with the height in it), coarser until there are no more than [most] of them. Where the way of drawing changes,
         * the node stays.
         */
        private fun reduced(whole: TripNodes, size: Double, most: Int): TripNodes {
            var kept = IntArray(whole.size) { it }
            var off = size / OFF_PART
            var long = size / LONG_PART
            do {
                kept = simplified(whole, kept, TripCoarse(off.toFloat(), long.toFloat()))
                off *= 2
                long *= 2
            } while (kept.size > most && off < size)
            return TripNodes(
                FloatArray(kept.size) { whole.east[kept[it]] }, FloatArray(kept.size) { whole.north[kept[it]] }, FloatArray(kept.size) { whole.up[kept[it]] },
                IntArray(kept.size) { whole.times[kept[it]] }, Array(kept.size - 1) { whole.ribs[kept[it]] },
            )
        }

        private fun simplified(whole: TripNodes, from: IntArray, coarse: TripCoarse): IntArray {
            val kept = BooleanArray(from.size)
            var first = 0
            for (i in 1 until from.size) {
                val rib = whole.ribs[from[first]]
                val ends = i == from.lastIndex || whole.ribs[from[i]] != rib || rib == TripRib.GAP || rib == TripRib.CUT
                if (ends) {
                    keep(whole, from, first..i, coarse, kept)
                    first = i
                }
            }
            var count = 0
            val out = IntArray(from.size)
            for (i in from.indices) if (kept[i]) out[count++] = from[i]
            return out.copyOf(count)
        }

        private fun keep(whole: TripNodes, from: IntArray, run: IntRange, coarse: TripCoarse, kept: BooleanArray) {
            kept[run.first] = true
            kept[run.last] = true
            val stretches = arrayListOf(run)
            while (stretches.isNotEmpty()) {
                val stretch = stretches.removeAt(stretches.lastIndex)
                if (stretch.last - stretch.first < 2) continue
                val a = from[stretch.first]
                val b = from[stretch.last]
                var farthest = -1
                var far = coarse.off
                for (i in stretch.first + 1 until stretch.last) {
                    val away = away(whole, from[i], a, b)
                    if (away > far) {
                        far = away
                        farthest = i
                    }
                }
                val long = hypot(whole.east[b] - whole.east[a], whole.north[b] - whole.north[a]) > coarse.long
                if (farthest < 0 && long) farthest = (stretch.first + stretch.last) / 2
                if (farthest >= 0) {
                    kept[farthest] = true
                    stretches += stretch.first..farthest
                    stretches += farthest..stretch.last
                }
            }
        }

        /** How far the node [p] is from the straight line from the node [a] to the node [b] and no further; one with no altitude is on the ground. */
        private fun away(whole: TripNodes, p: Int, a: Int, b: Int): Float {
            fun up(i: Int) = whole.up[i].let { if (it.isNaN()) 0f else it }
            val x = whole.east[b] - whole.east[a]
            val y = whole.north[b] - whole.north[a]
            val z = up(b) - up(a)
            val px = whole.east[p] - whole.east[a]
            val py = whole.north[p] - whole.north[a]
            val pz = up(p) - up(a)
            val length2 = x * x + y * y + z * z
            val along = if (length2 == 0f) 0f else ((px * x + py * y + pz * z) / length2).coerceIn(0f, 1f)
            val dx = px - along * x
            val dy = py - along * y
            val dz = pz - along * z
            return sqrt(dx * dx + dy * dy + dz * dz)
        }
    }
}

/** The ground that the nodes are put on: the flat drawing, where its [middle] is, and where it is cut. */
private class TripUnder(val shape: TripShape, val middle: TripPlace, val cuts: Set<Int>)

/** How coarse a [TripSolid] is made: what a node may be [off], and how [long] the way from one to the next may be, in metres. */
private class TripCoarse(val off: Float, val long: Float)
