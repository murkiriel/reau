package com.reau.app.ui

import android.content.Context
import android.content.Intent
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.net.toUri
import com.reau.app.R
import com.reau.app.trips.TripParked
import kotlinx.coroutines.launch

/** Shows where the last trip ended on the map app of the phone, and says in the [snackbar] that there is none. Only at the rider's tap. */
@Composable
internal fun rememberTripMaps(snackbar: SnackbarHostState): (TripParked) -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val none = stringResource(R.string.trips_parked_no_app)
    return { parked -> if (!showOnMap(context, parked)) scope.launch { snackbar.showSnackbar(none) } }
}

/** False when no app took it. What went wrong is said nowhere: the place is in the message of Android's error. */
private fun showOnMap(context: Context, parked: TripParked): Boolean =
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, parked.place.toUri()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
