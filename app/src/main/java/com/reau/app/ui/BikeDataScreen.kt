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
import com.reau.app.bikes.addBike
import com.reau.app.bikes.panelAnswer
import com.reau.app.bikes.stopAddingBike
import com.reau.app.settings.PanelChoice
import com.reau.app.settings.PanelType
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

/** What "Dados da moto" has of the motorcycles: which there are, the [note] under the card, and what its buttons do. With none on the card, since the panel in use has none yet, [onChange] is still the way to them. */
internal class BikeOnData(
    val bikes: BikesShown, val note: String?, val onRename: () -> Unit, val onChange: () -> Unit, val add: BikeAdd? = null,
    /** The list has something for one motorcycle alone, the first of the other panel ([BikeConnect]): the card leads to it. */
    val toList: Boolean = false,
)

private enum class BikePage { DATA, LIST, LOOSE }

/**
 * "Dados da moto" with the motorcycles around it: [data] draws the page itself, and over it come "Minhas motos", "Trajetos sem moto" and the nickname's question. To choose a motorcycle changes what the whole app shows,
 * and always the panel's mode too, so that the card is never of one panel and the settings of the other: now with the projection [stopped] or when it stops ([PanelWait]); the connection is never touched from here. In a debug build it follows the choice by itself, and another
 * motorcycle can be added ([BikeAdd]): while one is, this page is the one of its steps ([BikeAddRoute]). In a release, the first one of the other panel is connected from the list ([BikeConnect]). With [leaveList] the page opens on "Minhas motos", and back from it leaves by that.
 */
@Composable
internal fun BikeDataScreen(
    settings: REauSettings, save: (REauSettings) -> Unit, stopped: Boolean, pod: Boolean, onShareLogs: () -> Unit, leaveList: (() -> Unit)? = null,
    host: BikeAddHost, data: @Composable (BikeOnData?) -> Unit,
) {
    val context = LocalContext.current
    val status by TripWatch.status.collectAsStateWithLifecycle()
    val bikes = bikesNow(status.changes)
    val waiting by PanelWait.chosen.collectAsStateWithLifecycle()
    var page by rememberSaveable { mutableStateOf(if (leaveList == null) BikePage.DATA else BikePage.LIST) }
    // Once something was chosen on the list, back from it is back to this page, as always.
    var direct by rememberSaveable { mutableStateOf(leaveList != null) }
    fun toData() {
        page = BikePage.DATA
        direct = false
    }
    var renaming by rememberSaveable { mutableStateOf<Int?>(null) }
    val store = remember { TripWatch.store(context) }
    val loose by produceState<List<TripEntry>?>(null, status.changes, bikes) { value = withContext(Dispatchers.IO) { store.entriesByBike().loose } }
    val inUse = PanelChoice.inUse(settings)
    fun choose(bike: BikeShown) {
        val answer = panelAnswer(bike, inUse, stopped)
        BikeWatch.choose(context, bike.number, bike.type.takeIf { answer == PanelAnswer.WAIT })
        if (answer == PanelAnswer.SWITCH) save(PanelChoice.withType(settings, bike.type))
        toData()
    }
    fun addOne(type: PanelType) {
        addBike(context, type)
        if (type != inUse) save(PanelChoice.withType(settings, type))
        toData()
    }
    val shown = bikes?.shown
    // To give up is to choose the one there was, with the mode of its panel.
    val stop: () -> Unit = { bikes?.all?.firstOrNull { it.number == bikes.before }?.let(::choose) ?: stopAddingBike(context) }
    val add = bikeAdd(bikes, stopped, ::addOne)
    val note = bikeNote(bikes, waiting)
    val connect = bikeConnect(bikes, stopped) {
        choosePanel(context, settings, it, save)
        toData()
    }
    val all = bikes
    when {
        all?.adding != null -> BikeAddRoute(all, host, stop, ::toData)
        all == null || all.all.isEmpty() || page == BikePage.DATA -> data(
            all?.takeIf { it.all.isNotEmpty() }?.let { BikeOnData(it, note, { renaming = shown?.number }, { page = BikePage.LIST }, add, connect != null) },
        )
        page == BikePage.LIST -> {
            val back = leaveList.takeIf { direct } ?: ::toData
            BackHandler(onBack = back)
            BikesPage(
                all, loose?.size ?: 0,
                BikesActions(
                    onBack = back, onChoose = { number -> all.all.firstOrNull { it.number == number }?.let(::choose) },
                    onRename = { renaming = it.number }, onLoose = { page = BikePage.LOOSE }, add = add, connect = connect,
                ),
            )
        }
        else -> LooseTrips(loose, all, settings, pod, onShareLogs) { page = BikePage.LIST }
    }
    BikeDialogs(all?.all?.firstOrNull { it.number == renaming }, stopped) { renaming = null }
    BikeAddOver(all)
}

/** The line under the card: what is open or waits ([waiting]: the motorcycle whose panel's mode does), or which motorcycle the connection goes to when it is not this one; null with nothing to say. */
@Composable
private fun bikeNote(bikes: BikesShown?, waiting: Int?): String? {
    val shown = bikes?.shown
    val paired = stillPaired(bikes)?.let { bikeTitle(it) }
    return when {
        bikes == null -> null
        shown == null -> null
        waiting == shown.number || bikes.pending -> stringResource(R.string.moto_mode_later)
        paired != null && bikes.linked -> stringResource(if (shown.here) R.string.moto_connects_other else R.string.moto_pair_again, paired)
        paired != null -> stringResource(R.string.moto_still_paired, paired)
        else -> null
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
private fun LooseTrips(loose: List<TripEntry>?, bikes: BikesShown, settings: REauSettings, pod: Boolean, onShareLogs: () -> Unit, onBack: () -> Unit) {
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
    val opened = shownAndKept(loose.orEmpty(), open, next) {
        open = it
        next = null
    }
    if (opened != null) {
        TripScreen(
            opened, loose.orEmpty(), status, today, numbers, store,
            onErase = { scope.launch { TripWatch.erase(context, opened.id) } }, onShareLogs, onOpen = { next = it },
            onBack = { open = null.also { next = null } },
        )
        return
    }
    BackHandler(onBack = onBack)
    // Only the ones that are still there.
    val there = remember(loose) { loose.orEmpty().mapTo(HashSet()) { it.id } }
    val chosen = remember(picked, there) { picked.filterTo(HashSet()) { it in there } }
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

/** The mode of the panel that waited for the projection to stop was changed ([PanelWait]): the settings that a screen holds are read again, also when it comes back to the front. */
@Composable
internal fun BikePanelWaits(reload: () -> Unit) {
    val applied by PanelWait.applied.collectAsStateWithLifecycle()
    LaunchedEffect(applied) { if (applied > 0) reload() }
}
