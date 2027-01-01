package com.reau.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.reau.app.R
import com.reau.app.trips.TripMoment
import com.reau.app.trips.TripWatch
import com.reau.app.trips.entriesByBike
import com.reau.app.ui.components.ShortcutTile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The shortcut to the trips, with [sub] ([tripsSub]) under its name. */
@Composable
internal fun TripsTile(sub: String, extras: MainExtras, modifier: Modifier) {
    ShortcutTile(R.drawable.ic_ms_map, stringResource(R.string.trips_title), sub, extras.onOpenTrips, modifier, tag = "open_trips")
}

/** What the shortcut says with the switch [on] or off: what the recording does or what keeps it from it, in a few words, or how many trips there are. */
@Composable
internal fun tripsSub(on: Boolean): String {
    val context = LocalContext.current
    val status by TripWatch.status.collectAsStateWithLifecycle()
    val focused = LocalWindowInfo.current.isWindowFocused
    LaunchedEffect(focused, on, status.moment == TripMoment.OFF) { if (on) TripWatch.look(context) }
    val store = remember { TripWatch.store(context) }
    val words = TripLook.tile(on, status)
    val count by produceState<Int?>(null, status.changes, words == null) {
        if (words == null) value = withContext(Dispatchers.IO) { store.entriesByBike().mine.count { !it.received } }
    }
    if (words != null) return stringResource(words)
    return when (val trips = count) {
        // Not counted yet: an empty line for a moment.
        null -> ""
        0 -> stringResource(R.string.trips_tile_none)
        else -> pluralStringResource(R.plurals.trips_tile_count, trips, trips)
    }
}
