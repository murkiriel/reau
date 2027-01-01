package com.reau.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import com.reau.app.R
import com.reau.app.bikes.BikesShown
import com.reau.app.trips.TripEntry
import com.reau.app.ui.components.NavRow
import com.reau.app.ui.components.SettingsGroup

/**
 * Whether the motorcycle of [trip] may be said anew, which corrects a mistake made in "Trajetos sem moto": with two or more, a trip of the rider's that the recorder is done with ([held]), and not one of a motorcycle
 * that cannot be read now.
 */
internal fun tripMayMove(trip: TripEntry, held: Boolean, bikes: BikesShown?): Boolean =
    bikes != null && bikes.several && !held && !trip.received && (trip.bike == null || bikes.all.any { it.number == trip.bike })

@Composable
internal fun TripMotoRow(onClick: (() -> Unit)?) {
    if (onClick != null) SettingsGroup(null, null, listOf({ NavRow(stringResource(R.string.moto_trip_change), onClick, "trip_moto") }))
}

/** What the row of the motorcycle does on the page of [trip], with its question; null when it is not offered. */
@Composable
internal fun tripMotoAsk(trip: TripEntry, held: Boolean, changes: Int, onPicked: (Int) -> Unit): (() -> Unit)? {
    val bikes = bikesNow(changes)
    var asking by rememberSaveable(trip.id) { mutableStateOf(false) }
    if (!tripMayMove(trip, held, bikes)) return null
    if (asking) {
        WhichBike(bikes?.all.orEmpty(), { asking = false }) {
            asking = false
            if (it != trip.bike) onPicked(it)
        }
    }
    return { asking = true }
}
