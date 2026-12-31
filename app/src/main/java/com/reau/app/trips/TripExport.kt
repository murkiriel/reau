package com.reau.app.trips

import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Has trips of [store] written as what goes out to others: one trip as a GPX file, or several as a zip with a GPX file for each. What is within [meters] of where any of them starts or ends is hidden in all of them,
 * or what one hides the next would show. [alive] is called before each trip is read, for years of them take a while: it throws when nobody waits for the file any more.
 */
internal class TripExport(private val store: TripStore, private val meters: Int, private val alive: () -> Unit = {}) {
    /** What was written: the first day seen of each trip that is in the file, and how many are not in it, for they have nothing left to be seen or could not be read. */
    class Written(val days: List<String>, val left: Int, private val extension: String) {
        /** The name for the file, or null when no trip is in it. */
        val fileName: String? get() = days.takeIf { it.isNotEmpty() }?.let { TripSent.fileName(it, extension) }
    }

    /** Writes what may be seen of [trip] as a GPX file; all of it is in [out] when this returns. */
    fun write(trip: TripEntry, out: OutputStream): Written {
        val plan = planFor(listOf(trip))
        val sent = sentOf(trip, plan)
        val text = out.writer()
        TripGpx(text).apply {
            begin()
            sent?.let { track(it.name, trip.id, it.seen) }
            end()
        }
        text.flush()
        return kept(plan, listOfNotNull(sent?.day), 1, "gpx")
    }

    /** Writes what may be seen of [trips] into a zip, a GPX file for each, the oldest first, and is done with [out]; [done] is told how many trips were gone through. */
    fun writeZip(trips: List<TripEntry>, out: OutputStream, done: (Int) -> Unit = {}): Written {
        val oldest = trips.sortedBy { it.id }
        val plan = planFor(oldest)
        val days = ArrayList<String>()
        val names = TripFileNames()
        ZipOutputStream(out).use { zip ->
            for ((at, trip) in oldest.withIndex()) {
                val sent = sentOf(trip, plan)
                if (sent != null) {
                    zip.putNextEntry(ZipEntry(names.of(sent.called, sent.startMs, sent.startOffsetMin)))
                    zip.writeGpx(sent, trip.id)
                    days += sent.day
                }
                done(at + 1)
            }
        }
        return kept(plan, days, oldest.size, "zip")
    }

    private fun sentOf(trip: TripEntry, plan: TripHidingPlan): TripSent? = read(trip)?.let { TripSent.of(trip, it, plan.hiding) }

    private fun kept(plan: TripHidingPlan, days: List<String>, asked: Int, extension: String): Written {
        // Before the file leaves: what it hides stays hidden in every one after it.
        if (days.isNotEmpty()) check(plan.keep())
        return Written(days, asked - days.size, extension)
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

/** The GPX file of the one trip [sent], that began at [startMs], as the next entry of this zip, which stays open. */
internal fun ZipOutputStream.writeGpx(sent: TripSent, startMs: Long) {
    val text = writer()
    TripGpx(text).apply {
        begin()
        track(sent.name, startMs, sent.seen)
        end()
    }
    text.flush()
}
