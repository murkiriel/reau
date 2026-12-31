package com.reau.app.ui

import android.content.Context
import android.os.PowerManager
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
import com.reau.app.settings.PodDistanceUnit
import com.reau.app.dash.nav.NavUnits
import com.reau.app.service.ProjectionService
import com.reau.app.settings.REauSettings
import com.reau.app.trips.TripEntry
import com.reau.app.trips.TripFacts
import com.reau.app.trips.TripMoment
import com.reau.app.trips.TripParked
import com.reau.app.trips.TripPicked
import com.reau.app.trips.TripSpan
import com.reau.app.trips.TripWatch
import com.reau.app.trips.TripWish
import com.reau.app.ui.season.rememberToday
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The trips, on a screen of their own, from a shortcut of the main screen: the switch "Gravar os trajetos" with how the recording stands, the trips kept, day by day, and over them the one tapped ([TripScreen]) or
 * the way out of the ones on show ([TripShareScreen]).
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
    LaunchedEffect(focused, settings.tripHistory, settings.useLocation, status.moment == TripMoment.OFF) { if (settings.tripHistory) TripWatch.look(context) }
    val store = remember { TripWatch.store(context) }
    val kept by produceState<Pair<List<TripEntry>, Long>?>(null, status.changes) { value = withContext(Dispatchers.IO) { store.entries() to store.bytes() } }
    val projection by ProjectionService.projection.collectAsStateWithLifecycle()
    val withPanel = TripFacts().with(projection).linked
    val parked by produceState<TripParked?>(null, status.changes, withPanel) { value = withContext(Dispatchers.IO) { store.parked.read() } }
    val today = rememberToday().toEpochDay()
    val numbers = rememberTripNumbers(settings.podDistanceUnit, pod)
    var open by rememberSaveable { mutableStateOf<Long?>(null) }
    // The one that a separation made, which the list does not have yet.
    var next by rememberSaveable { mutableStateOf<Long?>(null) }
    var sharing by rememberSaveable { mutableStateOf(false) }
    var wish by rememberSaveable(stateSaver = Wishes) { mutableStateOf(TripWish()) }
    val weekStart = remember { TripLook.weekStart(NavUnits.phoneRegion(context)) }
    val picked = remember(kept, wish) { TripPicked.of(kept?.first.orEmpty(), wish, weekStart) }
    val list = rememberLazyListState()
    val snackbar = remember { SnackbarHostState() }
    val maps = rememberTripMaps(snackbar)
    val erase = eraser(snackbar)
    val copier = rememberTripsCopier(store, today, snackbar)
    // An erased trip is in the list no more, and its page goes with it.
    val opened = tripShown(kept?.first.orEmpty(), open, next)
    LaunchedEffect(opened?.id, next) {
        if (opened != null && opened.id == next) {
            open = next
            next = null
        }
    }
    val saver = remember(focused) { TripLook.saverStopsGps(saverMode(context)) }
    val ui = TripsUi(settings.tripHistory, status, kept?.first, kept?.second ?: 0, today, numbers, pod, saver, wish, picked, copier.busy)
        .copy(parked = TripParked.toShow(parked, settings.tripHistory, withPanel, kept?.first))
    if (opened != null) {
        TripScreen(
            opened, kept?.first.orEmpty(), status, today, numbers, store,
            onErase = { erase(opened.id) }, onShareLogs, onOpen = { next = it }, onBack = {
                open = null
                next = null
            },
        )
    } else if (sharing && ui.toShare.isNotEmpty()) {
        TripShareScreen(ui.toShare, numbers, store) { sharing = false }
    } else {
        TripsPage(
            ui,
            TripsActions(
                onSwitch = { save(settings.copy(tripHistory = it)) }, onAskPrecise = onAskPrecise, onUseLocation = { save(settings.copy(useLocation = true)) },
                kept = TripsKeptActions(
                    onOpen = { open = it }, onWish = { wish = it }, onShare = { sharing = true }, onEraseAll = { erase(null) },
                    onCopy = copier.onCopy, onBring = copier.onBring,
                ),
                onBack = onBack, onParked = maps,
            ),
            list, snackbar,
        )
    }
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
