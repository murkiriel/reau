package com.reau.app.trips

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * About how fast the bike went in a trip that came from a GPX file, worked out from the distance and the time between its points, for where the file said no speed. It is for the screen alone: it is never kept with the trip
 * nor written in what leaves REau, where it would be taken for a reading.
 *
 * Each value is the mean over [AROUND_MS] before and after. A jump of the GPS counts neither its distance nor its time; where nothing is left of the way, after a place not seen to be ridden to ([TripStretch]) and in a
 * piece shorter than [LEAST_MS], there is none.
 */
internal class TripGuess private constructor(private val cms: IntArray) {
    /** On the way to the point [i] from the one before it, in cm/s; null when nothing can be said. */
    fun to(i: Int): Int? = cms[i].takeIf { it != NONE }

    override fun toString(): String = "TripGuess"

    /** The points [first] to [last] of a trip, all of them ridden from one to the next. */
    private class Run(private val points: List<TripPoint>, private val first: Int, private val last: Int) {
        /** The points that are measured between, [size] of them: not one right after another, which says more of the error than of the way, nor one that only says the same place again. */
        private val kept = IntArray(last - first + 2)
        private var size = 0

        /** From each of [kept] to the next, in m/s, and whether that may be true. */
        private val pace: DoubleArray
        private val sure: BooleanArray
        private val startMs: Int get() = points[first].tMs
        private val endMs: Int get() = timeOf(size - 1)

        init {
            keep()
            pace = DoubleArray(max(0, size - 1)) { metres(kept[it], kept[it + 1]) * 1_000 / (timeOf(it + 1) - timeOf(it)) }
            sure = BooleanArray(pace.size, ::isSure)
        }

        private fun timeOf(k: Int) = points[kept[k]].tMs

        private fun metres(a: Int, b: Int) = TripGeo.meters(points[a], points[b])

        private fun keep() {
            kept[size++] = first
            var again = first
            for (i in first + 1..last) {
                val from = points[kept[size - 1]]
                val at = points[i]
                when {
                    at.latE7 == from.latE7 && at.lonE7 == from.lonE7 -> again = i
                    at.tMs - from.tMs < APART_MS -> Unit
                    else -> {
                        if (stood(from, points[again], at)) kept[size++] = again
                        kept[size++] = i
                    }
                }
            }
            if (points[again].tMs > timeOf(size - 1)) kept[size++] = again
        }

        /** The same place from [from] to [again] and then [at]: the bike stood there, and it is not that the GPS was late to say the next one. */
        private fun stood(from: TripPoint, again: TripPoint, at: TripPoint): Boolean {
            val ms = at.tMs - again.tMs
            val longMs = at.tMs - from.tMs
            if (again.tMs <= from.tMs || ms <= 0 || longMs <= LATE_MS) return false
            return longMs > TripRules.LOST_MS || TripGeo.meters(again, at) * 1_000 / ms <= LEAVES_MPS
        }

        /** No bike goes so fast, or none goes so much faster than in most of the five pieces around it and is back at once: the GPS jumped. */
        private fun isSure(k: Int): Boolean {
            if (pace[k] > TripRules.MOST_MPS) return false
            val from = (k - 2).coerceIn(0, max(0, pace.size - BESIDE))
            val beside = pace.copyOfRange(from, min(pace.size, from + BESIDE)).apply { sort() }
            // How long nobody saw it: not the time of a place said again, in which it is known that it did not go.
            val seconds = (timeOf(k + 1) - points[kept[k + 1] - 1].tMs) / 1_000.0
            return pace[k] <= beside[(beside.size - 1) / 2] + (GAINS_MPS2 * seconds).coerceIn(GAINS_MPS2, MOST_GAIN_MPS)
        }

        /** Writes in [cms] the speed of the way to each point. */
        fun into(cms: IntArray) {
            if (size < 2 || endMs - startMs < LEAST_MS) return
            var low = 0
            for (i in first + 1..last) {
                if (points[i].tMs == points[i - 1].tMs) continue
                val middle = points[i - 1].tMs + (points[i].tMs - points[i - 1].tMs) / 2
                while (low < pace.lastIndex && timeOf(low + 1) <= middle - AROUND_MS) low++
                cms[i] = mean(low, max(middle - AROUND_MS, startMs), min(middle + AROUND_MS, endMs), middle)
            }
        }

        /** The mean from [fromMs] to [toMs], [low] being the first piece in it: 0 when around the [middle] the bike did not leave its place, and [NONE] when less than half of that time is [sure]. */
        private fun mean(low: Int, fromMs: Int, toMs: Int, middle: Int): Int {
            var way = 0.0
            var ms = 0
            var here = low
            var k = low
            while (k < pace.size && timeOf(k) < toMs) {
                if (timeOf(k) <= middle) here = k
                val within = min(timeOf(k + 1), toMs) - max(timeOf(k), fromMs)
                if (sure[k] && within > 0) {
                    way += pace[k] * within
                    ms += within
                }
                k++
            }
            if (ms == 0 || ms * 2 < toMs - fromMs) return NONE
            val mps = way / ms
            return if (mps < SLOW_MPS && stands(here, middle)) 0 else (mps * CMS_PER_MPS).roundToInt()
        }

        /** Whether the bike is less than [STANDS_M] from where it was at the start of the piece [here] for [STANDS_MS] before and after the [middle]: what the GPS wavers in a stop is no speed. */
        private fun stands(here: Int, middle: Int): Boolean {
            // The next one always, however late the GPS was to say it: it is what tells that the bike went.
            var before = here
            var after = here + 1
            while (before > 0 && timeOf(before - 1) >= middle - STANDS_MS) before--
            while (after < size - 1 && timeOf(after + 1) <= middle + STANDS_MS) after++
            return (before..after).all { metres(kept[here], kept[it]) < STANDS_M }
        }
    }

    companion object {
        private const val NONE = -1
        private const val CMS_PER_MPS = 100
        private const val AROUND_MS = 3_000

        /** Nothing is said of a piece of way shorter than this. */
        private const val LEAST_MS = 3_000
        private const val APART_MS = 800

        /** A GPS that says each place more than once has the next one by then. */
        private const val LATE_MS = 5_000

        /** Or, later than that, a bike that had stood does not get as far as this all at once. */
        private const val LEAVES_MPS = 10.0
        private const val BESIDE = 5

        /** What a bike gains in a second, and the most over its neighbours that a longer piece may have. */
        private const val GAINS_MPS2 = 5.0
        private const val MOST_GAIN_MPS = 15.0

        /** As the recorder has it: slower than [TripRules.STOP_MPS] for [TripRules.STOP_READINGS] seconds, the bike stands. */
        private const val STANDS_MS = TripRules.STOP_READINGS * 1_000
        private const val STANDS_M = TripRules.STOP_MPS * TripRules.STOP_READINGS
        private const val SLOW_MPS = 5.0

        /** Of the [points] of a trip with times; null when they did not come from a GPX file: of a ride that REau recorded nothing is worked out. */
        fun of(points: List<TripPoint>): TripGuess? {
            if (points.isEmpty() || !points.all(::isOfFile)) return null
            val cms = IntArray(points.size) { NONE }
            var first = 0
            for (i in 1..points.size) {
                if (i < points.size && isRidden(points[i - 1], points[i])) continue
                if (i - first > 1) Run(points, first, i - 1).into(cms)
                first = i
            }
            return TripGuess(cms)
        }

        /** A point of a GPX file says nothing of its errors ([TripGpxReader]); one of the phone's GPS does. */
        private fun isOfFile(point: TripPoint): Boolean = point.errorM == 0 && point.altitudeErrorM == null

        private fun isRidden(from: TripPoint, to: TripPoint): Boolean = to.tMs >= from.tMs && TripStretch.between(from, to) == TripStretch.MOVING
    }
}
