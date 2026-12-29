package com.reau.app.ui

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.SnackbarHostState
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
import com.reau.app.trips.TripWatch
import com.reau.app.trips.chooseHome
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * One trip, over the list it was opened from, and over it the part of the ride log that was tapped, or how it can go out ([TripShareScreen]). Its file is read off the main thread, and again only when its line in the list says something else: every ten
 * seconds for the one being recorded while the bike moves, never for the others. The log is read once each time the trip is opened, and again when it is over, or cut or joined. [trips] are all of them, the newest
 * first, [onOpen] opens another in its place.
 */
@Composable
internal fun TripScreen(
    trip: TripEntry, trips: List<TripEntry>, status: TripStatus, today: Long, numbers: TripNumbers, store: TripStore,
    onErase: () -> Unit, onShareLogs: () -> Unit, onOpen: (Long) -> Unit, onBack: () -> Unit,
) {
    val context = LocalContext.current
    val current = trip.id == status.current
    val held = status.mayChange(trip.id)
    val viewer = rememberTripViewer(trip.id, store)
    val path by produceState<TripPath?>(null, trip) {
        viewer.opened(withContext(Dispatchers.IO) { store.choices.solid })
        value = withContext(Dispatchers.IO) { TripPath.of(store.read(trip.id)) }
    }
    val log by produceState<TripLog?>(null, trip.id, trip.endMs.takeIf { !current }) { value = TripWatch.logOf(context, trip) }
    val scroll = rememberScrollState()
    val player = rememberSaveable(trip.id, saver = TripPlayer.Saver) { TripPlayer() }
    val snackbar = remember { SnackbarHostState() }
    val changer = TripChanger(context, rememberCoroutineScope(), snackbar)
    val unnamed = stringResource(R.string.trip_naming_failed)
    val edit = editor(changer, status.held, onOpen)
    val beside = remember(trip, trips, status.held) { TripEditor.beside(trip, trips, status.held) }
    val onHome by produceState(false, trip.id, status.changes) { value = withContext(Dispatchers.IO) { store.choices.home == trip.id } }
    var part by remember { mutableStateOf<LogFiles.Spot?>(null) }
    var sharing by rememberSaveable(trip.id) { mutableStateOf(false) }
    val spot = part
    if (spot != null) {
        LogViewerScreen(null, { part = null }, spot, onShareLogs)
    } else if (sharing && !held) {
        TripShareScreen(listOf(trip), numbers, store, viewer.view) { sharing = false }
    } else {
        BackHandler(onBack = onBack)
        TripPage(
            TripUi(trip, path, today, numbers, current, log, held, beside, onHome),
            TripActions(
                onBack, onErase, onOpenLog = { part = it }, onNote = { note -> changer.change(unnamed) { it.notes.write(trip.id, note) } },
                onShare = { sharing = true }, onEdit = edit,
            ),
            scroll, player, snackbar, viewer,
            TripHomeActions(
                onChoose = { on -> changer.change(unnamed) { if (on) it.chooseHome(trip.id) else it.choices.drop(trip.id).let { true } } },
                onNamed = { note -> changer.change(unnamed) { it.notes.write(trip.id, note) && (note.name.isEmpty() || it.chooseHome(trip.id)) } },
            ),
        )
    }
}

/** How the path of the trip [id] is looked at; a choice made there is kept off the main thread, also when the page is left at once. */
@Composable
private fun rememberTripViewer(id: Long, store: TripStore): TripViewer {
    val scope = rememberCoroutineScope()
    val keep = { three: Boolean -> scope.launch(Dispatchers.IO + NonCancellable) { store.choices.solid = three }.let {} }
    return rememberSaveable(id, saver = TripViewer.saver(keep)) { TripViewer(keep = keep) }
}

/** Cuts a trip or joins two; the one that has what was on the page stays open. */
@Composable
private fun editor(changer: TripChanger, held: Long?, onOpen: (Long) -> Unit): (TripEdit) -> Unit {
    val cut = stringResource(R.string.trip_cut_done)
    val joined = stringResource(R.string.trip_join_done)
    val failed = stringResource(R.string.trip_out_failed)
    return { edit ->
        val step = { store: TripStore -> TripEditor(store, held).edit(edit) }
        when (edit) {
            is TripEdit.Cut -> changer.change(failed, cut, step = step)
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
}
