package com.reau.app.ui

import androidx.annotation.StringRes
import com.reau.app.R
import com.reau.app.trips.TripTotals

/** One line of a trip's numbers: a time ([ms]), or a [text] ready to show, under its name. */
internal class TripFigure(
    @param:StringRes val label: Int, val tag: String, val ms: Int? = null, val text: String? = null, @param:StringRes val sub: Int? = null,
)

/** The lines of a trip's page, in their order. What there was none of (a stop, a stretch with no GPS) and what the phone did not say (the speed, the altitude) have no line. */
internal fun tripFigures(totals: TripTotals, numbers: TripNumbers): List<TripFigure> = listOfNotNull(
    TripFigure(R.string.trip_distance, "trip_distance", text = numbers.distance(totals.meters.toLong())),
    TripFigure(R.string.trip_total_time, "trip_total_time", ms = totals.totalMs),
    TripFigure(R.string.trip_moving, "trip_moving", ms = totals.movingMs),
    totals.standingMs.takeIf { it > 0 }?.let { TripFigure(R.string.trip_standing, "trip_standing", ms = it) },
    totals.lostMs.takeIf { it > 0 }?.let { TripFigure(R.string.trip_lost, "trip_lost", ms = it) },
    totals.movingAverageCms?.let { TripFigure(R.string.trip_average_moving, "trip_average_moving", text = numbers.speed(it)) },
    totals.averageCms?.let {
        TripFigure(R.string.trip_average, "trip_average", text = numbers.speed(it), sub = R.string.trip_average_sub.takeIf { totals.lostMs > 0 })
    },
    totals.topCms.takeIf { it > 0 }?.let { TripFigure(R.string.trip_top, "trip_top", text = numbers.speed(it)) },
    totals.climbM?.let { TripFigure(R.string.trip_climb, "trip_climb", text = numbers.height(it)) },
)
