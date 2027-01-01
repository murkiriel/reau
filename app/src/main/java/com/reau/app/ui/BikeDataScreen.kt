@file:Suppress("MatchingDeclarationName")

package com.reau.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.reau.app.R
import com.reau.app.bikes.BikeShown
import com.reau.app.bikes.BikeWatch
import com.reau.app.bikes.BikesShown
import com.reau.app.bikes.PanelAnswer
import com.reau.app.bikes.PanelWait
import com.reau.app.bikes.panelAnswer
import com.reau.app.settings.PanelChoice
import com.reau.app.settings.REauSettings
import com.reau.app.trips.TripEntry
import com.reau.app.trips.TripWatch
import com.reau.app.trips.assign
import com.reau.app.trips.entriesByBike
import com.reau.app.trips.labelsOf
import com.reau.app.trips.relabel
import com.reau.app.ui.season.rememberToday
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What "Dados da moto" has of the motorcycles: which there are, the [note] under the card, and what its two buttons do. */
internal class BikeOnData(val bikes: BikesShown, val note: String?, val onRename: () -> Unit, val onChange: () -> Unit)

private enum class BikePage { DATA, LIST, LOOSE }

/**
 * "Dados da moto" with the motorcycles around it: [data] draws the page itself, and over it come "Minhas motos", "Trajetos sem moto" and the nickname's question. To choose a motorcycle changes what the whole app shows,
 * and the panel's mode too, now with the projection [stopped] or when it stops ([PanelWait]); the connection is never touched.
 */
@Composable
internal fun BikeDataScreen(
    settings: REauSettings, save: (REauSettings) -> Unit, stopped: Boolean, pod: Boolean, onShareLogs: () -> Unit, data: @Composable (BikeOnData?) -> Unit,
) {
    val context = LocalContext.current
    val status by TripWatch.status.collectAsStateWithLifecycle()
    val bikes = bikesNow(status.changes)
    val waiting by PanelWait.chosen.collectAsStateWithLifecycle()
    var page by rememberSaveable { mutableStateOf(BikePage.DATA) }
    var renaming by rememberSaveable { mutableStateOf<Int?>(null) }
    val store = remember { TripWatch.store(context) }
    val loose by produceState(emptyList<TripEntry>(), status.changes, bikes) { value = withContext(Dispatchers.IO) { store.entriesByBike().loose } }
    val inUse = PanelChoice.inUse(settings)
    fun choose(bike: BikeShown) {
        BikeWatch.choose(context, bike.number)
        val answer = panelAnswer(bike, inUse, stopped)
        PanelWait.chosen.value = bike.number.takeIf { answer == PanelAnswer.WAIT }
        if (answer == PanelAnswer.SWITCH) save(PanelChoice.withType(settings, bike.type))
        page = BikePage.DATA
    }
    val shown = bikes?.shown
    val note = when {
        shown == null -> null
        waiting == shown.number -> stringResource(R.string.moto_mode_later)
        shown.imported && shown.type != inUse -> stringResource(R.string.moto_view_only)
        else -> null
    }
    val all = bikes
    when {
        all == null || page == BikePage.DATA -> data(all?.shown?.let { bike -> BikeOnData(all, note, { renaming = bike.number }) { page = BikePage.LIST } })
        page == BikePage.LIST -> {
            BackHandler { page = BikePage.DATA }
            BikesPage(
                all, loose.size,
                BikesActions(
                    onBack = { page = BikePage.DATA }, onChoose = { number -> all.all.firstOrNull { it.number == number }?.let(::choose) },
                    onRename = { renaming = it.number }, onLoose = { page = BikePage.LOOSE },
                ),
            )
        }
        else -> LooseTrips(loose, all, settings, pod, onShareLogs) { page = BikePage.LIST }
    }
    all?.all?.firstOrNull { it.number == renaming }?.let { bike ->
        BikeRenameDialog(bike, onCancel = { renaming = null }) {
            renaming = null
            BikeWatch.rename(context, bike.number, it)
        }
    }
}

/** The motorcycles as they are now; [changes] of the trips have the book read again, since a copy brought back may have left ones that were not told of yet. */
@Composable
internal fun bikesNow(changes: Int): BikesShown? {
    val context = LocalContext.current
    val bikes by BikeWatch.shown.collectAsStateWithLifecycle()
    LaunchedEffect(changes) { BikeWatch.refresh(context) }
    return bikes
}

/** "Trajetos sem moto" with what it does to the files, and over it the trip that was tapped. */
@Composable
private fun LooseTrips(loose: List<TripEntry>, bikes: BikesShown, settings: REauSettings, pod: Boolean, onShareLogs: () -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    val status by TripWatch.status.collectAsStateWithLifecycle()
    val store = remember { TripWatch.store(context) }
    val today = rememberToday().toEpochDay()
    val numbers = rememberTripNumbers(settings.podDistanceUnit, pod)
    val snackbar = remember { SnackbarHostState() }
    var picked by rememberSaveable { mutableStateOf(emptyList<Long>()) }
    var open by rememberSaveable { mutableStateOf<Long?>(null) }
    var next by rememberSaveable { mutableStateOf<Long?>(null) }
    val undo = stringResource(R.string.trip_places_undo)
    val failed = stringResource(R.string.moto_loose_failed)
    val opened = shownAndKept(loose, open, next) {
        open = it
        next = null
    }
    if (opened != null) {
        TripScreen(
            opened, loose, status, today, numbers, store,
            onErase = { scope.launch { TripWatch.erase(context, opened.id) } }, onShareLogs, onOpen = { next = it },
            onBack = { open = null.also { next = null } },
        )
        return
    }
    BackHandler(onBack = onBack)
    // Only the ones that are still there.
    val chosen = picked.filterTo(HashSet()) { id -> loose.any { it.id == id } }
    BikesLoosePage(
        BikesLooseUi(loose, chosen, bikes.all, today, numbers),
        BikesLooseActions(
            onBack = onBack, onOpen = { open = it }, onPick = { picked = it.toList() },
            onAssign = { bike ->
                scope.launch {
                    val ids = chosen.toList()
                    var before = emptyMap<Long, com.reau.app.trips.TripLabel>()
                    val done = TripWatch.change(context) {
                        before = it.labelsOf(ids)
                        it.assign(ids, bike)
                    }
                    picked = emptyList()
                    val said = if (done) resources.getQuantityString(R.plurals.moto_loose_done, ids.size, ids.size) else failed
                    val answer = snackbar.showSnackbar(said, undo.takeIf { done }, duration = SnackbarDuration.Long)
                    if (answer == SnackbarResult.ActionPerformed && !TripWatch.change(context) { it.relabel(before) }) snackbar.showSnackbar(failed)
                }
            },
        ),
        snackbar,
    )
}

/** The mode of the panel that waited for the projection to stop is changed then ([PanelWait]); it is seen to from every screen. */
@Composable
internal fun BikePanelWaits(settings: REauSettings, stopped: Boolean, save: (REauSettings) -> Unit) {
    val bikes by BikeWatch.shown.collectAsStateWithLifecycle()
    val waiting by PanelWait.chosen.collectAsStateWithLifecycle()
    LaunchedEffect(stopped, waiting, bikes?.current) {
        val (over, type) = PanelWait.due(waiting, bikes, PanelChoice.inUse(settings), stopped)
        if (over) PanelWait.chosen.value = null
        if (type != null) save(PanelChoice.withType(settings, type))
    }
}
