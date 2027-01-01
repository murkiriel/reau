package com.reau.app.bikes

import com.reau.app.dash.DashName
import com.reau.app.settings.PanelType
import com.reau.app.trips.TripStore
import com.reau.app.trips.of
import com.reau.app.trips.ownIds
import com.reau.app.trips.set

/** What an install without the book knows of the rider's motorcycles: the dash's name, the Pod's address and the panel chosen. */
internal class BikeKnown(val dashName: String, val podAddress: String?, val panel: PanelType, val unsure: Boolean = false) {
    override fun toString(): String = "BikeKnown"
}

/**
 * The update from a version without the book: the dash's name and the Pod's address kept become motorcycles, and the trips recorded until then are of the one there is, if there is only one. With two, or none, they are
 * of none. [adopt] hands a motorcycle what was kept with no number (the dash's readings, the place where it was left); false when it could not. Done again after an end of the app in its middle, it loses nothing and
 * doubles nothing: what was decided of the trips is written before any of them is marked.
 */
internal class BikeMigration(private val book: BikeBook, private val store: TripStore, private val adopt: (Bike) -> Boolean) {
    fun run(known: BikeKnown) {
        if (book.migrated || book.waits) return
        val bikes = made(known) ?: return
        if (book.current == null) book.current = (bikes.firstOrNull { it.type == known.panel } ?: bikes.firstOrNull())?.number
        // Unsure (something was never read): there may be another motorcycle, so the trips are of none.
        val one = bikes.singleOrNull()?.takeIf { !known.unsure }?.number ?: 0
        val plan = book.plan ?: BikePlan(one, store.ids().firstOrNull() ?: 0)
        if (!book.keepPlan(plan)) return
        val adopted = bikes.map(adopt).all { it }
        val marked = mark(plan)
        if (adopted && marked) book.migrated = true
    }

    /**
     * The motorcycles of what is [known]; null when one could not be written: all of it again at the next start, or a motorcycle alone would be given what may be of the other.
     */
    private fun made(known: BikeKnown): List<Bike>? {
        val name = known.dashName.takeIf(DashName::isDashName)
        val wanted = listOfNotNull(name?.let { { book.ensureDash(it) } }, known.podAddress?.let { { book.ensurePod(it) } })
        val bikes = wanted.mapNotNull { it() }
        return bikes.takeIf { it.size == wanted.size }
    }

    /** True when every trip that the [plan] gives to a motorcycle has it. */
    private fun mark(plan: BikePlan): Boolean =
        plan.bike == 0 || store.ownIds().filter { it <= plan.upTo && store.bikes.of(it) == null }.map { store.bikes.set(it, plan.bike) }.all { it }
}
