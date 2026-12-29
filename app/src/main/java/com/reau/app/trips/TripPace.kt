package com.reau.app.trips

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** The speeds of some of a trip's time, in cm/s: the [low]est, the [high]est, and the [mean] over that time. */
internal data class TripPace(val low: Int, val mean: Int, val high: Int) {
    companion object {
        /**
         * The speeds of [replay] from its start to its end, in [parts] of the same time each. A stop is a speed of 0. A part is null when nothing says how fast the bike went in it: a stretch with no GPS is a gap, never a
         * line from one side to the other.
         */
        fun of(replay: TripReplay, parts: Int): List<TripPace?> {
            val each = (replay.endMs - replay.startMs).toDouble() / parts
            val sums = arrayOfNulls<Sum>(parts)
            for (leg in replay.legs) {
                val speed = (if (leg.stretch == TripStretch.STANDING) 0 else leg.speedCms.takeIf { leg.stretch == TripStretch.MOVING }) ?: continue
                val from = leg.from - replay.startMs
                val to = leg.to - replay.startMs
                for (i in (from / each).toInt()..min((to / each).toInt(), parts - 1)) {
                    val ms = min(to.toDouble(), (i + 1) * each) - max(from.toDouble(), i * each)
                    if (ms > 0) (sums[i] ?: Sum().also { sums[i] = it }).add(speed, ms)
                }
            }
            return sums.map { it?.pace }
        }

        /** The parts of [paces] that something is known of, as they follow one another with none missing between them. */
        fun <T : Any> runs(paces: List<T?>): List<IntRange> {
            val runs = ArrayList<IntRange>()
            for (i in paces.indices) {
                val last = runs.lastOrNull()
                if (paces[i] == null) continue
                if (last?.last == i - 1) runs[runs.lastIndex] = last.first..i else runs += i..i
            }
            return runs
        }
    }

    private class Sum {
        private var low = Int.MAX_VALUE
        private var high = 0
        private var way = 0.0
        private var ms = 0.0

        fun add(speed: Int, forMs: Double) {
            low = min(low, speed)
            high = max(high, speed)
            way += speed * forMs
            ms += forMs
        }

        val pace: TripPace get() = TripPace(low, (way / ms).roundToInt(), high)
    }
}
