package com.reau.app.ui

import com.reau.app.trips.TripHeights
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * The three lines of a chart of altitudes, in the rider's unit: the lowest one at [bottom], the others a [step] and two over it. [perMetre] is how many of the unit a metre has.
 */
internal data class TripRiseAxis(val bottom: Int, val step: Int, val perMetre: Double) {
    /** The numbers of the lines, from the top one down. */
    val words: List<String> get() = listOf(bottom + step * 2, bottom + step, bottom).map { it.toString() }

    /** Where [metres] is, from 0 at the lowest line to 1 at the top one. */
    fun level(metres: Float): Float = ((metres * perMetre - bottom) / (step * 2)).toFloat()
}

private const val FEET_PER_METRE = 3.28084

/**
 * The least that a chart spans, half from each of its lines to the next: 50 m, or 200 ft. A road that is nearly flat has some metres of noise alone, which over the whole height of the chart would look like
 * mountains.
 */
private const val LEAST_STEP_M = 25
private const val LEAST_STEP_FT = 100
private val STEPS = listOf(25, 50, 100, 200, 500, 1_000, 2_000, 5_000, 10_000)

/** The lowest line is a number of this many, for the smallest step, and of that many for the others. */
private const val FINE = 5
private const val ROUND = 10

/** The unit of a height, for the numbers of a chart, which have none. */
internal val TripNumbers.heightUnit: String get() = if (miles) "ft" else "m"

/** The lines that hold all from [low] to [high] metres, with these in the middle of them. */
internal fun TripNumbers.riseAxis(low: Float, high: Float): TripRiseAxis {
    val per = if (miles) FEET_PER_METRE else 1.0
    val middle = (low + high) / 2 * per
    val least = if (miles) LEAST_STEP_FT else LEAST_STEP_M
    fun bottom(step: Int): Int {
        val round = if (step > LEAST_STEP_M) ROUND else FINE
        return floor((middle - step) / round).toInt() * round
    }
    val step = STEPS.filter { it >= least }.firstOrNull { bottom(it) <= low * per && bottom(it) + it * 2 >= high * per } ?: STEPS.last()
    return TripRiseAxis(bottom(step), step, per)
}

/** An altitude as it is said, which is only about right: to the nearest ten of the rider's unit. */
internal fun TripNumbers.aboutHeight(metres: Float): String {
    val inUnit = metres * if (miles) FEET_PER_METRE else 1.0
    val about = (inUnit / ROUND).roundToInt() * ROUND
    // Written as it is: back in metres first, 110 ft would be read as 112.
    return heightOf(about)
}

/** The altitude [tMs] after the start of the trip, as it is said; a dash where it is not known. */
internal fun TripNumbers.heightAt(heights: TripHeights, tMs: Int): String = heights.at(tMs).let { if (it.isNaN()) "–" else aboutHeight(it) }
