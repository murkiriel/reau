package com.reau.app.ui

import android.content.Context
import android.os.PowerManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.reau.app.dash.DashReadings
import com.reau.app.dash.nav.NavUnits
import com.reau.app.settings.REauSettings
import com.reau.app.trips.TripEntry
import com.reau.app.trips.TripMoment
import com.reau.app.trips.TripWatch
import com.reau.app.ui.season.rememberToday
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The trips, on a screen of their own, from a shortcut of the main screen: the switch "Gravar os trajetos" with how the recording stands, and the trips kept, day by day. It says what is in the way of the
 * recording and offers what REau can do about it; nowhere else does REau speak of it. [onAskPrecise] asks Android for the precise location. In a release nothing leads here ([TripLook.switch]).
 */
@Composable
internal fun TripsScreen(settings: REauSettings, save: (REauSettings) -> Unit, pod: Boolean, onAskPrecise: () -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    val status by TripWatch.status.collectAsStateWithLifecycle()
    // The permission, the phone's Location and its room change outside: they are looked at again whenever this window has the focus back, at each change made here and at Desligar.
    val focused = LocalWindowInfo.current.isWindowFocused
    LaunchedEffect(focused, settings.tripHistory, settings.useLocation, status.moment == TripMoment.OFF) { if (settings.tripHistory) TripWatch.look(context) }
    val store = remember { TripWatch.store(context) }
    val kept by produceState<Pair<List<TripEntry>, Long>?>(null, status.changes) { value = withContext(Dispatchers.IO) { store.entries() to store.bytes() } }
    TripsPage(
        TripsUi(
            settings.tripHistory, status, kept?.first, kept?.second ?: 0, rememberToday().toEpochDay(), rememberTripNumbers(settings, pod), pod,
            saverStopsGps = remember(focused) { TripLook.saverStopsGps(saverMode(context)) },
        ),
        TripsActions(
            onSwitch = { save(settings.copy(tripHistory = it)) }, onAskPrecise = onAskPrecise,
            onUseLocation = { save(settings.copy(useLocation = true)) }, onBack = onBack,
        ),
    )
}

private fun saverMode(context: Context): Int = context.getSystemService(PowerManager::class.java)?.locationPowerSaveMode ?: PowerManager.LOCATION_MODE_NO_CHANGE

/** The units of the panel in use: the ones the dash says, or the ones chosen for the Pod; else those of the phone's region. */
@Composable
internal fun rememberTripNumbers(settings: REauSettings, pod: Boolean): TripNumbers {
    val context = LocalContext.current
    val dash by DashReadings.settings.collectAsStateWithLifecycle()
    val locale = displayLocale()
    return remember(settings.podDistanceUnit, pod, dash.distance, locale) {
        val region = NavUnits.phoneRegion(context)
        TripNumbers(if (pod) NavUnits.podImperial(settings.podDistanceUnit, region) else NavUnits.imperial(dash.distance, region), locale)
    }
}
