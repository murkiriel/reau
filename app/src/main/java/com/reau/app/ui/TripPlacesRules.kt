package com.reau.app.ui

import com.reau.app.R
import com.reau.app.trips.TripMarked
import com.reau.app.trips.TripPlaceMark

/** The places of the [trip] under way, or that may still go on, as [read] for it: none of a trip that is over, also while the card is still to read. */
internal fun tripPlacesOf(trip: Long?, read: Pair<Long?, List<TripPlaceMark>>): List<TripPlaceMark> =
    if (trip != null && read.first == trip) read.second else emptyList()

/** What is said when a tap marked nothing and [how]: what keeps the phone's place from being asked ([blocker]) comes before what the recorder lacks. */
internal fun tripPlaceRefusal(how: TripMarked, blocker: ParkedUpdate?): Int = when {
    how == TripMarked.NOT_KEPT || how == TripMarked.MARKED -> R.string.trip_places_failed
    blocker == ParkedUpdate.NOT_USED -> R.string.parked_not_used
    blocker == ParkedUpdate.NO_PERMISSION -> R.string.parked_no_permission
    blocker == ParkedUpdate.LOCATION_OFF -> R.string.parked_location_off
    how == TripMarked.NO_POSITION -> R.string.trip_places_no_fix
    else -> R.string.trip_places_no_trip
}
