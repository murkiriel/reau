package com.reau.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.reau.app.R
import com.reau.app.trips.TripDay
import com.reau.app.trips.TripDays
import com.reau.app.trips.TripEntry
import com.reau.app.trips.TripParked
import com.reau.app.trips.TripPicked
import com.reau.app.trips.TripStatus
import com.reau.app.trips.TripWish
import com.reau.app.ui.components.ActionsRow
import com.reau.app.ui.components.BesideOrBelow
import com.reau.app.ui.components.BesideOrBelowRule
import com.reau.app.ui.components.ButtonRow
import com.reau.app.ui.components.Info
import com.reau.app.ui.components.NavRow
import com.reau.app.ui.components.REauTopBar
import com.reau.app.ui.components.RowAction
import com.reau.app.ui.components.SettingsGroup
import com.reau.app.ui.components.StatusKind
import com.reau.app.ui.components.SwitchRow
import com.reau.app.ui.components.textColor
import com.reau.app.ui.theme.REauMono
import java.time.DayOfWeek

/** What the page of the trips shows. [trips] is null until the folder has been read; [today] is the day of [TripDay.epochDay]. */
internal data class TripsUi(
    val on: Boolean,
    val status: TripStatus,
    val trips: List<TripEntry>?,
    val bytes: Long,
    val today: Long,
    val numbers: TripNumbers,
    val pod: Boolean = false,
    /** The battery saver is on, and this Android stops the GPS with the screen off. */
    val saverStopsGps: Boolean = false,
    /** What the rider wants to see of the trips, and the ones that are so. */
    val wish: TripWish = TripWish(),
    val picked: TripPicked = TripPicked.of(trips.orEmpty(), wish, DayOfWeek.MONDAY),
    /** A copy of them all is being made or read ([TripsCopier]). */
    val copying: Boolean = false,
    /** Where the last trip ended; null when there is none to offer. */
    val parked: TripParked? = null,
) {
    /** The trips on show that can go out of REau: not one that is not over yet, nor one that cannot be read. */
    val toShare: List<TripEntry> get() = picked.trips.filter { it.readable && !status.mayChange(it.id) }
}

/** What a tap on the page asks for. */
internal class TripsActions(
    val onSwitch: (Boolean) -> Unit = {},
    val onAskPrecise: () -> Unit = {},
    val onUseLocation: () -> Unit = {},
    val kept: TripsKeptActions = TripsKeptActions(),
    val onBack: () -> Unit = {},
    /** The place where the last trip ended is to be shown on a map. */
    val onParked: (TripParked) -> Unit = {},
)

/** The same for the trips that are there. */
internal class TripsKeptActions(
    /** The trip with this [TripEntry.id] was tapped. */
    val onOpen: (Long) -> Unit = {},
    val onWish: (TripWish) -> Unit = {},
    /** The ones on show go out ([TripsUi.toShare]). */
    val onShare: () -> Unit = {},
    /** Every trip goes; the page has asked already. */
    val onEraseAll: () -> Unit = {},
    /** All of them go in a file for the rider to keep; the page has said what is in it. */
    val onCopy: () -> Unit = {},
    /** The ones of such a file come back, also with none here. */
    val onBring: () -> Unit = {},
)

/** The page itself, drawn from [ui] alone. Where the [list] stands and what the [snackbar] says are kept by who opens a trip over it. */
@Composable
internal fun TripsPage(
    ui: TripsUi, actions: TripsActions, list: LazyListState = rememberLazyListState(), snackbar: SnackbarHostState = remember { SnackbarHostState() },
) {
    AppTheme {
        Column(Modifier.fillMaxSize()) {
            REauTopBar(stringResource(R.string.trips_title), actions.onBack, titleTag = "trips_title")
            Box(Modifier.fillMaxWidth().weight(1f)) {
                TripsList(ui, actions, list)
                TripSnackbar(snackbar)
            }
        }
    }
}

/** Where a page of the trips says, for a moment, how something went. */
@Composable
internal fun BoxScope.TripSnackbar(state: SnackbarHostState) {
    SnackbarHost(state, Modifier.align(Alignment.BottomCenter).navigationBarsPadding()) {
        Snackbar(it, Modifier.testTag("snackbar"), shape = MaterialTheme.shapes.small)
    }
}

@Composable
private fun TripsList(ui: TripsUi, actions: TripsActions, state: LazyListState) {
    val days = remember(ui.picked) { TripDays.of(ui.picked.trips) }
    LazyColumn(
        Modifier.fillMaxSize().navigationBarsPadding().testTag("trips_list"), state,
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        item("switch") { RecordingGroup(ui, actions) }
        if (ui.trips == null) return@LazyColumn
        ui.parked?.let { item("parked") { TripParkedRow(it, ui.today, actions.onParked) } }
        if (ui.trips.isEmpty()) {
            item("none") { NoTrips(ui.on) }
            item("copy") { SettingsGroup(null, null, listOf({ TripsCopyRow(ui, actions.kept) })) }
        } else {
            item("summary") { TripsSummary(ui, actions.kept) }
        }
        items(days, key = { it.epochDay }) { DayGroup(it, ui, actions.kept.onOpen) }
    }
}

/** The switch, how the recording stands and, when something is in the way, what to do about it. */
@Composable
private fun RecordingGroup(ui: TripsUi, actions: TripsActions) {
    val title = stringResource(R.string.trips_switch)
    val keptOnly = !ui.on && !ui.trips.isNullOrEmpty()
    SettingsGroup(null, null, buildList<@Composable () -> Unit> {
        add {
            SwitchRow(
                title, ui.on, actions.onSwitch, "trip_history", now = true, info = Info(title, stringResource(R.string.trips_switch_info)),
                sub = stringResource(if (keptOnly) R.string.trips_switch_sub_off else R.string.trips_switch_sub),
            )
        }
        if (ui.on) add { StateRow(ui, actions) }
        if (ui.on && ui.saverStopsGps) add { SaverRow() }
    })
}

@Composable
private fun StateRow(ui: TripsUi, actions: TripsActions) {
    val title = stringResource(R.string.weather_state_title)
    val said = stringResource(TripLook.state(ui.status, ui.pod))
    val button = when (TripLook.way(ui.status)) {
        TripLook.Way.ASK_PRECISE -> RowAction(stringResource(R.string.trips_ask_precise), "trips_ask_precise", onClick = actions.onAskPrecise)
        TripLook.Way.USE_LOCATION -> RowAction(stringResource(R.string.trips_use_location), "trips_use_location", onClick = actions.onUseLocation)
        null -> return ButtonRow(title, said, "trips_state", null)
    }
    ActionsRow(title, listOf(button), sub = said, tag = "trips_state")
}

@Composable
private fun SaverRow() {
    Text(
        stringResource(R.string.trips_saver), style = MaterialTheme.typography.bodySmall, color = StatusKind.CONNECTING.textColor(),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp).testTag("trips_saver"),
    )
}

@Composable
private fun NoTrips(on: Boolean) {
    Column(Modifier.fillMaxWidth().padding(24.dp).testTag("trips_none"), Arrangement.spacedBy(6.dp), Alignment.CenterHorizontally) {
        Text(
            stringResource(R.string.trips_none), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
        )
        Text(
            stringResource(if (on) R.string.trips_none_on else R.string.trips_none_off), style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
        )
    }
}

/** The trips of one day, under its name and the distance of them all. */
@Composable
private fun DayGroup(day: TripDay, ui: TripsUi, onOpen: (Long) -> Unit) {
    val ink = MaterialTheme.colorScheme.onSurfaceVariant
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        BesideOrBelow(
            BesideOrBelowRule.Split.END_NATURAL, 8.dp,
            Modifier.fillMaxWidth().padding(horizontal = 4.dp).semantics(mergeDescendants = true) { heading() }.testTag("trips_day"), stackGap = 2.dp,
            start = { Text(tripDay(day.epochDay, ui.today).uppercase(), style = MaterialTheme.typography.labelMedium, color = ink) },
            end = { Text(ui.numbers.distance(TripDays.sumOf(day.trips).meters), style = REauMono, color = ink) },
        )
        SettingsGroup(null, null, day.trips.map { trip -> { TripRow(trip, ui) { onOpen(trip.id) } } })
    }
}

@Composable
private fun TripRow(trip: TripEntry, ui: TripsUi, onOpen: () -> Unit) {
    val totals = trip.totals
    val name = trip.note.name
    val hours = tripHours(trip, current = trip.id == ui.status.current)
    val lengths = "${ui.numbers.distance(totals.meters.toLong())} · ${tripTime(totals.totalMs.toLong())}"
    val said = if (trip.readable) lengths else stringResource(R.string.trip_newer)
    if (name.isEmpty()) NavRow(hours, onOpen, "trip", sub = said) else NavRow(name, onOpen, "trip", sub = "$hours · $said")
}
