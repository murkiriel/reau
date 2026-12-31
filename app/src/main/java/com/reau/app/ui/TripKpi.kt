package com.reau.app.ui

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.reau.app.R
import com.reau.app.trips.TripSent

/**
 * The numbers that a picture or a video of a trip may have, each with its icon and its name. [tag] is what is kept of the choice, and for the eight of the page it is [TripFigure.tag]. A [moment] one is how the bike was at one
 * moment, and only a video has it.
 */
internal enum class TripKpi(val tag: String, @param:DrawableRes val icon: Int, @param:StringRes val label: Int, val moment: Boolean = false) {
    DISTANCE("trip_distance", R.drawable.ic_kpi_road, R.string.trip_distance),
    TOTAL_TIME("trip_total_time", R.drawable.ic_kpi_stopwatch, R.string.trip_total_time),
    MOVING("trip_moving", R.drawable.ic_kpi_moving, R.string.trip_moving),
    STANDING("trip_standing", R.drawable.ic_kpi_stopped, R.string.trip_standing),
    AVERAGE_MOVING("trip_average_moving", R.drawable.ic_kpi_gauge_whole, R.string.trip_average_moving),
    AVERAGE("trip_average", R.drawable.ic_kpi_gauge_dashed, R.string.trip_average),
    TOP("trip_top", R.drawable.ic_kpi_gauge_most, R.string.trip_top),
    CLIMB("trip_climb", R.drawable.ic_kpi_climb, R.string.trip_climb),
    SPEED_NOW("trip_speed_now", R.drawable.ic_kpi_gauge_whole, R.string.trip_speed_now, moment = true),
    CLOCK("trip_clock", R.drawable.ic_kpi_clock, R.string.trip_clock, moment = true),
    ALTITUDE_NOW("trip_altitude_now", R.drawable.ic_kpi_climb, R.string.trip_altitude_now, moment = true),
    ;

    companion object {
        /** A picture or a video has at least one number and at most these. */
        const val MOST = 6

        /** What a trip with no times has to say, and nothing else is picked for it. */
        val UNTIMED = listOf(DISTANCE, CLIMB)

        /** What both have until the rider picks otherwise, in this order. */
        val DEFAULT = listOf(DISTANCE, TOTAL_TIME, MOVING, AVERAGE_MOVING, TOP, CLIMB)

        /** What may be picked for a video ([video]), or for a picture, which has nothing of one moment. */
        fun all(video: Boolean): List<TripKpi> = entries.filter { video || !it.moment }

        fun of(tag: String): TripKpi? = entries.firstOrNull { it.tag == tag }

        /** What the [kept] tags come to for a video or a picture: the ones that it may have, each once, in their order, [MOST] at most; the default when none is left. */
        fun chosen(kept: List<String>, video: Boolean): List<TripKpi> =
            kept.mapNotNull(::of).filter { video || !it.moment }.distinct().take(MOST).ifEmpty { DEFAULT }
    }
}

/** What is written on the picture or the video of [sent] with the numbers [listed]: its days, hours and numbers are those of what is seen of it. */
@Composable
internal fun tripCardWords(sent: TripSent, numbers: TripNumbers, listed: List<TripKpi>, hidden: Boolean): TripCardWords {
    // Of one with no times, neither the day nor the hours are of a ride: none is written.
    val day = if (sent.untimed) stringResource(R.string.trip_untimed) else tripDate(sent.startMs, sent.startOffsetMin)
    val hours = if (sent.untimed) "" else "${tripHour(sent.startMs, sent.startOffsetMin)} – ${tripHour(sent.endMs, sent.endOffsetMin)}"
    val whole = tripFigures(sent.seen.totals, numbers).associateBy { it.tag }
    val figures = listed.map { kpi ->
        val figure = whole[kpi.tag]
        val value = when {
            // How it was at one moment: each frame of the video has its own.
            kpi.moment -> ""
            figure != null -> figure.text ?: tripTime((figure.ms ?: 0).toLong())
            // With no stop the page has no line for it, and it is still a number: none of the time.
            kpi == TripKpi.STANDING -> tripTime(0)
            else -> "–"
        }
        value to stringResource(kpi.label)
    }
    val marks = TripCardWords.Marks(
        stringResource(R.string.trip_start), stringResource(R.string.trip_end), stringResource(R.string.trip_no_signal), stringResource(R.string.trip_north),
    )
    val said = if (hidden) stringResource(R.string.trip_hidden) else null
    val (name, under) = when {
        sent.called.isEmpty() -> day to hours
        sent.untimed -> sent.called to ""
        else -> sent.called to "$day · $hours"
    }
    return TripCardWords(name, under, figures, marks, said, listed.map { it.tag })
}
