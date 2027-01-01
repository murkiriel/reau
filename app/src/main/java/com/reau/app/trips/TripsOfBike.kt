package com.reau.app.trips

import android.content.Context
import com.reau.app.bikes.ofTrips
import com.reau.app.settings.PanelType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext

/**
 * The trips as the screens are to show them: [mine], of the motorcycle in use, and [loose], of none that the book knows. There is no sum of all of them anywhere: the totals, the periods and the search are of one list.
 * With fewer than two motorcycles nothing is apart, save with one left after another that had trips was deleted. With none of the panel in use they are still of one alone ([com.reau.app.bikes.ofTrips]). A trip received from someone else is of no motorcycle, counts in no number and is in the list of each one: it never is out of sight. [every] is all that there is on the phone.
 * The trips of a motorcycle that the book has and cannot read now are in the list of each one too: they are not of none, so that nobody says by mistake that they are of another.
 */
internal class TripsOfBike(val mine: List<TripEntry>, val loose: List<TripEntry>, val every: List<TripEntry> = mine) {
    override fun toString(): String = "TripsOfBike"

    companion object {
        /** Of [all], with [shown] in use among the motorcycles [known]; [unread] are the ones in the book that cannot be read now, and [apart]: one that had trips was deleted ([com.reau.app.bikes.BikeBook.apart]). */
        fun of(all: List<TripEntry>, shown: Int?, known: Set<Int>, unread: Set<Int> = emptySet(), apart: Boolean = false): TripsOfBike {
            if (known.isEmpty() || known.size == 1 && !apart) return TripsOfBike(all, emptyList())
            fun unknown(trip: TripEntry) = trip.bike == null || trip.bike !in known && trip.bike !in unread
            val mine = if (shown == null) all else all.filter { it.bike == shown || it.bike in unread || it.received && unknown(it) }
            return TripsOfBike(mine, all.filter { unknown(it) && !it.received }, all)
        }
    }
}

/** The trips of the motorcycle in use, and those of none ([TripsOfBike]). */
internal fun TripStore.entriesByBike(): TripsOfBike {
    val known = book?.all().orEmpty().mapTo(HashSet()) { it.number }
    val all = entries()
    val unread = all.mapNotNullTo(HashSet()) { trip -> trip.bike?.takeIf { it !in known && book?.has(it) == true } }
    return TripsOfBike.of(all, book?.ofTrips()?.number, known, unread, apart = book?.apart == true)
}

/** The rider says that the trips [ids] are of the motorcycle [bike]. True when all of them were marked. */
internal fun TripStore.assign(ids: Collection<Long>, bike: Int): Boolean = synchronized(this) {
    // With a change left to be done, what is written now could be undone by it.
    journal.finish() && ids.filter { fileOf(it).isFile }.map { bikes.set(it, bike) }.all { it }
}

/**
 * The rider says that the trip [id], until now of another motorcycle, is of [bike]: where that one was left at the end of it is where this one was. Else it would stay after the trip is erased, which looks only at
 * the place of the trip's own motorcycle ([eraseAsked]).
 */
internal fun TripStore.changeBike(id: Long, bike: Int): Boolean = synchronized(this) {
    val from = bikes.of(id)?.takeIf { it != bike }
    val left = from?.let { bikeSpots.of(it).read() }
    val its = left != null && !left.byHand && tripAt(left.atMs) == id
    // The place first: REau ended between the two leaves the trip to be changed again, and not a place that no trip takes with it.
    (from == null || !its || bikeSpots.join(from, bike)) && assign(listOf(id), bike)
}

/** What the trips [ids] say of their motorcycle, to be put back ([relabel]) if the rider takes the saying back. */
internal fun TripStore.labelsOf(ids: Collection<Long>): Map<Long, TripLabel> = ids.associateWith(bikes::label)

internal fun TripStore.relabel(before: Map<Long, TripLabel>): Boolean = synchronized(this) {
    journal.finish() && before.filterKeys { fileOf(it).isFile }.map { (id, label) -> bikes.write(id, label) }.all { it }
}

/** The files of the motorcycle [bike] alone, which is what deleting its trips takes: none of another, of none, nor received. */
internal fun TripStore.idsOf(bike: Int): List<Long> = ids().filter { bikes.of(it) == bike }

/** Whether the trips of a motorcycle are being erased: no other erasing is taken meanwhile. */
internal val erasingBike = MutableStateFlow(false)

/**
 * The rider erases all that is of the motorcycle [bike], and nothing of another: its trips, the one being recorded too, and the place where it was left. In one turn and told as one change, whole even when the page is
 * left at once. True when all that was to go is gone.
 */
internal suspend fun TripWatch.eraseBike(context: Context, bike: Int): Boolean = withContext(Dispatchers.IO + NonCancellable) {
    if (!erasingBike.compareAndSet(expect = false, update = true)) return@withContext false
    try {
        val ids = store(context).idsOf(bike)
        val place = { store: TripStore -> store.forgetParkedOf(bike) }
        val gone = runs?.run?.erase(ids, place) ?: change(context) { store ->
            val trips = ids.map(store::eraseAsked).all { it }
            place(store) && trips
        }
        TripPost.of(context).tidy(all = true) && gone
    } finally {
        erasingBike.value = false
    }
}

/** Forgets where the motorcycle [bike] was left, also the place of no motorcycle when it is the one shown as its ([parkedOf]). */
internal fun TripStore.forgetParkedOf(bike: Int): Boolean {
    val own = bikeSpots.of(bike)
    val of = book?.of(bike)
    val alone = of?.here == true && own.read() == null && book?.all()?.count { it.type == of.type && it.here } == 1
    return (!alone || parkedLoose(of?.type == PanelType.POD).forget()) && own.forget()
}
