package com.reau.app.trips

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** What came of a copy ([TripCopy.read]): how many trips are here because of it, how many of its trips were here already, and whether some of it could not be read, or kept. */
internal class TripsBack(val added: Int, val had: Int, val lacking: Boolean)

/**
 * All the trips of [store] in one file for the rider to keep, and back from it, since a new phone and an REau installed again have none: a zip with the file of each trip and, beside it, that of its name and note, as
 * they are here. What is brought back may be anybody's file: of it only what reads as a trip is kept, in a file named here and with its numbers worked out from its points; and no trip that is here is touched. [goOn]
 * is called before each trip, and throws when there is no room for more, or when nobody waits for it.
 */
internal class TripCopy(private val store: TripStore, private val goOn: () -> Unit = {}) {
    /** Writes all the trips to [out], and is done with it; how many they are. */
    fun write(out: OutputStream): Int {
        val trips = store.entries()
        ZipOutputStream(out).use { zip ->
            for (trip in trips) {
                goOn()
                // Before its trip, so that a copy that ends in the middle has no trip whose name is lacking.
                if (!trip.note.isEmpty) {
                    zip.putNextEntry(ZipEntry("${trip.id}$NOTE"))
                    zip.write(trip.note.content().toByteArray())
                }
                zip.putNextEntry(ZipEntry("${trip.id}$TRIP"))
                store.fileOf(trip.id).inputStream().use { it.copyTo(zip) }
            }
        }
        return trips.size
    }

    /** Keeps the trips of [from] that are not here yet, with their names and notes. One copy at a time, or two could be at the same file. */
    fun read(from: InputStream): TripsBack = synchronized(one) {
        val got = Bringing()
        val whole = runCatching {
            val zip = ZipInputStream(from)
            for (entry in generateSequence { zip.nextEntry }) {
                goOn()
                val name = entry.name.substringAfterLast('/')
                val id = name.substringBefore('.').toLongOrNull()?.takeIf { it in STARTS }
                when {
                    id == null -> Unit
                    name == "$id$NOTE" -> got.take(id, TripNote.read(zip.all(TripNote.BYTES_KEPT).decodeToString()))
                    name == "$id$TRIP" -> got.take(id) { zip.all(MOST_TRIP) }
                }
            }
        }.isSuccess
        TripsBack(got.added.size, got.had, got.lacking || !whole)
    }

    /** What came of the copy until now. */
    private inner class Bringing {
        val added = HashSet<Long>()
        var had = 0
            private set
        var lacking = false
            private set

        /** The notes whose trips have not come yet. */
        private val early = HashMap<Long, TripNote>()

        fun take(id: Long, note: TripNote) {
            if (id !in added && note.fits) early[id] = note else if (!store.notes.write(id, note)) lacking = true
        }

        fun take(id: Long, bytes: () -> ByteArray) {
            val note = early.remove(id)
            when {
                id in added -> Unit
                store.fileOf(id).exists() -> had++
                keep(id, bytes(), note) -> added += id
                else -> lacking = true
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
        private const val TRIP = ".trip"
        private const val NOTE = ".note"

        /** From 1970 to the year 9999, in milliseconds: what can be shown as the start of a trip. */
        private val STARTS = 1..253_402_300_799_999

        /** The longest trip there may be ([TripRules.LONGEST_MS]) is of twelve megabytes. */
        private const val MOST_TRIP = 16 * 1024 * 1024
        private const val BUFFER = 16 * 1024
        private val one = Any()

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
