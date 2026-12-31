package com.reau.app.ui

import android.os.SystemClock
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.reau.app.R
import com.reau.app.trips.AndroidTripPhone
import com.reau.app.trips.TripFacts
import com.reau.app.trips.TripFix
import com.reau.app.trips.TripParked
import com.reau.app.trips.TripWatch
import com.reau.app.ui.components.GroupLabel
import com.reau.app.ui.season.rememberToday
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** How often the GPS is read for the card, and how often the card looks at how old the last reading is. */
private const val WATCH_MS = 2_000L

/** Over the shortcuts: where the bike was left, with the trips being recorded, and their name. */
@Composable
internal fun ShortcutsHead(state: MainUiState, extras: MainExtras, snackbar: SnackbarHostState) {
    if (state.tripsOn == true) TripHomeCard(state, extras, snackbar)
    GroupLabel(null, stringResource(R.string.shortcuts_label))
}

/**
 * The card "Onde estacionei" of the main screen. The point is read off the main thread. The GPS and the compass are on only while the card shows a point with the screen in front of the rider, and with the dash and
 * the Pod not connected; the card never asks Android for a permission by itself.
 */
@Composable
private fun TripHomeCard(state: MainUiState, extras: MainExtras, snackbar: SnackbarHostState) {
    val context = LocalContext.current
    val status by TripWatch.status.collectAsStateWithLifecycle()
    val store = remember { TripWatch.store(context) }
    val linked = TripFacts().with(state.projection).linked
    var asking by rememberSaveable { mutableStateOf(false) }
    // Also at the question: with the panel there the recorder writes without telling the screens.
    val read by produceState<ParkedRead?>(null, status.changes, linked, asking) { value = withContext(Dispatchers.IO) { ParkedRead(store.parked.read()) } }
    val watched = !extras.screenCovered && !linked && state.useLocation && read?.point != null
    val sight = rememberParkedSight(watched)
    val update = rememberParkedUpdate(state.useLocation, extras, snackbar)
    val card = TripParkedLook.card(read, update.looking, linked, status, sight)
    val numbers = rememberTripNumbers(state.podDistanceUnit, PodLook.podSide(state.projection, state.podInUse))
    val today = rememberToday().toEpochDay()
    val maps = rememberTripMaps(snackbar)
    ParkedCardView(card, numbers, today, onUpdate = { asking = true }, onMap = { read?.point?.let(maps) })
    if (asking) {
        ParkedAskDialog(card, numbers, today, onCancel = { asking = false }) {
            asking = false
            update.ask()
        }
    }
}

/** The last reading and where the top of the screen points, while [watched] and the screen is resumed; with nothing of either otherwise. */
@Composable
private fun rememberParkedSight(watched: Boolean): ParkedSight {
    val context = LocalContext.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    var fix by remember { mutableStateOf<TripFix?>(null) }
    var declination by remember { mutableFloatStateOf(0f) }
    var magnetic by remember { mutableStateOf<Float?>(null) }
    var now by remember { mutableLongStateOf(0L) }
    if (watched) {
        LifecycleResumeEffect(Unit) {
            val gps = TripParkedSense.listen(context, WATCH_MS) {
                fix = it
                now = SystemClock.elapsedRealtime()
                declination = TripParkedSense.declination(it, System.currentTimeMillis())
            }
            // With no reading of the place there is no way to point at.
            val compass = gps?.let {
                TripParkedSense.compass(context, { view.display?.rotation ?: 0 }) { degrees -> magnetic = TripParkedLook.eased(magnetic, degrees) }
            }
            val clock = scope.launch {
                while (true) {
                    delay(WATCH_MS)
                    now = SystemClock.elapsedRealtime()
                }
            }
            onPauseOrDispose {
                clock.cancel()
                gps?.invoke()
                compass?.invoke()
                fix = null
                magnetic = null
            }
        }
    }
    return if (watched) ParkedSight(fix, magnetic?.let { TripParkedLook.turn(it + declination) }, now) else ParkedSight()
}

/** The rider's tap on "update", once confirmed: [looking] while the place of now is being asked. */
private class ParkedUpdating(val looking: Boolean, val ask: () -> Unit)

/** Keeps the place of now as where the bike is, and says in the [snackbar] how it went. Leaving the screen ends the wait, and nothing is written. */
@Composable
private fun rememberParkedUpdate(useLocation: Boolean, extras: MainExtras, snackbar: SnackbarHostState): ParkedUpdating {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var looking by remember { mutableStateOf(false) }
    val words = ParkedUpdate.entries.associateWith { stringResource(parkedSaid(it)) }
    fun say(how: ParkedUpdate) {
        scope.launch { snackbar.showSnackbar(words.getValue(how)) }
    }
    if (looking && !extras.screenCovered) {
        LifecycleResumeEffect(Unit) {
            val wait = scope.launch {
                val how = parkedUpdate({ TripParkedSense.freshFix(context) }) { fix ->
                    val atMs = System.currentTimeMillis()
                    TripWatch.change(context) { it.parked.keep(TripParked.of(fix, atMs, AndroidTripPhone.offsetOf(atMs), byHand = true)) }
                }
                say(how)
                looking = false
            }
            onPauseOrDispose {
                wait.cancel()
                looking = false
            }
        }
    }
    return ParkedUpdating(looking) {
        val blocker = parkedBlocker(useLocation, TripParkedSense.fine(context), TripParkedSense.locationOn(context))
        if (blocker == null) looking = true else say(blocker)
        if (blocker == ParkedUpdate.NO_PERMISSION) extras.onAskLocation()
    }
}

private fun parkedSaid(how: ParkedUpdate): Int = when (how) {
    ParkedUpdate.SAVED -> R.string.parked_saved
    ParkedUpdate.NOT_USED -> R.string.parked_not_used
    ParkedUpdate.NO_PERMISSION -> R.string.parked_no_permission
    ParkedUpdate.LOCATION_OFF -> R.string.parked_location_off
    ParkedUpdate.NO_FIX -> R.string.parked_no_fix
    ParkedUpdate.NOT_SAVED -> R.string.parked_not_saved
}
