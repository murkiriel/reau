package com.reau.app.ui

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.reau.app.R
import com.reau.app.service.Phase
import com.reau.app.service.Projection
import com.reau.app.trips.TripMarked
import com.reau.app.trips.TripPlaceMark
import com.reau.app.trips.TripWatch
import com.reau.app.trips.mark
import com.reau.app.trips.marksOf
import com.reau.app.ui.components.MsIcon
import com.reau.app.ui.components.hairline
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Whether the card "Lugares marcados" is on the main screen: in the Dev build alone, with the projection on and the trips recorded. */
internal fun tripPlacesShown(debugBuild: Boolean, projection: Projection, tripsOn: Boolean?): Boolean =
    debugBuild && projection.phase == Phase.RUNNING && tripsOn == true

/** What a marked place with no name is called in a file that goes out, by its number; null in the public app, which sends none. */
internal fun tripPlaceNames(context: Context, debugBuild: Boolean = com.reau.app.BuildConfig.DEBUG): ((Int) -> String)? =
    if (debugBuild) { number -> context.getString(R.string.trip_places_gpx_name, number) } else null

/** Whether the button goes under the words: in a card [widthDp] wide, with letters [fontScale] times their size, the words would have too little room beside it. */
internal fun tripPlacesStacked(widthDp: Float, fontScale: Float): Boolean = widthDp - BESIDE_DP < LEAST_WORDS_DP * fontScale

/** The card of the main screen that marks where the bike is now, with how many places the trip under way has. */
@Composable
internal fun TripPlacesCard(snackbar: SnackbarHostState) {
    val context = LocalContext.current
    val status by TripWatch.status.collectAsStateWithLifecycle()
    val store = remember { TripWatch.store(context) }
    // With the bike standing at a stop, the trip is not over: it is still this one.
    val trip = status.current ?: status.held
    val places by produceState(emptyList<TripPlaceMark>(), status.changes, trip) {
        value = withContext(Dispatchers.IO) { trip?.let(store::marksOf).orEmpty() }
    }
    TripPlacesView(places, rememberMarking(snackbar))
}

/** A tap on "Marcar": marks, says in the [snackbar] how it went, and takes the mark back if asked to. */
@Composable
private fun rememberMarking(snackbar: SnackbarHostState): () -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val locale = displayLocale()
    val undo = stringResource(R.string.trip_places_undo)
    val noPosition = stringResource(R.string.trip_places_no_fix)
    val noTrip = stringResource(R.string.trip_places_no_trip)
    val failed = stringResource(R.string.trip_places_failed)
    val notUndone = stringResource(R.string.trip_places_undo_failed)
    val resources = LocalResources.current
    return {
        scope.launch {
            val marking = TripWatch.mark()
            // What was said before goes at once: this tap's answer is the one to be read.
            snackbar.currentSnackbarData?.dismiss()
            val mark = marking.mark
            if (mark == null) {
                snackbar.showSnackbar(
                    when (marking.how) {
                        TripMarked.NO_POSITION -> noPosition
                        TripMarked.NO_TRIP -> noTrip
                        TripMarked.MARKED, TripMarked.NOT_KEPT -> failed
                    },
                )
            } else {
                val said = resources.getString(R.string.trip_places_marked, written(mark.atMs, mark.offsetMin, "HHmm", locale))
                if (snackbar.showSnackbar(said, undo, duration = SnackbarDuration.Long) == SnackbarResult.ActionPerformed) {
                    if (!TripWatch.change(context) { it.marks.remove(listOf(mark.atMs)) }) snackbar.showSnackbar(notUndone)
                }
            }
        }
    }
}

/** The card drawn from the [places] of the trip under way alone: a flag, its name, what is known and the button, which is large enough for a gloved finger. */
@Composable
internal fun TripPlacesView(places: List<TripPlaceMark>, onMark: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val shape = MaterialTheme.shapes.large
    BoxWithConstraints(
        Modifier.fillMaxWidth().clip(shape).background(colors.surfaceContainer).border(1.dp, hairline(0.22f), shape)
            .padding(horizontal = 12.dp).testTag("places_card"),
    ) {
        if (tripPlacesStacked(maxWidth.value, LocalDensity.current.fontScale)) {
            Column(Modifier.padding(vertical = 8.dp), Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PlacesFlag()
                    PlacesWords(places, Modifier.weight(1f))
                }
                PlacesButton(onMark, Modifier.fillMaxWidth())
            }
        } else {
            Row(Modifier.heightIn(min = 64.dp).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                PlacesFlag()
                PlacesWords(places, Modifier.weight(1f).padding(horizontal = 8.dp))
                PlacesButton(onMark)
            }
        }
    }
}

@Composable
private fun PlacesFlag() {
    val colors = MaterialTheme.colorScheme
    Box(Modifier.size(40.dp).background(colors.primary, MaterialTheme.shapes.small), Alignment.Center) {
        MsIcon(R.drawable.ic_ms_flag, 22.dp, colors.onPrimary)
    }
}

@Composable
private fun PlacesWords(places: List<TripPlaceMark>, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    val last = places.lastOrNull()
    val line = if (last == null) {
        stringResource(R.string.trip_places_none)
    } else {
        pluralStringResource(R.plurals.trip_places_count, places.size, places.size, tripHour(last.atMs, last.offsetMin))
    }
    Column(modifier) {
        Text(stringResource(R.string.trip_places_title), style = MaterialTheme.typography.titleMedium, color = colors.onSurface)
        Text(line, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant, modifier = Modifier.testTag("places_line"))
    }
}

@Composable
private fun PlacesButton(onMark: () -> Unit, modifier: Modifier = Modifier) {
    Button(onMark, modifier.heightIn(min = 48.dp).widthIn(min = 112.dp).testTag("places_mark"), shape = MaterialTheme.shapes.small) {
        Text(stringResource(R.string.trip_places_mark), style = MaterialTheme.typography.titleMedium)
    }
}

/** The room that the words need beside the flag and the button at the usual size of letters, and what these and the gaps take. */
private const val LEAST_WORDS_DP = 110f
private const val BESIDE_DP = 200f
