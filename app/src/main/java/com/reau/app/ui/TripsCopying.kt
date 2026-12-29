package com.reau.app.ui

import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.reau.app.R
import com.reau.app.trips.TripCopy
import com.reau.app.trips.TripStore
import com.reau.app.trips.TripsBack
import com.reau.app.ui.components.NavRow
import com.reau.app.ui.theme.REauSpace
import java.time.LocalDate
import kotlinx.coroutines.launch

/** The copy of all the trips ([TripCopy]): [onCopy] has it saved where the rider picks, and [onBring] has one picked and read; [busy] while either is at work. */
internal class TripsCopier(val busy: Boolean, val onCopy: () -> Unit, val onBring: () -> Unit)

/** The copy for the page of the trips, on the day [today]; the [snackbar] says how it went. */
@Composable
internal fun rememberTripsCopier(store: TripStore, today: Long, snackbar: SnackbarHostState): TripsCopier {
    val scope = rememberCoroutineScope()
    val words = backWords()
    val context = LocalContext.current
    // A copy that was still being made when the page was left is given up: a message of Android's, which outlives the page, says so.
    val out = rememberTripOut(teller(snackbar), onLeft = { sayAfterLeaving(context, R.string.trips_copy_left) })
    val back = rememberTripIn { scope.launch { snackbar.showSnackbar(words.of(it)) } }
    val onCopy = {
        out.save { bytes, alive ->
            check(TripCopy(store, alive).write(bytes) > 0)
            TripCopy.fileName(LocalDate.ofEpochDay(today).toString())
        }
    }
    return TripsCopier(out.busy || back.busy, onCopy, back.pick)
}

/** What is said of a copy that was read. */
internal class TripsBackWords(
    private val done: (Int) -> String, private val part: (String) -> String, private val had: String, private val none: String, private val failed: String,
) {
    fun of(back: TripsBack?): String = when {
        back == null -> failed
        back.added + back.had == 0 -> none
        back.lacking -> part(done(back.added))
        back.added == 0 -> had
        else -> done(back.added)
    }
}

@Composable
private fun backWords(): TripsBackWords {
    val resources = LocalResources.current
    return TripsBackWords(
        done = { resources.getQuantityString(R.plurals.trips_back_done, it, it) }, part = { resources.getString(R.string.trips_back_part, it) },
        stringResource(R.string.trips_back_had), stringResource(R.string.trips_back_none), stringResource(R.string.trip_out_failed),
    )
}

/** All the trips to a file, and back from one, also with none here. It asks which of the two, and says first what such a file tells: it is the only one that leaves REau with nothing hidden and with the notes. */
@Composable
internal fun TripsCopyRow(ui: TripsUi, actions: TripsKeptActions) {
    var asking by rememberSaveable { mutableStateOf(false) }
    val sub = stringResource(if (ui.copying) R.string.headline_preparing else R.string.trips_copy_sub)
    NavRow(stringResource(R.string.trips_copy), { asking = !ui.copying }, "trips_copy", sub)
    if (!asking) return
    val some = !ui.trips.isNullOrEmpty()
    val text = stringResource(R.string.trips_back_text)
    TripAsking(R.string.trips_copy, if (some) "${stringResource(R.string.trips_copy_text)}\n\n$text" else text, { asking = false }) {
        val button = Modifier.heightIn(min = REauSpace.touch)
        OutlinedButton({ asking = false; actions.onBring() }, button.testTag("trips_back"), shape = MaterialTheme.shapes.small) {
            Text(stringResource(R.string.trips_back))
        }
        if (some) Button({ asking = false; actions.onCopy() }, button.testTag("trips_copy_save"), shape = MaterialTheme.shapes.small) {
            Text(stringResource(R.string.wallpaper_save))
        }
    }
}
