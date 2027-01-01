package com.reau.app.ui

import android.content.Context
import android.os.PowerManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.reau.app.R
import com.reau.app.dash.DashReadings
import com.reau.app.settings.PanelType
import com.reau.app.settings.PodDistanceUnit
import com.reau.app.dash.nav.NavUnits
import com.reau.app.settings.REauSettings
import com.reau.app.trips.TripEntry
import com.reau.app.trips.TripMoment
import com.reau.app.trips.TripPicked
import com.reau.app.trips.TripSpan
import com.reau.app.trips.TripStore
import com.reau.app.trips.TripWatch
import com.reau.app.trips.anyParked
import com.reau.app.trips.TripWish
import com.reau.app.trips.TripsOfBike
import com.reau.app.trips.entriesByBike
import com.reau.app.ui.season.rememberToday
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The trips, on a screen of their own, from a shortcut of the main screen: the switch "Gravar os trajetos" with how the recording stands, the trips kept, day by day, and over them the one tapped ([TripScreen]) or
 * the page of the copy of them all ([TripsCopyPage]).
 * It says what is in the way of the recording and offers what REau can do about it; nowhere else does REau speak of it. [onAskPrecise] asks Android for the precise location, and [onShareLogs] shares the ride log
 * as the settings do.
 */
@Composable
internal fun TripsScreen(
    settings: REauSettings, save: (REauSettings) -> Unit, pod: Boolean, onAskPrecise: () -> Unit, onShareLogs: () -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val status by TripWatch.status.collectAsStateWithLifecycle()
    // The permission, the phone's Location and its room change outside: they are looked at again whenever this window has the focus back, at each change made here and at Desligar.
    val focused = LocalWindowInfo.current.isWindowFocused
    LaunchedEffect(focused, settings.recordsTrips, settings.useLocation, status.moment == TripMoment.OFF) { if (settings.recordsTrips) TripWatch.look(context) }
    val store = remember { TripWatch.store(context) }
    // The list, the totals, the periods, the search and what is shared are of the motorcycle in use alone; the copy and what the files take are of all.
    val bikes = bikesNow(status.changes)
    val read by produceState<Pair<TripsOfBike, Long>?>(null, status.changes, bikes?.trips) {
        value = withContext(Dispatchers.IO) { store.entriesByBike() to store.bytes() }
    }
    val kept = read?.let { it.first.mine to it.second }
    val moto = bikes?.shownTrips
    val today = rememberToday().toEpochDay()
    val numbers = rememberTripNumbers(settings.podDistanceUnit, pod)
    var open by rememberSaveable { mutableStateOf<Long?>(null) }
    var copying by rememberSaveable { mutableStateOf(false) }
    var next by rememberSaveable { mutableStateOf<Long?>(null) }
    var wish by rememberSaveable(stateSaver = Wishes) { mutableStateOf(TripWish()) }
    val weekStart = remember { TripLook.weekStart(NavUnits.phoneRegion(context)) }
    val picked = remember(kept, wish) { TripPicked.of(kept?.first.orEmpty(), wish, weekStart) }
    val pickFile = rememberGpxPicker()
    val list = rememberLazyListState()
    val snackbar = remember { SnackbarHostState() }
    val erase = eraser(snackbar)
    val ofMoto = copyMoto(moto, read?.first, store, status.changes)
    val toShare = remember(kept, status) { tripsToShare(kept?.first.orEmpty(), status) }
    val copier = rememberTripsCopier(store, today, toShare, numbers.nearby[HIDING - 1].first, snackbar)
    val opened = shownAndKept(kept?.first.orEmpty(), open, next) {
        open = it
        next = null
    }
    val saver = saverStops(context, focused)
    val ui = TripsUi(settings.recordsTrips, status, kept?.first, today, numbers, pod, saver, wish, picked, ofMoto?.name, read?.first?.loose?.size ?: 0)
    if (opened != null) {
        TripScreen(
            opened, kept?.first.orEmpty(), status, today, numbers, store,
            onErase = { erase(opened.id) }, onShareLogs, onOpen = { next = it }, onBack = { open = null.also { next = null } },
        )
    } else if (copying) {
        BackHandler { copying = false }
        CopyPage(
            TripsCopyUi(
                kept?.first.orEmpty(), toShare.size, anyPlaceKept(store, status.changes), numbers.nearby[HIDING - 1].second,
                roomSaid(read?.let { it.first.every to it.second }, numbers::size), copier.work?.let { TripsBusy(it, copier.done) }, ofMoto,
            ),
            copier, onEraseAll = { erase(null) }, snackbar, onBack = { copying = false })
    } else {
        TripsPage(
            if (kept?.first?.isEmpty() == true) ui.copy(restoring = copier.restoring) else ui,
            TripsActions(
                // A turn of the switch is an answer to the notice of the trips too.
                onSwitch = { save(settings.copy(tripHistory = it, tripHistoryAnswered = true)) }, onAskPrecise = onAskPrecise,
                onUseLocation = { save(settings.copy(useLocation = true)) },
                kept = TripsKeptActions(onOpen = { open = it }, onWish = { wish = it }, onOpenFile = pickFile),
                onBack = onBack, onCopyPage = { copying = true },
            ),
            list, snackbar,
        )
    }
}

/** The trip whose page is up ([tripShown]): an erased one is in the list no more, and its page goes with it. [next] is the one that a separation made, which the list may not have yet: once it has it, it is the one that stays open ([onCame]). */
@Composable
internal fun shownAndKept(trips: List<TripEntry>, open: Long?, next: Long?, onCame: (Long) -> Unit): TripEntry? {
    val opened = tripShown(trips, open, next)
    LaunchedEffect(opened?.id, next) {
        if (opened != null && opened.id == next) onCame(opened.id)
    }
    return opened
}

/**
 * The trip whose page is on show among [trips]: the one that is [next], or until the list has it the one that is [open], so that the page stays, with what it says; none when none is open.
 */
internal fun tripShown(trips: List<TripEntry>, open: Long?, next: Long?): TripEntry? =
    open?.let { id -> trips.find { it.id == next } ?: trips.find { it.id == id } }

/** What the rider was looking for is still there when Android gives the page back. */
private val Wishes = listSaver<TripWish, Any?>(save = { listOf(it.span.name, it.day, it.words) }) { (span, day, words) ->
    TripWish(TripSpan.valueOf(span as String), day as Long?, words as String)
}

/** Erases a trip, or all of them (null), and says in the [snackbar] of the list that they are gone, or that they are not. */
@Composable
private fun eraser(snackbar: SnackbarHostState): (Long?) -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val one = stringResource(R.string.trip_erased)
    val all = stringResource(R.string.trips_erased)
    val oneLeft = stringResource(R.string.trip_erase_failed)
    val someLeft = stringResource(R.string.trips_erase_failed)
    return { id ->
        scope.launch {
            val gone = TripWatch.erase(context, id)
            snackbar.showSnackbar(if (id == null) if (gone) all else someLeft else if (gone) one else oneLeft)
        }
    }
}

/** With no trips left the place where the bike was left may still be there, and goes only with an erasing of them all, or of the motorcycle's. */
@Composable
private fun anyPlaceKept(store: TripStore, changes: Int): Boolean {
    val kept by produceState(false, changes) { value = withContext(Dispatchers.IO) { store.anyParked() } }
    return kept
}

/** Whether the battery saver stops the GPS, looked at again when the window is back. */
@Composable
private fun saverStops(context: Context, focused: Boolean): Boolean = remember(focused) { TripLook.saverStopsGps(saverMode(context)) }

private fun saverMode(context: Context): Int = context.getSystemService(PowerManager::class.java)?.locationPowerSaveMode ?: PowerManager.LOCATION_MODE_NO_CHANGE

/** The units of the panel in use: the ones the dash says, or the ones chosen for the Pod; else those of the phone's region. */
@Composable
internal fun rememberTripNumbers(podUnit: PodDistanceUnit, pod: Boolean): TripNumbers {
    val context = LocalContext.current
    val dash by DashReadings.settings.collectAsStateWithLifecycle()
    val locale = displayLocale()
    return remember(podUnit, pod, dash.distance, locale) {
        val region = NavUnits.phoneRegion(context)
        TripNumbers(if (pod) NavUnits.podImperial(podUnit, region) else NavUnits.imperial(dash.distance, region), locale)
    }
}

/** The second of the distances that there are to hide at each end of what is shared: 500 m, or 0.3 mi. */
private const val HIDING = 2
