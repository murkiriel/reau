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
        val hiding = TripHiding(if (meters > 0) oldest.flatMap { trip -> read(trip)?.let { TripHiding.endsOf(it.points) }.orEmpty() } else emptyList(), meters)
        val text = out.writer()
        val gpx = TripGpx(text)
        gpx.begin()
        val days = ArrayList<String>()
        for (trip in oldest) {
            val sent = read(trip)?.let { TripSent.of(trip, it, hiding) } ?: continue
            gpx.track(sent.name, trip.id, sent.seen)
            days += sent.day
        }
        gpx.end()
        text.flush()
        return Written(days, trips.size - days.size)
    }

    private fun read(trip: TripEntry): TripReading? {
        alive()
        return store.read(trip.id)
    }
}
