package com.reau.app.ui

import android.content.Context
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.keepScreenOn
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.reau.app.R
import com.reau.app.bikes.BikeWatch
import com.reau.app.service.Projection
import com.reau.app.settings.PanelType
import com.reau.app.trips.AndroidTripPhone
import com.reau.app.trips.TripFacts
import com.reau.app.trips.TripParked
import com.reau.app.trips.TripWatch
import com.reau.app.trips.parkedOf
import com.reau.app.ui.components.GroupLabel
import com.reau.app.ui.season.rememberToday
import com.reau.app.util.MonotonicClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Over the shortcuts: the places marked ([tripPlacesShown]), where the bike was left, with the trips being recorded and its own switch on, while it is of any use ([TripParkedLook.shownFromMs]), and their name. */
@Composable
internal fun ShortcutsHead(state: MainUiState, extras: MainExtras, snackbar: SnackbarHostState, debugBuild: Boolean = com.reau.app.BuildConfig.DEBUG) {
    if (tripPlacesShown(debugBuild, state.projection, state.tripsOn)) TripPlacesCard(snackbar, state.useLocation)
    // Each motorcycle has its own place: another choice is another card, with nothing of the one before. With two or more it is the one in use, whatever the panel's mode waits for, and the card says which.
    val bikes by BikeWatch.shown.collectAsStateWithLifecycle()
    val moto = bikes?.takeIf { it.several }?.shown
    val pod = moto?.let { it.type == PanelType.POD } ?: PodLook.podSide(state.projection, state.podInUse)
    // The side of a card that still has an answer to give: it stays, as it is, also when it would go or the other panel's would come.
    var held by rememberSaveable { mutableStateOf<Boolean?>(null) }
    val side = held ?: pod
    // The card's answers are said also when it is gone with them.
    val says = rememberCoroutineScope()
    val name = moto?.let { bikeTitle(it) }
    val due = parkedDue(state.projection)
    if (state.parkedOn && (due || held != null)) {
        key(side, moto?.number) { TripHomeCard(state, extras, snackbar, side, says, name) { held = side.takeIf { _ -> it } } }
    }
    GroupLabel(null, stringResource(R.string.shortcuts_label))
}

/** Whether the card is due by now ([TripParkedLook.shownFromMs]); the screen is drawn again when its time comes. */
@Composable
private fun parkedDue(projection: Projection): Boolean {
    val from = TripParkedLook.shownFromMs(projection)
    val came by produceState<Long?>(null, from) {
        if (from != null) {
            delay((from - MonotonicClock.nowMs()).coerceAtLeast(0))
            value = from
        }
    }
    return from != null && (came == from || MonotonicClock.nowMs() >= from)
}

/**
 * The card "Onde estacionei" of the main screen. The point is read off the main thread. The GPS and the compass are on only while the card shows a point with the screen in front of the
 * rider, and with the dash and the Pod not connected; with the card not shown they are off with it. The card never asks Android for a permission by itself.
 */
@Composable
private fun TripHomeCard(
    state: MainUiState, extras: MainExtras, snackbar: SnackbarHostState, pod: Boolean, says: CoroutineScope, moto: String?, onHold: (Boolean) -> Unit,
) {
    val context = LocalContext.current
    val status by TripWatch.status.collectAsStateWithLifecycle()
    val store = remember { TripWatch.store(context) }
    val linked = TripFacts().with(state.projection).linked
    var asking by rememberSaveable { mutableStateOf(false) }
    // Also at the question: with the panel there the recorder writes without telling the screens.
    val which = Triple(pod, moto, status.changes)
    val read by produceState(if (linked) null else ParkedKept.shared.pointOf(which), status.changes, linked, asking) {
        value = withContext(Dispatchers.IO) { ParkedRead(store.parkedOf(pod).read()) }.also { if (!linked) ParkedKept.shared.keepPoint(which, it) }
    }
    val watched = !extras.screenCovered && !linked && state.useLocation && read?.point != null
    val watch = rememberParkedWatch(watched)
    LaunchedEffect(linked, state.useLocation) { if (linked || !state.useLocation) ParkedKept.shared.forget() }
    val update = rememberParkedUpdate(pod, state.useLocation, extras, snackbar, says)
    LaunchedEffect(update.owes) { onHold(update.owes) }
    // Of one point: another one starts anew.
    val nearness = remember(read?.point?.atMs) { ParkedNear() }
    val card = nearness.next { wasNear ->
        // With the phone's Location off nothing can come, and the screen says so above: nor does the reading kept from before stand for it.
        val sight = if (watched && !state.locationOff) ParkedSight(watch.fix, watch.nowMs, watch.says, wasNear, watch.seeking) else ParkedSight()
        TripParkedLook.card(read, update.looking, linked, status, sight)
    }
    val numbers = rememberTripNumbers(state.podDistanceUnit, pod)
    val today = rememberToday().toEpochDay()
    val maps = rememberTripMaps(snackbar)
    // The screen stays on for the wait, which is half a minute at most, so that the phone's own timeout does not end it.
    ParkedCardView(
        card, numbers, today, onUpdate = { asking = true }, onMap = { read?.point?.let(maps) }, heading = watch::heading,
        modifier = if (update.looking) Modifier.keepScreenOn() else Modifier, moto = moto,
    )
    if (asking) {
        ParkedAskDialog(card, numbers, today, onCancel = { asking = false }) {
            asking = false
            update.ask()
        }
    }
}

/** The GPS and the compass, on while [watched] and the screen is resumed. */
@Composable
private fun rememberParkedWatch(watched: Boolean): ParkedWatch {
    val context = LocalContext.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val watch = remember { ParkedWatch(TripParkedSense.phone(context) { view.display?.rotation ?: 0 }, ParkedKept.shared) }
    // Before the first drawing of each return, which is before the effect below starts it: else the card would blink, with no arrow, until the compass is heard.
    remember(watched) { watched.also { if (it) watch.recall() } }
    if (watched) {
        LifecycleResumeEffect(Unit) {
            watch.start()
            val clock = scope.launch {
                while (true) {
                    delay(PARKED_WATCH_MS)
                    watch.tick()
                }
            }
            onPauseOrDispose {
                clock.cancel()
                watch.stop()
            }
        }
    }
    return watch
}

/** The rider's tap on "update", once confirmed: [looking] while the place of now is being asked. */
private class ParkedUpdating(val looking: Boolean, val owes: Boolean, val ask: () -> Unit)

/** Keeps the place of now as where the bike is, and says in the [snackbar] how it went. The screen going away ends the wait with nothing written, which is said at the return. */
@Composable
private fun rememberParkedUpdate(pod: Boolean, useLocation: Boolean, extras: MainExtras, snackbar: SnackbarHostState, says: CoroutineScope): ParkedUpdating {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val wait = rememberSaveable(saver = ParkedWaitSaver) { ParkedWait() }
    val words = ParkedUpdate.entries.associateWith { stringResource(parkedSaid(it)) }
    fun say(how: ParkedUpdate) {
        says.launch { snackbar.showSnackbar(words.getValue(how)) }
    }
    if (wait.looking && !extras.screenCovered) {
        LifecycleResumeEffect(Unit) {
            val job = if (wait.writing) {
                null
            } else {
                scope.launch {
                    val how = wait.run({ TripParkedSense.freshFix(context) }) { fix ->
                        val atMs = System.currentTimeMillis()
                        TripWatch.change(context) { it.parkedOf(pod).keep(TripParked.of(fix, atMs, AndroidTripPhone.offsetOf(atMs), byHand = true)) }
                    }
                    say(how)
                }
            }
            onPauseOrDispose {
                if (wait.screenGone()) job?.cancel()
            }
        }
    }
    if (wait.interrupted && !extras.screenCovered) {
        LifecycleResumeEffect(Unit) {
            if (wait.take()) say(ParkedUpdate.STOPPED)
            onPauseOrDispose {}
        }
    }
    // Looking, or a wait ended by the screen going away that is still to be told.
    return ParkedUpdating(wait.looking, wait.looking || wait.interrupted) {
        val blocker = parkedBlockerNow(context, useLocation)
        if (blocker == null) wait.start() else say(blocker)
        if (blocker == ParkedUpdate.NO_PERMISSION) extras.onAskLocation()
    }
}

/** What keeps the phone's place from being asked now, if anything does. */
internal fun parkedBlockerNow(context: Context, useLocation: Boolean): ParkedUpdate? =
    parkedBlocker(useLocation, TripParkedSense.fine(context), TripParkedSense.locationOn(context))

private fun parkedSaid(how: ParkedUpdate): Int = when (how) {
    ParkedUpdate.SAVED -> R.string.parked_saved
    ParkedUpdate.NOT_USED -> R.string.parked_not_used
    ParkedUpdate.NO_PERMISSION -> R.string.parked_no_permission
    ParkedUpdate.LOCATION_OFF -> R.string.parked_location_off
    ParkedUpdate.NO_FIX -> R.string.parked_no_fix
    ParkedUpdate.NOT_SAVED -> R.string.parked_not_saved
    ParkedUpdate.STOPPED -> R.string.parked_stopped
}
