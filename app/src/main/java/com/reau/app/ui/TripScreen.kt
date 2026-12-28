package com.reau.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.reau.app.data.LogFiles
import com.reau.app.trips.TripEntry
import com.reau.app.trips.TripLog
import com.reau.app.trips.TripStore
import com.reau.app.trips.TripWatch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * One trip, over the list it was opened from, and over it the part of the ride log that was tapped. Its file is read off the main thread, and again only when its line in the list says something else: every ten
 * seconds for the one being recorded while the bike moves, never for the others. The log is read once each time the trip is opened.
 */
@Composable
internal fun TripScreen(
    trip: TripEntry, current: Boolean, today: Long, numbers: TripNumbers, store: TripStore, onErase: () -> Unit, onShareLogs: () -> Unit, onBack: () -> Unit,
) {
    val context = LocalContext.current
    val path by produceState<TripPath?>(null, trip) { value = withContext(Dispatchers.IO) { TripPath.of(store.read(trip.id)) } }
    val log by produceState<TripLog?>(null, trip.id) { value = TripWatch.logOf(context, trip) }
    val scroll = rememberScrollState()
    val player = rememberSaveable(trip.id, saver = TripPlayer.Saver) { TripPlayer() }
    var part by remember { mutableStateOf<LogFiles.Spot?>(null) }
    val spot = part
    if (spot != null) {
        LogViewerScreen(null, { part = null }, spot, onShareLogs)
    } else {
        BackHandler(onBack = onBack)
        TripPage(TripUi(trip, path, today, numbers, current, log), TripActions(onBack, onErase, onOpenLog = { part = it }), scroll, player)
    }
}
