package com.reau.app.trips

import kotlin.math.max
import kotlin.math.min

/** The altitudes of some of a trip's time, in metres: the [low]est, the [high]est, and the [mean] over that time. */
internal data class TripRise(val low: Float, val mean: Float, val high: Float)

/**
 * The altitude along a trip, over the sea level ([TripGeoid]) and smoothed for the eyes: the phone's wavers by some metres all the time, so each is the mean of those within [HALF_MS] of it, before and after. It is the average of nothing that was not
 * read: where an altitude is missing for longer than a stretch with no GPS takes ([TripRules.LOST_MS]), or the way was not seen, there is a gap. As in [TripClimb], only differences are to be trusted.
 */
internal class TripHeights private constructor(
    private val times: IntArray,
    private val metres: FloatArray,
    /** Whether the way from each to the next one has its altitude. */
    private val joined: BooleanArray,
) {
    val low: Float = metres.min()
    val high: Float = metres.max()

    /** The altitude [tMs] after the start of the trip, or NaN when it is not known. Nothing is made on the heap: it is asked for at each frame. */
    fun at(tMs: Int): Float {
        val found = times.binarySearch(tMs)
        // The first one after it, when none is of that very moment.
        val next = -found - 1
        return when {
            found >= 0 -> metres[found]
            next == 0 || next == times.size || !joined[next - 1] -> Float.NaN
            else -> {
                val part = (tMs - times[next - 1]).toFloat() / (times[next] - times[next - 1])
                metres[next - 1] + (metres[next] - metres[next - 1]) * part
            }
        }
    }

    /** As [at], with a moment before the first altitude or after the last one taken as theirs: what is marked at the stop where a ride ends comes after its last point. */
    fun within(tMs: Int): Float = at(tMs.coerceIn(times.first(), times.last()))

    /** The altitudes from [startMs] to [endMs] in [parts] of the same time each; a part is null when nothing says how high the bike was in it. */
    fun pieces(startMs: Int, endMs: Int, parts: Int): List<TripRise?> {
        val each = (endMs - startMs).toDouble() / parts
        val lows = FloatArray(parts) { Float.MAX_VALUE }
        val highs = FloatArray(parts) { -Float.MAX_VALUE }
        val sums = DoubleArray(parts)
        val ms = DoubleArray(parts)
        for (i in 0 until times.lastIndex) {
            val from = (times[i] - startMs).toDouble()
            val to = (times[i + 1] - startMs).toDouble()
            if (!joined[i] || to <= from) continue
            val slope = (metres[i + 1] - metres[i]) / (to - from)
            for (part in max(0, (from / each).toInt())..min((to / each).toInt(), parts - 1)) {
                val a = max(from, part * each)
                val b = min(to, (part + 1) * each)
                if (b <= a) continue
                val atA = (metres[i] + (a - from) * slope).toFloat()
                val atB = (metres[i] + (b - from) * slope).toFloat()
                lows[part] = minOf(lows[part], atA, atB)
                highs[part] = maxOf(highs[part], atA, atB)
                sums[part] += (atA + atB) / 2.0 * (b - a)
                ms[part] += b - a
            }
        }
        return List(parts) { if (ms[it] > 0) TripRise(lows[it], (sums[it] / ms[it]).toFloat(), highs[it]) else null }
    }

    companion object {
        const val HALF_MS = 15_000

        /**
         * The altitudes of [points], or null when the phone gave none for most of the way: of the time that the bike moved, or went by a way that the GPS did not see, at least half has to have it. The points that the
         * numbers of the trip leave out are left out here too.
         */
        fun of(points: List<TripPoint>, geoid: TripGeoid = TripGeoid.phone): TripHeights? = of(TripAltitudes(geoid).apply { points.forEach(::add) })

        /** The same of a trip in [parts], with something between them that is not to be told: each is smoothed with its own altitudes alone, and nothing is known between two of them. */
        fun ofParts(parts: List<List<TripPoint>>, geoid: TripGeoid = TripGeoid.phone): TripHeights? {
            val read = TripAltitudes(geoid)
            for (part in parts) {
                read.cut()
                part.forEach(read::add)
            }
            return of(read)
        }

        private fun of(read: TripAltitudes): TripHeights? {
            if (read.covered == 0L || read.covered * 2 < read.way) return null
            // One with nothing on either side draws no line, and says nothing of the way.
            val kept = read.times.indices.filter { read.joined(it - 1) || read.joined(it) }
            val smooth = smoothed(read)
            return TripHeights(
                IntArray(kept.size) { read.times[kept[it]] }, FloatArray(kept.size) { smooth[kept[it]] },
                BooleanArray(kept.size) { read.joined(kept[it]) },
            )
        }

        /** The mean around each of the altitudes read, within its run of joined ones. */
        private fun smoothed(read: TripAltitudes): FloatArray {
            val smooth = FloatArray(read.times.size)
            var first = 0
            var from = 0
            var to = 0
            var sum = 0.0
            for (i in read.times.indices) {
                if (i > 0 && !read.joined(i - 1)) {
                    first = i
                    from = i
                    to = i
                    sum = 0.0
                }
                while (to < read.times.size && read.sameRun(first, to) && read.times[to] - read.times[i] <= HALF_MS) sum += read.metres[to++]
                while (read.times[i] - read.times[from] > HALF_MS) sum -= read.metres[from++]
                smooth[i] = (sum / (to - from)).toFloat()
            }
            return smooth
        }
    }
}

/** The altitudes of a trip as they were read, taken in point by point. */
private class TripAltitudes(private val geoid: TripGeoid) {
    val times = ArrayList<Int>()
    val metres = ArrayList<Float>()
    private val links = ArrayList<Boolean>()

    /** The time of the way, and how much of it has its altitude. */
    var way = 0L
        private set
    var covered = 0L
        private set

    private var sum = TripSum()
    private var latest: TripPoint? = null

    /** The way was not seen since the latest altitude. */
    private var broken = false

    /** Whether the way from the altitude [i] to the next is one of them. */
    fun joined(i: Int): Boolean = links.getOrElse(i) { false }

    /** Whether the altitude [i] is in the run that begins with [first], when all before it are. */
    fun sameRun(first: Int, i: Int): Boolean = i == first || joined(i - 1)

    /** What comes next is another part of the trip, which may begin with a stop and follows nothing. */
    fun cut() {
        sum = TripSum(begun = true)
        latest = null
    }

    fun add(point: TripPoint) {
        val before = sum.last
        if (!sum.add(point)) return
        val stretch = before?.let { TripStretch.between(it, point) }
        if (before != null && stretch != null && stretch != TripStretch.STANDING) way += TripStretch.wayMs(stretch, before, point)
        if (stretch == TripStretch.LOST) broken = true
        val altitude = geoid.seaLevel(point) ?: return
        link(point, before, stretch)
        times += point.tMs
        metres += altitude
        latest = point
        broken = false
    }

    /** Whether the way from the latest altitude to the one of [point] has its altitude; [before] is the point before it, and [stretch] what there was between the two. */
    private fun link(point: TripPoint, before: TripPoint?, stretch: TripStretch?) {
        val last = latest
        if (last != null) {
            val stood = last === before && stretch == TripStretch.STANDING
            val join = !broken && (stood || point.tMs - last.tMs <= TripRules.LOST_MS)
            links += join
            if (join && !stood) covered += point.tMs - last.tMs
        } else if (times.isNotEmpty()) {
            links += false
        }
    }
}
