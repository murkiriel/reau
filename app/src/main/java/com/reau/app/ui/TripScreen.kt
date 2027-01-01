package com.reau.app.ui

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.reau.app.R
import com.reau.app.data.LogFiles
import com.reau.app.trips.TripEdit
import com.reau.app.trips.TripEditor
import com.reau.app.trips.TripEntry
import com.reau.app.trips.TripLog
import com.reau.app.trips.TripStatus
import com.reau.app.trips.TripStore
import com.reau.app.trips.TripSplits
import com.reau.app.trips.TripStop
import com.reau.app.trips.TripStops
import com.reau.app.trips.stopStep
import com.reau.app.trips.TripWatch
import com.reau.app.trips.changeBike
import com.reau.app.trips.TripsBeside
import com.reau.app.trips.joinMakesTrip
import com.reau.app.trips.splitMakesTrip
import com.reau.app.trips.marksOf
import com.reau.app.trips.tripStops
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * One trip, over the list it was opened from, and over it the part of the ride log that was tapped, or how it can go out ([TripShareScreen]). Its file is read off the main thread, and again only when its line in the list says something else: every ten
 * seconds for the one being recorded while the bike moves, never for the others. The log is read once each time the trip is opened, and again when it is over, or joined or separated; with [logShown] false, the public app's, it is not read at all. [trips] are all of them, the newest
 * first, [onOpen] opens another in its place.
 */
@Composable
internal fun TripScreen(
    trip: TripEntry, trips: List<TripEntry>, status: TripStatus, today: Long, numbers: TripNumbers, store: TripStore,
    onErase: () -> Unit, onShareLogs: () -> Unit, onOpen: (Long) -> Unit, onBack: () -> Unit, logShown: Boolean = com.reau.app.BuildConfig.DEBUG,
    placesShown: Boolean = com.reau.app.BuildConfig.DEBUG,
) {
    val context = LocalContext.current
    val current = trip.id == status.current
    val held = status.mayChange(trip.id)
    val viewer = rememberTripViewer(trip.id, store)
    // Each with the trip it is of: what was read for the one before is not shown as this one's.
    val pathRead by produceState<TripRead<TripPath?>?>(null, trip) {
        viewer.opened(withContext(Dispatchers.IO) { store.choices.solid })
        value = TripRead(trip.id, withContext(Dispatchers.IO) { TripPath.of(store.read(trip.id), guess = !trip.untimed) })
    }
    val logRead by produceState<TripRead<TripLog?>?>(null, trip.id, trip.endMs.takeIf { !current }) {
        value = TripRead(trip.id, tripLogIfShown(logShown && !trip.received) { TripWatch.logOf(context, trip) })
    }
    val partsRead by produceState<TripRead<List<TripEntry>>?>(null, trip) {
        value = TripRead(trip.id, withContext(Dispatchers.IO) { TripEditor(store, null).pieces(trip.id) })
    }
    val stops = rememberStops(trip, store, status.changes, pathRead.of(trip.id), placesShown)
    val path = pathRead.of(trip.id)
    val log = logRead.of(trip.id)
    val parts = partsRead.of(trip.id).orEmpty()
    val splitsRead by produceState<TripRead<TripSplits>?>(null, trip, parts) {
        fun offered(fromStart: Boolean) = store.splitMakesTrip(trip.id, parts, fromStart)
        value = TripRead(trip.id, withContext(Dispatchers.IO) { TripSplits(offered(true), offered(false)) })
    }
    val scroll = rememberScrollState()
    val player = rememberSaveable(trip.id, saver = TripPlayer.Saver) { TripPlayer() }
    val snackbar = remember { SnackbarHostState() }
    val way = rememberSaveable(trip.id, saver = TripWayState.Saver) { TripWayState() }
    val changer = TripChanger(context, rememberCoroutineScope(), snackbar)
    val unnamed = stringResource(R.string.trip_naming_failed)
    val edit = editor(changer, status.held, onOpen)
    // Two short trips are read to know whether they make one: off the screen's thread.
    val besideRead by produceState<TripRead<TripsBeside>?>(null, trip, trips, status.held) {
        value = TripRead(trip.id, withContext(Dispatchers.IO) { TripEditor.beside(trip, store.entries(), status.held, store::joinMakesTrip) })
    }
    val beside = besideRead.of(trip.id) ?: TripsBeside()
    var part by remember { mutableStateOf<LogFiles.Spot?>(null) }
    var sharing by rememberSaveable(trip.id) { mutableStateOf(false) }
    val spot = part
    if (spot != null) {
        LogViewerScreen(null, { part = null }, spot, onShareLogs)
    } else if (sharing && !held) {
        TripShareScreen(trip, numbers, store, viewer.view, shownSigns(log, logShown && !trip.received), placesShown) { sharing = false }
    } else {
        BackHandler(onBack = onBack)
        val onMoto = motoAsk(trip, held || current, status.changes, changer)
        TripPage(
            TripUi(trip, path, today, numbers, current, log, held, beside, parts, logShown && !trip.received,
                stops, splitsRead.of(trip.id) ?: TripSplits(first = false, last = false)),
            TripActions(
                onBack, onErase, onOpenLog = { part = it }, onNote = { note -> changer.change(unnamed) { it.notes.write(trip.id, note) } },
                onShare = { sharing = true }, onEdit = edit,
            ),
            scroll, player, snackbar, viewer, onMoto,
            onPlace = placer(changer, trip.id), way = way,
        )
    }
}

/**
 * The places of [trip], read anew at each change of the trips, off the screen's thread: each of up to 500 waypoints is looked for along the path. The places marked only where they are shown
 * ([placesShown]); the drawing has no numbers until they are found.
 */
@Composable
private fun rememberStops(trip: TripEntry, store: TripStore, changes: Int, path: TripPath?, placesShown: Boolean): TripStops {
    val read by produceState<TripRead<TripStops>?>(null, trip, path, changes) {
        val of = path ?: return@produceState
        value = TripRead(trip.id, withContext(Dispatchers.IO) {
            val marks = if (placesShown) store.marksOf(trip.id) else emptyList()
            tripStops(trip, of.points, marks, store.pins.of(trip.id)) { of.ride?.offsetAt?.invoke(it) }
        })
    }
    return read.of(trip.id) ?: TripStops()
}

/** Names a place of the trip [id], or takes it away, which can be undone from the snackbar. */
@Composable
private fun placer(changer: TripChanger, id: Long): (TripStop, String?) -> Unit {
    val failed = stringResource(R.string.trip_way_failed)
    val gone = stringResource(R.string.trip_way_deleted)
    val undo = stringResource(R.string.trip_places_undo)
    return { stop, name ->
        val asked = stopStep(id, stop, name)
        val back = asked.back
        if (back == null) changer.change(failed, step = asked.step) else changer.remove(failed, gone, undo, asked.step, back)
    }
}

/** "Mudar a moto deste trajeto", where it is offered. */
@Composable
private fun motoAsk(trip: TripEntry, held: Boolean, changes: Int, changer: TripChanger): (() -> Unit)? {
    val failed = stringResource(R.string.moto_loose_failed)
    return tripMotoAsk(trip, held, changes) { bike -> changer.change(failed) { it.changeBike(trip.id, bike) } }
}

/** What was read of the trip [id]. */
internal class TripRead<T>(val id: Long, val value: T)

/** What was read, when it was of the trip [id]; null when nothing was, or it was of another. */
internal fun <T> TripRead<T>?.of(id: Long): T? = this?.takeIf { it.id == id }?.value

/** How the path of the trip [id] is looked at; a choice made there is kept off the main thread, also when the page is left at once. */
@Composable
private fun rememberTripViewer(id: Long, store: TripStore): TripViewer {
    val scope = rememberCoroutineScope()
    val keep = { three: Boolean -> scope.launch(Dispatchers.IO + NonCancellable) { store.choices.solid = three }.let {} }
    return rememberSaveable(id, saver = TripViewer.saver(keep)) { TripViewer(keep = keep) }
}

/** Joins two trips or separates one; the one that has what was on the page stays open. */
@Composable
private fun editor(changer: TripChanger, held: Long?, onOpen: (Long) -> Unit): (TripEdit) -> Unit {
    val separated = stringResource(R.string.trip_split_done)
    val joined = stringResource(R.string.trip_join_done)
    val failed = stringResource(R.string.trip_out_failed)
    return { edit ->
        val step = { store: TripStore -> TripEditor(store, held).edit(edit) }
        when (edit) {
            is TripEdit.Separate -> changer.change(failed, separated, then = { onOpen(edit.stays) }, step)
            is TripEdit.Join -> changer.change(failed, joined, then = { onOpen(edit.first) }, step)
        }
    }
}

/** Does what the rider asked of the trips' files, and says in the [snackbar] how it went, with the words given: with none for one that went, nothing is said of it. */
private class TripChanger(private val context: Context, private val scope: CoroutineScope, private val snackbar: SnackbarHostState) {
    fun change(failed: String, done: String? = null, then: () -> Unit = {}, step: (TripStore) -> Boolean) {
        scope.launch {
            val went = TripWatch.change(context, step)
            if (went) then()
            (if (went) done else failed)?.let { snackbar.showSnackbar(it) }
        }
    }

    /** Takes something away with [step], which [back] undoes for a rider who asks in the snackbar. */
    fun remove(failed: String, done: String, undo: String, step: (TripStore) -> Boolean, back: (TripStore) -> Boolean) {
        scope.launch {
            if (!TripWatch.change(context, step)) {
                snackbar.showSnackbar(failed)
                return@launch
            }
            // What was said before goes at once: this answer is the one to be read.
            snackbar.currentSnackbarData?.dismiss()
            val answer = snackbar.showSnackbar(done, undo, duration = SnackbarDuration.Long)
            if (answer == SnackbarResult.ActionPerformed && !TripWatch.change(context, back)) snackbar.showSnackbar(failed)
        }
    }
}
