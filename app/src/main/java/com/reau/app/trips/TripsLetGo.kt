package com.reau.app.trips

import com.reau.app.bikes.Bike
import com.reau.app.settings.PanelType

// A motorcycle that the rider deletes ([com.reau.app.bikes.BikeErasing]): its trips stay, whole, and are of none.

/** How many trips are of the motorcycle [bike], or have a piece that is. */
internal fun TripStore.tripsOf(bike: Int): Int = ids().count { id -> bikes.label(id).let { it.bike == bike || bike in it.pieces.values } }

/**
 * The trips of [bike], and the pieces of the joined ones, are of none, with their names, notes and places as they are; where it was left goes. [last]: there is no other of its type, and the place kept for none of that
 * panel goes too, or it would be on show in its stead. False when some of it is still to be done; done again it loses nothing.
 */
internal fun TripStore.letGoOf(bike: Bike, last: Boolean): Boolean = synchronized(this) {
    // With a change left to be done, what is written now could be undone by it.
    journal.finish() && bikes.renumber(bike.number, null) && forgetParkedOf(bike.number) && (!last || parkedLoose(bike.type == PanelType.POD).forget())
}

/** Whether there is a trip of the rider's that is of no motorcycle, which is what "Trajetos sem moto" has ([TripsOfBike.loose]). */
internal fun TripStore.anyLoose(): Boolean = ids().any { id -> !origins.isReceived(id) && bikes.of(id).let { it == null || book?.has(it) == false } }
