package com.reau.app.ui

import com.reau.app.trips.TripGuess
import com.reau.app.trips.TripHeights
import com.reau.app.trips.TripPace
import com.reau.app.trips.TripPoint
import com.reau.app.trips.TripReading
import com.reau.app.trips.TripReplay
import com.reau.app.trips.TripRise
import com.reau.app.trips.TripShape
import com.reau.app.trips.TripSolid
import com.reau.app.trips.TripStretch
import kotlin.math.roundToInt

/** What a trip goes over: the ground of its path, its altitudes ([heights], null when the phone gave none for most of the way) and the path with them ([solid], null when there are none). */
internal class TripLand(val shape: TripShape, val heights: TripHeights? = null, val solid: TripSolid? = null)

/**
 * What the replay of a trip needs ready: its [points], the trip by its time, its speeds along it, how far ahead of UTC the phone's clock was at each of its moments ([TripReading.offsetAt]), and what it goes over ([land]).
 */
internal class TripRide(
    val points: List<TripPoint>, val replay: TripReplay, val pace: List<TripPace?>, val offsetAt: (Int) -> Int?,
    val land: TripLand,
) {
    val heights: TripHeights? get() = land.heights

    /** The highest of the [pace], or null when no speed at all is known. */
    val top: Int? = pace.maxOfOrNull { it?.high ?: 0 }?.takeIf { it > 0 }

    private val wholeMs = replay.endMs - replay.startMs

    /** The [heights] in the pieces of the trip's time, as the [pace] is. */
    val rise: List<TripRise?> = land.heights?.pieces(replay.startMs, replay.endMs, pace.size).orEmpty()

    /** Each stretch with no GPS, from where to where in the trip's time ([shareOf]): the chart draws them at each frame, and a long trip has thousands of others. */
    val lost: List<Pair<Float, Float>> = replay.legs.filter { it.stretch == TripStretch.LOST }.map { shareOf(it.from) to shareOf(it.to) }

    /** How much of the trip's time had gone by at [tMs], from 0 to 1. */
    fun shareOf(tMs: Int): Float = ((tMs - replay.startMs).toDouble() / wholeMs).toFloat().coerceIn(0f, 1f)

    /** The other way around. */
    fun momentOf(share: Float): Int = replay.startMs + (wholeMs * share.toDouble()).roundToInt()

    companion object {
        /** The pieces of the trip's time that the chart has. */
        private const val PIECES = 240

        /** With [guess], where a file with times said no speed the replay and the chart have about how fast it went ([TripGuess]). */
        fun of(reading: TripReading, shape: TripShape, guess: Boolean = false): TripRide? =
            TripReplay.of(reading.points, shape, guess = if (guess) TripGuess.of(reading.points) else null)?.let {
                val heights = TripHeights.of(reading.points)
                val solid = heights?.let { high -> TripSolid.of(reading.points, shape, high) }
                TripRide(reading.points, it, TripPace.of(it, PIECES), { tMs -> reading.offsetAt(tMs.toLong()) }, TripLand(shape, heights, solid))
            }
    }
}
