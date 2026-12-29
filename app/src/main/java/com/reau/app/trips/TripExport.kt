package com.reau.app.trips

import java.io.OutputStream

/**
 * Has trips of [store] written as one GPX file. What is within [meters] of where any of them starts or ends is hidden in all of them, or what one hides the next would show. [alive] is called before each trip is read,
 * for years of them take a while: it throws when nobody waits for the file any more.
 */
internal class TripExport(private val store: TripStore, private val meters: Int, private val alive: () -> Unit = {}) {
    /** What was written: the first day seen of each trip that is in the file, and how many are not in it, for they have nothing left to be seen or could not be read. */
    class Written(val days: List<String>, val left: Int) {
        /** The name for the file, or null when no trip is in it. */
        val fileName: String? get() = days.takeIf { it.isNotEmpty() }?.let { TripSent.fileName(it, "gpx") }
    }

    /** Writes what may be seen of [trips], the oldest first; all of it is in [out] when this returns. */
    fun write(trips: List<TripEntry>, out: OutputStream): Written {
        val oldest = trips.sortedBy { it.id }
        val plan = planFor(oldest)
        val text = out.writer()
        val gpx = TripGpx(text)
        gpx.begin()
        val days = ArrayList<String>()
        for (trip in oldest) {
            val sent = read(trip)?.let { TripSent.of(trip, it, plan.hiding) } ?: continue
            gpx.track(sent.name, trip.id, sent.seen)
            days += sent.day
        }
        gpx.end()
        text.flush()
        // Before the file leaves: what it hides stays hidden in every one after it.
        if (days.isNotEmpty()) check(plan.keep())
        return Written(days, trips.size - days.size)
    }

    /** Whether any of [trips], hidden as [write] would hide them now, has a long stop in what is seen of it ([TripSeen.hasLongStop]). Nothing is written. */
    fun hasLongStop(trips: List<TripEntry>): Boolean {
        val oldest = trips.sortedBy { it.id }
        val hiding = planFor(oldest).hiding
        return oldest.any { trip -> read(trip)?.let { hiding.of(it.points)?.hasLongStop() } == true }
    }

    private fun planFor(oldest: List<TripEntry>): TripHidingPlan {
        val ends = if (meters <= 0) emptyMap() else oldest.mapNotNull { trip -> read(trip)?.let { trip.id to TripHiding.endsOf(it.points) } }.toMap()
        return store.cuts.plan(ends, meters)
    }

    private fun read(trip: TripEntry): TripReading? {
        alive()
        return store.read(trip.id)
    }
}
