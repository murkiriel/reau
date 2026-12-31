package com.reau.app.trips

import java.io.ByteArrayOutputStream
import java.io.FilterInputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** What came of a copy ([TripCopy.read]): how many trips are here because of it, how many of its trips were here already, whether some of it could not be read, or kept, and whether points of it had no time. */
internal class TripsBack(val added: Int, val had: Int, val lacking: Boolean, val untimed: Boolean = false)

/**
 * All the trips of [store] in one file for the rider to keep, and back from it, since a new phone and an REau installed again have none: a zip with a GPX file of each trip, whole, that maps and other apps read, and in
 * the folder `reau` REau's own part, the file of each trip and beside it those of its name, note and hidden places, as they are here. That part is what brings the trips back, exactly; the zips of before have it
 * alone, and a zip or a file of GPX alone, also of another app, is read as well ([TripGpxReader]). What is brought back may be anybody's file: of it only what reads as a trip is kept, in a file named here and with its
 * numbers worked out from its points; and no trip that is here is touched. [goOn] is called before each trip, and throws when there is no room for more, or when nobody waits for it.
 */
internal class TripCopy(private val store: TripStore, private val goOn: () -> Unit = {}) {
    /**
     * Writes all the trips to [out], and is done with it; how many they are. It may take minutes, and once the rider cuts or joins any of them it fails: a part would be in it twice, or not at all.
     */
    fun write(out: OutputStream): Int {
        val (edits, trips) = synchronized(store) { store.edits to store.entries() }
        val names = TripFileNames()
        ZipOutputStream(out).use { zip ->
            for (trip in trips) {
                goOn()
                // Before its trip, so that a copy that ends in the middle has no trip whose name is lacking.
                for ((extension, content) in beside(trip)) {
                    zip.putNextEntry(ZipEntry("$OWN${trip.id}$extension"))
                    zip.write(content)
                }
                zip.putNextEntry(ZipEntry("$OWN${trip.id}$TRIP"))
                store.fileOf(trip.id).inputStream().use { it.copyTo(zip) }
                val sent = store.read(trip.id)?.let { TripSent.of(trip, it, TripHiding(emptyList(), 0)) } ?: continue
                zip.putNextEntry(ZipEntry(names.of(sent.called, sent.startMs, sent.startOffsetMin)))
                zip.writeGpx(sent, trip.id)
            }
        }
        check(store.edits == edits)
        return trips.size
    }

    /** What the copy has of [trip] besides its file, each by the end of its name; what is brought back of each is in [takeOwn]. */
    private fun beside(trip: TripEntry): List<Pair<String, ByteArray>> = buildList {
        if (!trip.note.isEmpty) add(NOTE to trip.note.content().toByteArray())
        val hidden = store.cuts.of(trip.id)
        if (hidden.isNotEmpty()) add(TripCuts.EXTENSION to hidden.joinToString("\n") { it.line() }.toByteArray())
    }

    /**
     * The most that is read of a copy, or a small file could keep REau at it for hours, or take all its memory: so many [files], so many [bytes] once out of the zip, and no more names and notes [waiting] for their trips
     * than these characters. Ten years of riding twelve hours a day are about 120,000 files and 3 GB, with no more than one of them waiting.
     */
    class Most(val files: Int = 500_000, val bytes: Long = 8L shl 30, val waiting: Int = 16 shl 20)

    /**
     * Keeps the trips of the file that [open] opens that are not here yet, with their names and notes. It may take minutes, and what the rider does to the trips meanwhile stands: one that is erased, or joined to
     * another, does not come back, and once all of them are erased nothing more comes. The file is opened again for the GPX files of a zip with no part of REau's own, and to tell a zip from a GPX file.
     */
    fun read(open: () -> InputStream, most: Most = Most(), done: (Int) -> Unit = {}): TripsBack {
        val got = Bringing(most.waiting, done)
        val whole = runCatching {
            if (!isZip(open)) {
                open().use { got.gpx(it) }
            } else if (!ownPart(open, most, got)) {
                gpxParts(open, most, got)
            }
        }.isSuccess
        return TripsBack(got.added.size, got.had, got.lacking || !whole, got.untimed)
    }

    private fun isZip(open: () -> InputStream): Boolean = open().use { from -> from.read() == 'P'.code && from.read() == 'K'.code }

    /** Takes in REau's own part of the zip; false when it has none of a trip. */
    private fun ownPart(open: () -> InputStream, most: Most, got: Bringing): Boolean {
        var any = false
        open().use { from ->
            val zip = Counted(from, most)
            for (entry in generateSequence { zip.nextEntry }) {
                goOn()
                val name = entry.name.substringAfterLast('/')
                val id = name.substringBefore('.').toLongOrNull()?.takeIf { it in STARTS } ?: continue
                if (name == "$id$TRIP") any = true
                takeOwn(zip, id, name.removePrefix("$id"), got)
            }
        }
        return any
    }

    private fun takeOwn(zip: ZipInputStream, id: Long, extension: String, got: Bringing) {
        when (extension) {
            NOTE -> got.take(id, TripNote.read(zip.all(TripNote.BYTES_KEPT).decodeToString()))
            TripCuts.EXTENSION -> got.hide(id, TripCut.read(zip.all(TripNote.BYTES_KEPT).decodeToString()))
            TRIP -> got.take(id) { zip.all(MOST_TRIP) }
        }
    }

    /** Takes in the GPX files of a zip; one that cannot be read does not stop the others. */
    private fun gpxParts(open: () -> InputStream, most: Most, got: Bringing) {
        open().use { from ->
            val zip = Counted(from, most)
            for (entry in generateSequence { zip.nextEntry }) {
                goOn()
                if (entry.isDirectory || !entry.name.endsWith(".gpx", ignoreCase = true)) continue
                runCatching { got.gpx(zip) }.onFailure {
                    // Past the most that is read, or with all the trips erased, or no room, nothing more is taken.
                    goOn()
                    zip.checkLeft()
                    got.lack()
                }
            }
        }
    }

    /** Counts all that comes out of the zip, also of the files that are passed over: to come to the next one they have to be read. More than [most] ends the reading. */
    private class Counted(from: InputStream, private val most: Most) : ZipInputStream(from) {
        private var files = 0
        private var bytes = 0L

        override fun getNextEntry(): ZipEntry? = super.getNextEntry()?.also { check(++files <= most.files) }

        override fun read(some: ByteArray, at: Int, size: Int): Int = super.read(some, at, size).also {
            bytes += it.coerceAtLeast(0)
            checkLeft()
        }

        fun checkLeft() = check(bytes <= most.bytes)
    }

    /** What came of the copy until now. */
    private inner class Bringing(private val mostWaiting: Int, private val done: (Int) -> Unit) {
        private val emptied = store.emptied

        /** The trips that were here before it. */
        private val here = store.ids().toHashSet()
        val added = HashSet<Long>()
        var had = 0
            private set
        var lacking = false
            private set
        var untimed = false
            private set

        /** When the trips that are here began and ended, to tell a track of one of them: read at the first track there is. */
        private var spans: ArrayList<LongRange>? = null

        fun lack() {
            lacking = true
        }

        /** Takes in the tracks of the GPX file [from]; it throws when it is not one. */
        fun gpx(from: InputStream) {
            // The parser closes what it reads, and the zip goes on after this file.
            val kept = object : FilterInputStream(from) {
                override fun close() = Unit
            }
            val read = TripGpxReader(store.offsetMin) { track(it) }.read(kept)
            untimed = untimed || read.untimed
            lacking = lacking || read.lacking
        }

        /** A track is a trip that is here when it began with one, or when more than half of it is in the time of one: a shared file has no more of a trip than what may be seen of it. */
        private fun track(track: TripGpxTrack) {
            goOn()
            val id = track.startMs.takeIf { it in STARTS } ?: return lack()
            val bytes = ByteArray(TripFormat.HEADER_BYTES) + track.records
            val took = TripReading(id, 0, keepPoints = false).apply {
                for (i in 0 until track.records.size / TripFormat.RECORD_BYTES) TripFormat.record(track.records, i * TripFormat.RECORD_BYTES)?.let(::add)
            }.sum.totals.totalMs
            val all = spans ?: store.entries().mapTo(ArrayList()) { it.id..it.endMs }.also { spans = it }
            val span = id..id + took
            val within = all.any { minOf(it.last, span.last) - maxOf(it.first, span.first) > took / 2 }
            if (id in here || id in added || within) {
                had++
                done(added.size + had)
                return
            }
            val note = TripNote.of(TripNote.cut(track.name, TripNote.NAME_MOST), "").takeUnless { it.isEmpty }
            val before = added.size
            put(id, bytes, note, emptyList())
            if (added.size > before) all += span
            done(added.size + had)
        }

        /** The notes whose trips have not come yet, and what they take together. */
        private val early = HashMap<Long, TripNote>()
        private var waiting = 0

        /** What was hidden of the trips that have not come yet. */
        private val hidden = HashMap<Long, List<TripCut>>()

        /** Only for a trip that the copy brings: what is hidden of one that was here is this phone's own. */
        fun hide(id: Long, cuts: List<TripCut>) {
            if (id in added) {
                if (!store.cuts.add(id, cuts)) lacking = true
            } else if (id !in here) {
                waiting += cuts.size * EACH - (hidden.put(id, cuts)?.size ?: 0) * EACH
                check(waiting <= mostWaiting)
            }
        }

        fun take(id: Long, note: TripNote) {
            if (id !in added && note.fits) wait(id, note) else if (!store.notes.write(id, note)) lacking = true
        }

        private fun wait(id: Long, note: TripNote) {
            waiting += sizeOf(note) - sizeOf(early.put(id, note))
            check(waiting <= mostWaiting)
        }

        private fun sizeOf(note: TripNote?) = if (note == null) 0 else note.content().length + EACH

        fun take(id: Long, bytes: () -> ByteArray) {
            val note = early.remove(id)
            val cuts = hidden.remove(id).orEmpty()
            waiting -= sizeOf(note) + cuts.size * EACH
            when (id) {
                in added -> Unit
                in here -> had++
                else -> put(id, bytes(), note, cuts)
            }
            done(added.size + had)
        }

        /** Holding the store for this one trip alone, and not while the copy is read: an erasing never has to wait for long. */
        private fun put(id: Long, bytes: ByteArray, note: TripNote?, cuts: List<TripCut>) = synchronized(store) {
            check(store.emptied == emptied)
            when {
                // Another copy read at the same time brought it.
                store.fileOf(id).exists() -> had++
                // What is hidden comes first: a trip is never here without it.
                store.cuts.add(id, cuts, ahead = true) && keep(id, bytes, note) -> added += id
                else -> {
                    store.cuts.erase(id)
                    lacking = true
                }
            }
        }
    }

    /** Keeps the trip whose file has these [bytes], with its [note]; false when it is none, or one that a later version wrote, or cannot be kept. The numbers at its top are not believed. */
    private fun keep(id: Long, bytes: ByteArray, note: TripNote?): Boolean {
        val records = (bytes.size - TripFormat.HEADER_BYTES) / TripFormat.RECORD_BYTES
        if (records <= 0 || TripFormat.isNewer(bytes)) return false
        val reading = TripReading(id, TripFormat.header(bytes)?.startOffsetMin, keepPoints = false)
        for (i in 0 until records) TripFormat.record(bytes, TripFormat.HEADER_BYTES + i * TripFormat.RECORD_BYTES)?.let(reading::add)
        val trip = reading.entry(store.offsetMin)
        return trip.totals.meters >= TripRules.LEAST_TRIP_M && put(trip, bytes, records * TripFormat.RECORD_BYTES, note)
    }

    /**
     * Writes the [trip], with the first [covered] bytes of the records in [bytes], and before it its [note]: REau may be ended between the two, and a note with no trip goes ([TripNotes]), while a trip that is here is given
     * its name by no other copy.
     */
    private fun put(trip: TripEntry, bytes: ByteArray, covered: Int, note: TripNote?): Boolean {
        val file = store.fileOf(trip.id)
        file.parentFile?.mkdirs()
        val done = (note == null || store.notes.write(trip.id, note, ahead = true)) && file.writeWhole {
            it.write(TripFormat.header(TripHeader(trip.startOffsetMin, trip.endOffsetMin, trip.totals, covered)))
            it.write(bytes, TripFormat.HEADER_BYTES, covered)
        }
        if (!done) store.notes.erase(trip.id)
        return done
    }

    companion object {
        /** The folder of REau's own part in the zip. */
        private const val OWN = "reau/"
        private const val TRIP = ".trip"
        private const val NOTE = ".note"

        /** From 1970 to the year 9999, in milliseconds: what can be shown as the start of a trip. */
        private val STARTS = 1..253_402_300_799_999

        /** The longest trip there may be ([TripRules.LONGEST_MS]) is of twelve megabytes. */
        private const val MOST_TRIP = 16 * 1024 * 1024

        /** What a note takes in memory besides its characters, in characters. */
        private const val EACH = 100
        private const val BUFFER = 16 * 1024

        /** The name for the file of a copy made on [day], "2026-12-28". */
        fun fileName(day: String): String = "REau_trips_$day.zip"

        /** All that is left of this, if it is no more than [most] bytes; what is more is of no copy, and ends the reading. */
        private fun InputStream.all(most: Int): ByteArray {
            val all = ByteArrayOutputStream()
            val some = ByteArray(BUFFER)
            while (true) {
                val size = read(some)
                if (size < 0) return all.toByteArray()
                all.write(some, 0, size)
                check(all.size() <= most)
            }
        }
    }
}
