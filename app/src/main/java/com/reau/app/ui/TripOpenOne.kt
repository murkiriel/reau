package com.reau.app.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.reau.app.R
import com.reau.app.trips.TripOffer
import com.reau.app.trips.TripPoint
import com.reau.app.trips.nearPins
import com.reau.app.ui.components.SettingsGroup
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** One trip of an opened file, as it would be: its name, when it was, its path with the replay and its numbers; of one with no times, no day, hour or speed. */
@Composable
internal fun TripOpenOne(offer: TripOffer, ui: TripOpenUi) {
    val trip = offer.entry
    val path by produceState<TripPath?>(null, offer) { value = withContext(Dispatchers.Default) { TripPath.of(offer.reading()) } }
    val hours = if (trip.untimed) {
        stringResource(R.string.trip_untimed)
    } else {
        "${tripHour(trip.id, trip.startOffsetMin)} – ${tripHour(trip.endMs, trip.endOffsetMin)}"
    }
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(
            trip.note.name.ifEmpty { stringResource(R.string.trip_open_no_name) }, Modifier.semantics { heading() }.testTag("trip_open_name"),
            style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            if (trip.untimed) hours else "${tripDate(trip.id, trip.startOffsetMin)} · $hours", Modifier.testTag("trip_open_when"),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        val waypoints = offer.pins.size
        if (waypoints > 0) {
            Text(
                pluralStringResource(R.plurals.trip_open_waypoints, waypoints, waypoints), Modifier.testTag("trip_open_waypoints"),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    path?.let { OpenedPath(offer, it, hours, ui.numbers) }
    TripKpis(openedFigures(offer, ui.numbers))
    if (trip.untimed) TripNotePanel(R.drawable.ic_kpi_stopwatch, R.string.trip_untimed_title, R.string.trip_untimed_text, "trip_untimed")
}

/** The six that a picture has by default, those there are of the trip; of one with no times, how far and how much climbed. */
internal fun openedFigures(offer: TripOffer, numbers: TripNumbers): List<TripFigure> {
    val shown = TripKpi.DEFAULT.map { it.tag }
    return tripFiguresOf(offer.entry, numbers).filter { it.tag in shown }
}

/** The drawing, flat or in three dimensions, and under it the replay. */
@Composable
private fun OpenedPath(offer: TripOffer, path: TripPath, hours: String, numbers: TripNumbers) {
    val shape = path.shape ?: return
    val ride = path.ride
    val player = remember(offer) { TripPlayer() }
    val viewer = remember(offer) { TripViewer() }
    ride?.let { TripPlaying(player, it.replay) }
    val distance = numbers.distance(offer.entry.totals.meters.toLong())
    val end = stringResource(R.string.trip_end)
    val said = "${stringResource(R.string.trip_drawing, distance, hours)}. ${stringResource(R.string.trip_start)}, $end"
    // As on the page of a trip: looked for off the screen's thread, and drawn once found.
    val near by produceState(emptyList<TripPoint>(), offer, path) { value = withContext(Dispatchers.IO) { nearPins(path.points, offer.pins) } }
    val beside = remember(near) { TripBeside(places = near) }
    val flags = remember(shape, beside) { beside.places.map(shape::placeOf) }
    SettingsGroup(null, null, listOf {
        val flat: @Composable () -> Unit = { TripDrawing(shape, true, said, numbers, HIGHEST, emptyList(), flags) { ride?.let { player.scene(it.replay) } } }
        if (ride == null) flat() else TripStage(ride, TripSketch(end, true, distance, hours, HIGHEST, beside), viewer, player, flat)
    })
    if (ride != null) SettingsGroup(null, null, listOf { TripPreviewBar(ride, numbers, player, timed = !offer.entry.untimed) })
}

private val HIGHEST = 320.dp
