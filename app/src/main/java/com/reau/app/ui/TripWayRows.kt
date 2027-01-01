package com.reau.app.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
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

/**
 * One row of the way: its [mark], with the [number] of a place, its hour and distance, each null when not known, and what it is called; [stop] is the place that the pencil changes. Compared whole, so that the rows
 * that did not change are not composed again as more of them are shown.
 */
@Immutable
internal data class WayRow(
    val mark: WayMark, val title: String, val hour: String?, val far: String?, val number: Int = 0, val stop: TripStop? = null,
) {
    override fun toString(): String = "WayRow"
}

/** What a place with no name is called, by its number. */
@Composable
internal fun placeLabel(number: Int): String = stringResource(R.string.trip_places_gpx_name, number)

/**
 * The width of the column of the hours in a card [wide]; 0 when there are none, and null when a column would leave the names too little room beside it, as with large letters, and they go with the distances.
 */
@Composable
internal fun hourColumn(hours: List<String>, wide: Dp): Dp? {
    val measurer = rememberTextMeasurer()
    val style: TextStyle = MaterialTheme.typography.bodySmall
    val density = LocalDensity.current
    // The longest of them alone: hundreds are not measured again as more places are shown.
    val longest = hours.sortedByDescending { it.length }.take(MEASURED)
    val widest = remember(longest, style, density) { longest.maxOfOrNull { measurer.measure(it, style).size.width } ?: 0 }
    val dp = with(density) { widest.toDp() }
    return when {
        widest == 0 -> 0.dp
        wide - maxOf(dp, HOURS_LEAST) - BESIDE_NAME * density.fontScale.coerceAtLeast(1f) < NAME_LEAST * density.fontScale -> null
        else -> maxOf(dp, HOURS_LEAST)
    }
}

/**
 * The rows of all the places, those off the way after the others, made once for what they are made of: as more are shown, and at each new point of the trip being recorded, none is made again. The title is empty for a
 * place with no name.
 */
@Composable
internal fun placeRows(ui: TripUi): List<WayRow> {
    val locale = displayLocale()
    val numbers = ui.numbers
    val timed = !ui.trip.untimed
    return remember(ui.stops, timed, numbers.miles, locale) {
        (ui.stops.onWay + ui.stops.off).mapIndexed { i, stop ->
            val mark = if (i < ui.stops.onWay.size) WayMark.PLACE else WayMark.OFF
            val hour = stop.atMs?.takeIf { timed }?.let { written(it, stop.offsetMin, "HHmm", locale) }
            WayRow(mark, stop.name, hour, stop.meters?.let { numbers.distance(it.toLong()) }, i + 1, stop)
        }
    }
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

/** The line of the way through a row, behind its mark: from its middle down at the start, to its middle at the end, and none off the way. [column] is that of the hours, before it. */
internal fun Modifier.wayLine(mark: WayMark?, column: Dp?, spine: Dp, color: Color): Modifier = drawBehind {
    if (mark == WayMark.OFF) return@drawBehind
    val before = if (column == null || column == 0.dp) 0.dp else column + WAY_GAP
    val x = (before + spine / 2).toPx()
    val top = if (mark == WayMark.START) size.height / 2 else 0f
    val bottom = if (mark == WayMark.END || mark == WayMark.NOW) size.height / 2 else size.height
    drawLine(color, Offset(x, top), Offset(x, bottom), LINE.toPx())
}

/** The room that a name needs beside the column of the hours, and about what the line, the pencil and the gaps take of it, at the usual size of letters. */
private const val MEASURED = 8
private val NAME_LEAST = 110.dp
private val BESIDE_NAME = 100.dp
private val HOURS_LEAST = 43.dp
private val LINE = 3.dp

/** Between the hours, the line and the names. */
internal val WAY_GAP = 8.dp
