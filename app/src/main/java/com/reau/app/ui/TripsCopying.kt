package com.reau.app.ui

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import com.reau.app.R
import com.reau.app.trips.TripCopy
import com.reau.app.trips.TripEntry
import com.reau.app.trips.TripExport
import com.reau.app.trips.TripStatus
import com.reau.app.trips.TripStore
import com.reau.app.trips.TripsBack
import com.reau.app.trips.TripsLack
import java.time.LocalDate
import kotlinx.coroutines.launch

/**
 * The trips that may be shared now: not one that is not over, nor one that cannot be read, nor one received from others, which is not the rider's to hand on with his own (the whole copy keeps it).
 */
internal fun tripsToShare(trips: List<TripEntry>, status: TripStatus): List<TripEntry> =
    trips.filter { it.readable && !it.received && !status.mayChange(it.id) }

/** What is being done with all the trips. */
internal enum class TripsWork { SAVING, SHARING, RESTORING }

/**
 * The copy of all the trips: [onSave] has it saved where the rider picks ([TripCopy]), [onShare] hands the GPX files of the trips, with their ends hidden, to another app ([TripExport]), and [onRestore] has a file picked
 * and read. [work] while any of them is at it, and [done] how many trips it has gone through.
 */
internal class TripsCopier(
    private val state: TripsCopyState, val onSave: () -> Unit, val onShare: () -> Unit, val onRestore: () -> Unit, private val busy: () -> Boolean,
) {
    val work: TripsWork? get() = state.work.takeIf { busy() }
    val done: Int get() = state.done

    /** How many trips were read so far while a copy is being brought back; null while none is. */
    val restoring: Int? get() = done.takeIf { work == TripsWork.RESTORING }
}

/** What the copy is doing, written also from the thread that reads and writes the files. */
internal class TripsCopyState {
    var work by mutableStateOf<TripsWork?>(null)
    var done by mutableIntStateOf(0)

    /** How many trips the last share left out, having nothing to be seen. */
    var left = 0

    fun begin(of: TripsWork) {
        work = of
        done = 0
        left = 0
    }
}

/**
 * The copy for the pages of the trips, on the day [today]; [shared] is what may be shared now, and [meters] what is hidden at each end of it. The [snackbar] says how it went. It is kept by the page of the trips, so that
 * leaving the page of the copy does not give up what it is doing.
 */
@Composable
internal fun rememberTripsCopier(store: TripStore, today: Long, shared: List<TripEntry>, meters: Int, snackbar: SnackbarHostState): TripsCopier {
    val scope = rememberCoroutineScope()
    val words = backWords()
    val context = LocalContext.current
    val resources = LocalResources.current
    val state = remember { TripsCopyState() }
    val trips by rememberUpdatedState(shared)
    val hidden by rememberUpdatedState(meters)
    val saved = stringResource(R.string.trip_saved)
    val failed = stringResource(R.string.trip_out_failed)
    val nothing = stringResource(R.string.trips_share_nothing)
    val together = stringResource(R.string.trips_all_file)
    val placeName = tripPlaceNames(context)
    fun say(text: String) {
        scope.launch { snackbar.showSnackbar(text) }
    }
    // A copy that was still being made when the page was left is given up: a message of Android's, which outlives the page, says so.
    val out = rememberTripOut(
        { outcome -> say(if (outcome == TripOutcome.SAVED) saved else if (outcome == TripOutcome.NOTHING) nothing else failed) },
        onLeft = { sayAfterLeaving(context, R.string.trips_copy_left) },
    )
    val back = rememberTripIn(done = { state.done = it }) { say(words.of(it)) }
    val onSave = {
        state.begin(TripsWork.SAVING)
        out.save { bytes, alive ->
            check(TripCopy(store, alive).write(bytes, together) { state.done = it } > 0)
            TripCopy.fileName(LocalDate.ofEpochDay(today).toString())
        }
    }
    val onShare = {
        state.begin(TripsWork.SHARING)
        out.send { bytes, alive ->
            val written = TripExport(store, hidden, placeName, alive).writeZip(trips, bytes, together) { state.done = it }
            state.left = written.left
            if (written.fileName != null && written.left > 0) say(resources.getQuantityString(R.plurals.trips_left_out, written.left, written.left))
            written.fileName
        }
    }
    val onRestore = {
        state.begin(TripsWork.RESTORING)
        back.pick()
    }
    return TripsCopier(state, onSave, onShare, onRestore) { out.busy || back.busy }
}

/** What is said of a file of trips that was read. */
internal class TripsBackWords(
    private val done: (Int) -> String, private val part: (String) -> String, private val had: String, private val none: (TripsLack?) -> String,
    private val failed: String, private val untimed: String,
) {
    fun of(back: TripsBack?): String = when {
        back == null -> failed
        // With none back, the true reason: what stopped the reading, or what the file has.
        back.added + back.had == 0 -> if (back.untimed && (!back.lacking || back.why == TripsLack.BROKEN)) untimed else none(back.why.takeIf { back.lacking })
        back.lacking || back.untimed -> part(done(back.added))
        back.added == 0 -> had
        else -> done(back.added)
    }
}

@Composable
private fun backWords(): TripsBackWords {
    val resources = LocalResources.current
    return TripsBackWords(
        done = { resources.getQuantityString(R.plurals.trips_back_done, it, it) }, part = { resources.getString(R.string.trips_back_part, it) },
        stringResource(R.string.trips_back_had), { resources.getString(whyNone(it)) }, stringResource(R.string.trip_out_failed),
        stringResource(R.string.trips_back_untimed),
    )
}

/** What is said of a file of which no trip came: [lack] when something stopped it, else it has none. */
internal fun whyNone(lack: TripsLack?): Int = when (lack) {
    TripsLack.ROOM -> R.string.trips_back_room
    TripsLack.LIMIT -> R.string.trips_back_limit
    TripsLack.NEWER -> R.string.trips_back_newer
    TripsLack.SHORT -> R.string.trips_back_short
    TripsLack.BROKEN -> R.string.trips_back_broken
    null -> R.string.trips_back_none
}
