package com.reau.app.ui

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import com.reau.app.R
import com.reau.app.trips.TripEntry
import com.reau.app.trips.TripTotals

/** One of a trip's numbers, with its [icon]: a time ([ms]), or a [text] ready to show, under its name. */
internal class TripFigure(
    @param:StringRes val label: Int, val tag: String, @param:DrawableRes val icon: Int,
    val ms: Int? = null, val text: String? = null, @param:StringRes val sub: Int? = null,
) {
    /** It is worked out and no reading: its text has a "≈" before it, and a screen reader is told in words. */
    var about = false
        private set

    fun worked() = TripFigure(label, tag, icon, ms, text?.let { "≈ $it" }, sub).also { it.about = true }
}

/**
 * The numbers of a trip, in their order. What there was none of (a stop, a stretch with no GPS) and what the phone did not say (the speed, the altitude) have none. The times shown add up to the total shown
 * ([shownTimes]).
 */
internal fun tripFigures(totals: TripTotals, numbers: TripNumbers): List<TripFigure> {
    val times = shownTimes(totals)
    return listOfNotNull(
        TripFigure(R.string.trip_distance, "trip_distance", R.drawable.ic_kpi_road, text = numbers.distance(totals.meters.toLong())),
        TripFigure(R.string.trip_total_time, "trip_total_time", R.drawable.ic_kpi_stopwatch, ms = totals.totalMs),
        TripFigure(R.string.trip_moving, "trip_moving", R.drawable.ic_kpi_moving, ms = totals.movingMs),
        times.standingMs.takeIf { totals.standingMs > 0 }?.let { TripFigure(R.string.trip_standing, "trip_standing", R.drawable.ic_kpi_stopped, ms = it) },
        times.lostMs.takeIf { totals.lostMs > 0 }?.let { TripFigure(R.string.trip_lost, "trip_lost", R.drawable.ic_kpi_no_gps, ms = it) },
        totals.movingAverageCms?.let {
            TripFigure(R.string.trip_average_moving, "trip_average_moving", R.drawable.ic_kpi_gauge_whole, text = numbers.speed(it))
        },
        totals.averageCms?.let {
            val sub = R.string.trip_average_sub.takeIf { totals.lostMs > 0 }
            TripFigure(R.string.trip_average, "trip_average", R.drawable.ic_kpi_gauge_dashed, text = numbers.speed(it), sub = sub)
        },
        totals.topCms.takeIf { it > 0 }?.let { TripFigure(R.string.trip_top, "trip_top", R.drawable.ic_kpi_gauge_most, text = numbers.speed(it)) },
        totals.climbM?.let { TripFigure(R.string.trip_climb, "trip_climb", R.drawable.ic_kpi_climb, text = numbers.height(it)) },
    )
}

/**
 * Of one with no times, only what comes of the places: how far, and how much climbed. On the page of a trip, whose replay is the [ride], the highest speed is that of its chart when the trip has
 * none that was read and the chart is worked out ([com.reau.app.trips.TripReplay.guessed]).
 */
internal fun tripFiguresOf(trip: TripEntry, numbers: TripNumbers, ride: TripRide? = null): List<TripFigure> {
    val top = ride?.takeIf { trip.totals.topCms == 0 && it.replay.guessed }?.top
    val figures = tripFigures(if (top != null) trip.totals.copy(topCms = top) else trip.totals, numbers)
    return figures.map { if (top != null && it.tag == "trip_top") it.worked() else it }.filter { !trip.untimed || it.tag in UNTIMED_FIGURES }
}

private val UNTIMED_FIGURES = setOf("trip_distance", "trip_climb")

/** The time standing and with no GPS as they are shown, in whole minutes. */
internal class TripShownTimes(val standingMs: Int, val lostMs: Int)

/**
 * Each time rounded on its own, the parts may not add up to the total. The total and the time moving stay as they are everywhere (the picture and the video show them); the time standing and the one with no GPS share
 * what is left of the total in minutes, each at least its whole ones, the spare one going to the larger remainder.
 */
internal fun shownTimes(totals: TripTotals): TripShownTimes {
    val left = TripNumbers.minutesOf(totals.totalMs.toLong()) - TripNumbers.minutesOf(totals.movingMs.toLong())
    var standing = totals.standingMs / MINUTE_MS
    var lost = totals.lostMs / MINUTE_MS
    var spare = left - standing - lost
    for (standingFirst in if (totals.standingMs % MINUTE_MS >= totals.lostMs % MINUTE_MS) listOf(true, false) else listOf(false, true)) {
        if (spare <= 0) break
        if (standingFirst) standing++ else lost++
        spare--
    }
    return TripShownTimes(standing * MINUTE_MS, lost * MINUTE_MS)
}

private const val MINUTE_MS = 60_000
