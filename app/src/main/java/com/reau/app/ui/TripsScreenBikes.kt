package com.reau.app.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.reau.app.R
import com.reau.app.bikes.BikeShown
import com.reau.app.settings.PanelType
import com.reau.app.trips.TripStore
import com.reau.app.trips.TripWatch
import com.reau.app.trips.TripsOfBike
import com.reau.app.trips.eraseBike
import com.reau.app.trips.erasingBike
import com.reau.app.trips.parkedOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The page of the copy, with what its buttons do. */
@Composable
internal fun CopyPage(ui: TripsCopyUi, copier: TripsCopier, onEraseAll: () -> Unit, snackbar: SnackbarHostState, onBack: () -> Unit) {
    val eraseMoto = motoEraser(snackbar)
    TripsCopyPage(
        ui,
        TripsCopyActions(
            onBack = onBack, onSave = copier.onSave, onShare = copier.onShare, onRestore = copier.onRestore, onEraseAll = onEraseAll,
            onEraseMoto = eraseMoto,
        ),
        snackbar,
    )
}

/** What the page of the copy needs of the motorcycle in use, with two or more; [lists] are the trips as read, and [changes] says when to look again. */
@Composable
internal fun copyMoto(moto: BikeShown?, lists: TripsOfBike?, store: TripStore, changes: Int): TripsCopyMoto? {
    val spot by produceState(false, changes, moto?.number) {
        value = withContext(Dispatchers.IO) { moto != null && store.parkedOf(moto.type == PanelType.POD).read() != null }
    }
    val erasing by erasingBike.collectAsStateWithLifecycle()
    if (moto == null) return null
    return TripsCopyMoto(bikeTitle(moto), lists?.mine.orEmpty().count { it.bike == moto.number }, lists?.every?.size ?: 0, spot, moto.number, erasing)
}

/** Erases all that is of one motorcycle, and says in the [snackbar] how it went. */
@Composable
internal fun motoEraser(snackbar: SnackbarHostState): (Int) -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val done = stringResource(R.string.trips_erased)
    val left = stringResource(R.string.trips_erase_failed)
    return { bike -> scope.launch { snackbar.showSnackbar(if (TripWatch.eraseBike(context, bike)) done else left) } }
}

/** The trips of before two motorcycles are not lost: where they are. */
@Composable
internal fun LooseHint(loose: Int) {
    Text(
        pluralStringResource(R.plurals.moto_empty_loose, loose, loose), Modifier.fillMaxWidth().testTag("trips_none_loose"),
        color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center,
    )
}
