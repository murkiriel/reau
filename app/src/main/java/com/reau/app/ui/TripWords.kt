package com.reau.app.ui

import android.text.format.DateFormat
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.reau.app.R
import com.reau.app.trips.TripDays
import com.reau.app.trips.TripEntry
import com.reau.app.trips.TripSpan
import com.reau.app.trips.TripsSum
import java.text.SimpleDateFormat
import java.time.LocalDate
import java.util.Date
import java.util.Locale
import java.util.SimpleTimeZone

/** The day [epochDay] as the page calls it: today, yesterday, or its name and date, with the year when it is not this one. */
@Composable
internal fun tripDay(epochDay: Long, today: Long): String = when (epochDay) {
    today -> stringResource(R.string.trips_today)
    today - 1 -> stringResource(R.string.trips_yesterday)
    else -> {
        val locale = displayLocale()
        // Kept: what is drawn again and again, as the card of the main screen, does not build a formatter each time.
        remember(epochDay, today, locale) {
            val thisYear = LocalDate.ofEpochDay(epochDay).year == LocalDate.ofEpochDay(today).year
            written(epochDay * TripDays.DAY_MS, 0, if (thisYear) "EEEEdMMMM" else "EEEEdMMMMy", locale).replaceFirstChar { it.titlecase(locale) }
        }
    }
}

/** The part of the calendar that goes over [days], by its name: "21 de dez. – 27 de dez. de 2026", "Dezembro de 2026" or "2026". */
@Composable
internal fun tripPeriod(days: LongRange, span: TripSpan): String {
    val locale = displayLocale()
    fun name(day: Long, skeleton: String) = written(day * TripDays.DAY_MS, 0, skeleton, locale)
    return when (span) {
        TripSpan.WEEK -> "${name(days.first, "dMMM")} – ${name(days.last, "dMMMy")}"
        TripSpan.MONTH -> name(days.first, "MMMMy").replaceFirstChar { it.titlecase(locale) }
        TripSpan.YEAR, TripSpan.ALL -> name(days.first, "y")
    }
}

/** How many trips, how far and for how long: "12 trajetos · 523 km · 14 h 20 min". */
@Composable
internal fun tripsSum(sum: TripsSum, numbers: TripNumbers): String =
    "${pluralStringResource(R.plurals.trips_count, sum.count, sum.count)} · ${numbers.distance(sum.meters)} · ${tripTime(sum.ms)}"

/** From when to when [trip] was, by the clock of where it was; the one being recorded ([current]) goes to now. */
@Composable
internal fun tripHours(trip: TripEntry, current: Boolean): String {
    val locale = displayLocale()
    val start = written(trip.id, trip.startOffsetMin, "HHmm", locale)
    return when {
        current -> "$start – ${stringResource(R.string.trip_now)}"
        !trip.readable -> start
        else -> "$start – ${written(trip.endMs, trip.endOffsetMin, "HHmm", locale)}"
    }
}

/** The day of [ms] as the page calls it ([tripDay]) with its hour and minute, by a clock [offsetMin] ahead of UTC. */
@Composable
internal fun tripDayAndHour(ms: Long, offsetMin: Int, today: Long): String = "${tripDay(TripDays.dayOf(ms, offsetMin), today)}, ${tripHour(ms, offsetMin)}"

/** The hour and minute of [ms], by a clock [offsetMin] ahead of UTC. */
@Composable
internal fun tripHour(ms: Long, offsetMin: Int): String {
    val locale = displayLocale()
    return remember(ms, offsetMin, locale) { written(ms, offsetMin, "HHmm", locale) }
}

/** The same with its seconds, for a replay, where many of them go by in one of the rider's. */
@Composable
internal fun tripSecond(ms: Long, offsetMin: Int): String = written(ms, offsetMin, "HHmmss", displayLocale())

/** The date of [ms], with its year, by a clock [offsetMin] ahead of UTC. */
@Composable
internal fun tripDate(ms: Long, offsetMin: Int): String = written(ms, offsetMin, "dMMMMy", displayLocale())

/** [ms] as "1 h 5 min", to the nearest minute. */
@Composable
internal fun tripTime(ms: Long): String {
    val minutes = TripNumbers.minutesOf(ms)
    return when {
        minutes == 0 -> stringResource(R.string.trip_time_none)
        minutes < MINUTES_PER_HOUR -> stringResource(R.string.trip_time_min, minutes)
        else -> stringResource(R.string.trip_time_h_min, minutes / MINUTES_PER_HOUR, minutes % MINUTES_PER_HOUR)
    }
}

private const val MINUTES_PER_HOUR = 60
private const val MS_PER_MINUTE = 60_000

/** [ms] with the parts of [skeleton] in the order [locale] writes them, by a clock [offsetMin] ahead of UTC. */
private fun written(ms: Long, offsetMin: Int, skeleton: String, locale: Locale): String {
    val format = SimpleDateFormat(DateFormat.getBestDateTimePattern(locale, skeleton), locale)
    format.timeZone = SimpleTimeZone(offsetMin * MS_PER_MINUTE, "")
    return format.format(Date(ms))
}
