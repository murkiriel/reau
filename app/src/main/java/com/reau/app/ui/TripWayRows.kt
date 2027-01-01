package com.reau.app.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.reau.app.R
import com.reau.app.trips.TripStop

/** What a row of the way is marked with on its line. */
internal enum class WayMark { START, PLACE, END, NOW, OFF }

/** One row of the way: its [mark], with the [number] of a place, its hour and distance, each null when not known, and what it is called; [stop] is the place that the pencil changes. */
internal class WayRow(
    val mark: WayMark, val title: String, val hour: String?, val far: String?, val number: Int = 0, val stop: TripStop? = null,
)

/** What a place with no name is called, by its number. */
@Composable
internal fun placeLabel(number: Int): String = stringResource(R.string.trip_places_gpx_name, number)

/** The width of the column of the hours; 0 when there are none, and null when they are too wide for one beside the names, and go with the distances. */
@Composable
internal fun hourColumn(hours: List<String>, wide: Dp): Dp? {
    val measurer = rememberTextMeasurer()
    val style: TextStyle = MaterialTheme.typography.bodySmall
    val density = LocalDensity.current
    val widest = remember(hours, style, density) { hours.maxOfOrNull { measurer.measure(it, style).size.width } ?: 0 }
    val dp = with(density) { widest.toDp() }
    return when {
        widest == 0 -> 0.dp
        dp > wide * HOURS_PART -> null
        else -> maxOf(dp, HOURS_LEAST)
    }
}

@Composable
internal fun placeRow(ui: TripUi, stop: TripStop, index: Int, mark: WayMark): WayRow {
    val title = stop.name.ifEmpty { placeLabel(index + 1) }
    val hour = stop.atMs?.takeIf { !ui.trip.untimed }?.let { tripHour(it, stop.offsetMin) }
    return WayRow(mark, title, hour, stop.meters?.let { ui.numbers.distance(it.toLong()) }, index + 1, stop)
}

/** Where the trip started and where it ended, or where the bike is while it is being recorded. */
@Composable
internal fun endRows(ui: TripUi): Pair<WayRow, WayRow> {
    val trip = ui.trip
    val timed = !trip.untimed
    val start = WayRow(
        WayMark.START, stringResource(R.string.trip_way_start), if (timed) tripHour(trip.id, trip.startOffsetMin) else null,
        if (trip.readable) ui.numbers.none else null,
    )
    val far = if (trip.readable) ui.numbers.distance(trip.totals.meters.toLong()) else null
    val end = if (ui.current) {
        WayRow(WayMark.NOW, stringResource(R.string.trip_way_now), null, far)
    } else {
        WayRow(WayMark.END, stringResource(R.string.trip_way_end), if (timed && trip.readable) tripHour(trip.endMs, trip.endOffsetMin) else null, far)
    }
    return start to end
}

/** The hours go beside the line while the widest of them takes no more than this part of the card. */
private const val HOURS_PART = 0.2f
private val HOURS_LEAST = 43.dp
