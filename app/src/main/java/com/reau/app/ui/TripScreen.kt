package com.reau.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import com.reau.app.trips.TripEntry
import com.reau.app.trips.TripStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * One trip, over the list it was opened from. Its file is read off the main thread, and again only when its line in the list says something else: every ten seconds for the one being recorded while the bike moves,
 * never for the others.
 */
@Composable
internal fun TripScreen(trip: TripEntry, current: Boolean, today: Long, numbers: TripNumbers, store: TripStore, onErase: () -> Unit, onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    val path by produceState<TripPath?>(null, trip) { value = withContext(Dispatchers.IO) { TripPath.of(store.read(trip.id)) } }
    TripPage(TripUi(trip, path, today, numbers, current), onErase, onBack)
}
