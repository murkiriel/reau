package com.reau.app.ui

import android.content.res.Resources
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalResources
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

/** The words of the screen's language, and how a day, an hour and a time taken are written in it: what a picture or a video is written with. */
internal class TripSay(val text: (Int) -> String, val date: (Long, Int) -> String, val hour: (Long, Int) -> String, val time: (Long) -> String)

private const val MINUTES_PER_HOUR = 60

/** [ms] as "1 h 5 min", to the nearest minute ([tripTime]). */
internal fun Resources.tripTime(ms: Long): String {
    val minutes = TripNumbers.minutesOf(ms)
    return when {
        // Nothing at all, as with no trip kept, is "0 min".
        minutes == 0 && ms > 0 -> getString(R.string.trip_time_none)
        minutes < MINUTES_PER_HOUR -> getString(R.string.trip_time_min, minutes)
        else -> getString(R.string.trip_time_h_min, minutes / MINUTES_PER_HOUR, minutes % MINUTES_PER_HOUR)
    }
}

/** The words of a picture or a video as the screen says them ([TripSay]). */
@Composable
internal fun tripSay(): TripSay {
    val resources = LocalResources.current
    val locale = displayLocale()
    return TripSay(
        text = { resources.getString(it) },
        date = { ms, offsetMin -> written(ms, offsetMin, "dMMMMy", locale) },
        hour = { ms, offsetMin -> written(ms, offsetMin, "HHmm", locale) },
        time = { resources.tripTime(it) },
    )
}

/** What is written on the picture or the video of [sent] with the numbers [listed]: its days, hours and numbers are those of what is seen of it. */
@Composable
internal fun tripCardWords(sent: TripSent, numbers: TripNumbers, listed: List<TripKpi>, hidden: Boolean): TripCardWords =
    tripCardWordsOf(sent, numbers, listed, hidden, tripSay())

internal fun tripCardWordsOf(sent: TripSent, numbers: TripNumbers, listed: List<TripKpi>, hidden: Boolean, say: TripSay): TripCardWords {
    // Of one with no times, neither the day nor the hours are of a ride: none is written.
    val day = if (sent.untimed) say.text(R.string.trip_untimed) else say.date(sent.startMs, sent.startOffsetMin)
    val hours = if (sent.untimed) "" else "${say.hour(sent.startMs, sent.startOffsetMin)} – ${say.hour(sent.endMs, sent.endOffsetMin)}"
    val whole = tripFigures(sent.seen.totals, numbers).associateBy { it.tag }
    val figures = listed.map { kpi ->
        val figure = whole[kpi.tag]
        val value = when {
            // How it was at one moment: each frame of the video has its own.
            kpi.moment -> ""
            figure != null -> figure.text ?: say.time((figure.ms ?: 0).toLong())
            // With no stop the page has no line for it, and it is still a number: none of the time.
            kpi == TripKpi.STANDING -> say.time(0)
            else -> "–"
        }
        value to say.text(kpi.label)
    }
    val marks = TripCardWords.Marks(
        say.text(R.string.trip_start), say.text(R.string.trip_end), say.text(R.string.trip_no_signal), say.text(R.string.trip_north),
        say.text(R.string.trip_places_title), say.text(R.string.trip_sign),
    )
    val said = if (hidden) say.text(R.string.trip_hidden) else null
    val (name, under) = when {
        sent.called.isEmpty() -> day to hours
        sent.untimed -> sent.called to ""
        else -> sent.called to "$day · $hours"
    }
    return TripCardWords(name, under, figures, marks, said, listed.map { it.tag })
}
