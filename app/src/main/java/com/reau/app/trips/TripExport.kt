package com.reau.app.trips

import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Has trips of [store] written as what goes out to others: one trip as a GPX file, or several as a zip with a GPX file for each. What is within [meters] of where any of them starts or ends is hidden in all of them,
 * or what one hides the next would show. [alive] is called before each trip is read, for years of them take a while: it throws when nobody waits for the file any more. The places marked go only with [placeName], which
 * calls by its number in its trip each one with no name of its own.
 */
internal class TripExport(
    private val store: TripStore, private val meters: Int, private val placeName: ((Int) -> String)? = null, private val alive: () -> Unit = {},
) {
    /** What was written: the first day seen of each trip that is in the file, and how many are not in it, for they have nothing left to be seen or could not be read. */
    class Written(val days: List<String>, val left: Int, private val extension: String) {
        /** The name for the file, or null when no trip is in it. */
        val fileName: String? get() = days.takeIf { it.isNotEmpty() }?.let { TripSent.fileName(it, extension) }
    }

    /** Writes what may be seen of [trip] as a GPX file; all of it is in [out] when this returns. */
    fun write(trip: TripEntry, out: OutputStream): Written {
        val plan = planFor(listOf(trip))
        val sent = sentOf(trip, plan, marksToGo())
        val text = out.writer()
        TripGpx(text).apply {
            begin()
            places(named(sent))
            pins(sent?.pins.orEmpty())
            sent?.let { track(it.name, trip.id, it.seen, !it.untimed) }
            end()
        }
        text.flush()
        return kept(plan, listOfNotNull(sent?.day), 1, "gpx")
    }

    /**
     * Writes what may be seen of [trips] into a zip, a GPX file for each, the oldest first, and is done with [out]; [done] is told how many trips were gone through. With two or more, one file more comes first, called
     * [together], with all of them: hidden by the same plan as the others.
     */
    fun writeZip(trips: List<TripEntry>, out: OutputStream, together: String = ALL_TRIPS, done: (Int) -> Unit = {}): Written {
        val oldest = trips.sortedBy { it.id }
        val plan = planFor(oldest)
        // Read once for the whole export, which goes through each trip several times.
        val marks = marksToGo()
        val days = ArrayList<String>()
        val names = TripFileNames()
        val several = oldest.asSequence().mapNotNull { sentOf(it, plan, marks) }.take(2).count() > 1
        // Each trip is gone through twice with two files of it: the count is of trips all the same.
        fun gone(times: Int) = done(if (several) times / 2 else times)
        ZipOutputStream(out).use { zip ->
            if (several) {
                // The places go before every track: the trips that have any are gone through once for them first. In this one file they are numbered on from trip to trip.
                val marked = numbered(oldest.filter { store.marksOf(it.id, marks).isNotEmpty() }.flatMap { sentOf(it, plan, marks)?.places.orEmpty() })
                val pinned = oldest.filter { store.pins.of(it.id).isNotEmpty() }.flatMap { sentOf(it, plan, marks)?.pins.orEmpty() }
                val all = oldest.asSequence().mapIndexedNotNull { at, trip -> sentOf(trip, plan, marks)?.let { it to trip.id }.also { gone(at + 1) } }
                zip.writeTogether(together, all, marked, pinned)
            }
            for ((at, trip) in oldest.withIndex()) {
                val sent = sentOf(trip, plan, marks)
                if (sent != null) {
                    zip.putNextEntry(ZipEntry(names.of(sent.called, sent.startMs, sent.startOffsetMin, !sent.untimed)))
                    zip.writeGpx(sent, trip.id, named(sent))
                    days += sent.day
                }
                gone(if (several) oldest.size + at + 1 else at + 1)
            }
        }
        return kept(plan, days, oldest.size, "zip")
    }

    private fun marksToGo(): List<TripPlaceMark> = if (placeName == null) emptyList() else store.marks.all()

    private fun sentOf(trip: TripEntry, plan: TripHidingPlan, marks: List<TripPlaceMark>): TripSent? =
        read(trip)?.let { TripSent.of(trip, it, plan.hiding, store.marksOf(trip.id, marks), store.pins.of(trip.id)) }

    private fun named(sent: TripSent?): List<Pair<TripPlaceMark, String>> = numbered(sent?.places.orEmpty())

    /** Each of [places] with its name, or, with none, what [placeName] calls it by its number among them. */
    private fun numbered(places: List<TripPlaceMark>): List<Pair<TripPlaceMark, String>> {
        val name = placeName ?: return emptyList()
        return places.mapIndexed { i, mark -> mark to mark.name.ifEmpty { name(i + 1) } }
    }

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
internal fun ZipOutputStream.writeGpx(sent: TripSent, startMs: Long, places: List<Pair<TripPlaceMark, String>> = emptyList()) {
    val text = writer()
    TripGpx(text).apply {
        begin()
        places(places)
        pins(sent.pins)
        track(sent.name, startMs, sent.seen, !sent.untimed)
        end()
    }
    text.flush()
}

/** What the file of all the trips is called where no language says. */
internal const val ALL_TRIPS = "All trips"

/**
 * The GPX file of all the [trips], each with when it began, as a track each in the order they come, as the next entry of this zip, which stays open. One trip at a time is read and written: years of them are not held
 * at once.
 */
internal fun ZipOutputStream.writeTogether(
    name: String, trips: Sequence<Pair<TripSent, Long>>, places: List<Pair<TripPlaceMark, String>> = emptyList(), pins: List<TripPin> = emptyList(),
) {
    putNextEntry(ZipEntry("$name.gpx"))
    val text = writer()
    val gpx = TripGpx(text)
    gpx.begin()
    gpx.together()
    gpx.places(places)
    gpx.pins(pins)
    for ((sent, startMs) in trips) {
        gpx.track(sent.name, startMs, sent.seen, !sent.untimed)
        text.flush()
    }
    gpx.end()
    text.flush()
}
