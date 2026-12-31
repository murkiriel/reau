package com.reau.app.ui

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import com.reau.app.R
import com.reau.app.trips.TripOpen
import com.reau.app.trips.ask

/**
 * "Abrir GPX" of the trips: Android's picker, and the file picked goes the way of one handed over by another app. The picker is asked for any type, since Android does not know a `.gpx` and would leave it out; what
 * is in the file says what it is. A picker left with nothing does nothing.
 */
@Composable
internal fun rememberGpxPicker(): () -> Unit {
    val context = LocalContext.current
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { file -> file?.let { TripOpen.ask(context, it, leaves = false) } }
    // A phone with no picker says that the file could not be opened.
    return { runCatching { pick.launch(arrayOf("*/*")) }.onFailure { Toast.makeText(context, R.string.trip_open_unreadable, Toast.LENGTH_LONG).show() } }
}
