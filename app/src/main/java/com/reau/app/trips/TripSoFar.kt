package com.reau.app.trips

import kotlin.math.roundToInt

/**
 * The numbers of what is seen of a trip as they were at each moment of it, for the video: the sum of the page ([TripSum]), each part on its own as in [TripHiding], kept after every point. At the last point of the
 * last part they are those of the whole. It is added up once, before the first frame.
 */
internal class TripSoFar private constructor(private val times: IntArray, private val kept: List<TripTotals>) {
    /**
     * The numbers [tMs] after the start of the trip. The time and the distance with the bike moving grow from one point to the next; the top speed and the climb change at a point. A climb that the whole has and that
     * nothing says yet is 0.
     */
    fun at(tMs: Int): TripTotals {
        val found = times.binarySearch(tMs)
        var i = if (found < 0) maxOf(0, -found - 2) else found
        while (i < times.lastIndex && times[i + 1] <= tMs) i++
        val from = kept[i]
        val to = kept.getOrElse(i + 1) { from }
        val apart = times.getOrElse(i + 1) { times[i] } - times[i]
        val part = if (apart > 0) ((tMs - times[i]).toDouble() / apart).coerceIn(0.0, 1.0) else 0.0
        fun between(a: Int, b: Int) = a + ((b - a) * part).roundToInt()
        return from.copy(
            movingMeters = between(from.movingMeters, to.movingMeters), movingMs = between(from.movingMs, to.movingMs),
            climbM = from.climbM ?: kept.last().climbM?.let { 0 },
        )
    }

    companion object {
        /** Of these [parts] of a trip, each some of its points in a row; null when there is no point in them. */
        fun of(parts: List<List<TripPoint>>): TripSoFar? {
            val times = ArrayList<Int>()
            val kept = ArrayList<TripTotals>()
            var before = TripTotals()
            for (part in parts) {
                val whole = TripSum(begun = true).apply { part.forEach(::add) }.totals
                val sum = TripSum(begun = true)
                for (point in part) {
                    if (!sum.add(point)) continue
                    times += point.tMs
                    kept += together(listOf(before, sum.totals.copy(climbM = whole.climbM?.let { sum.climbedM })))
                }
                before = together(listOf(before, whole))
            }
            return if (kept.isEmpty()) null else TripSoFar(times.toIntArray(), kept)
        }
    }
}
