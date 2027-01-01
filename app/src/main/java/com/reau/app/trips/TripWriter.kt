package com.reau.app.trips

import java.io.ByteArrayOutputStream
import java.io.RandomAccessFile

/** The two clocks of a trip, and the phone's offset from UTC. */
internal interface TripClock {
    /** Milliseconds since the phone started, the clock of [TripFix.atMs]. */
    fun sinceStartMs(): Long

    /** The time of day, in milliseconds since 1970. */
    fun wallMs(): Long

    /** The minutes ahead of UTC at [wallMs], where the phone is. */
    fun offsetMin(wallMs: Long): Int
}

/**
 * Writes the trips to their files, each point once and at the end ([TripFormat]). The points wait in the memory for [flush]. Any call may throw an IOException (a full disk), and then [abandon] is the way
 * out: what is in the file is read all the same, and the trip goes on in it if the bike moves in time. Only the recorder's thread uses it.
 */
internal class TripWriter(private val store: TripStore, private val clock: TripClock) : TripBook {
    /** The trip whose file is open. [startMs] is its start on the clock since the phone started, which its points count from. */
    private class Open(val id: Long, val startMs: Long, val startOffsetMin: Int, val sum: TripSum, val file: RandomAccessFile) {
        var offsetMin = startOffsetMin
    }

    /** A trip with its file closed that may still go on. */
    private class Earlier(val id: Long, val startMs: Long)

    private var open: Open? = null
    private var earlier: Earlier? = null
    private val pending = ByteArrayOutputStream()

    /** The trip being written, or null. */
    val current: Long? get() = open?.id

    /** The trip being written or, with none, the last one that was, which goes on in its file if the bike moves in time ([TripBoundary.mayGoOn]). */
    val latest: Long? get() = open?.id ?: earlier?.id

    /** The time of day of 0 of the clock of [TripFix.atMs], on the timeline of [latest], which holds also when the time of day is set in the middle of it; null with no such trip. */
    val zeroMs: Long? get() = open?.let { it.id - it.startMs } ?: earlier?.let { it.id - it.startMs }

    /**
     * Tells [boundary] of the last trip there was, so that it goes on if the bike moves before a pause is over (REau turned off and on again, or ended by the phone). How long ago it ended comes from the time of
     * day, since the other clock starts again with the phone.
     */
    fun resume(boundary: TripBoundary) {
        // With a join or a separation left to be done no trip goes on: done later, it would be written over what was added to the trip.
        if (!synchronized(store) { store.journal.finish() }) return
        // One from ahead of now was written while the time of day was wrong: it is not the last one, and would keep every one after it from going on.
        val id = store.ownIds().firstOrNull { it <= clock.wallMs() + CLOCK_SET_MS }
        val last = id?.let(store::entry)?.takeIf { it.readable } ?: return
        val sinceEnd = clock.wallMs() - last.endMs
        if (sinceEnd !in -CLOCK_SET_MS..TripRules.PAUSE_MS) return
        // The network may have set the time of day back by some seconds since; the points still never go back.
        val endedMs = clock.sinceStartMs() - sinceEnd.coerceAtLeast(0)
        val startMs = endedMs - last.totals.totalMs
        earlier = Earlier(last.id, startMs)
        boundary.resume(startMs, endedMs)
    }

    /**
     * Puts the totals at the top of the files that do not have them (the phone ended the app in the middle of a trip, or the rules changed), and takes away the ones too short to be a trip. A file that fails stays
     * as it is, for the next time: it holds nothing back, since the list reads the points of the ones with no totals.
     */
    fun settle() {
        val kept = earlier
        for (id in store.ids().filter { it != kept?.id && !store.isSettled(it) }) {
            // Holding the store, since the rider may be cutting or joining this one.
            synchronized(store) {
                // A damaged one stays as it is: what it lacks may be of the rider's.
                if (store.read(id, keepPoints = false)?.damaged == false) {
                    runCatching {
                        reopen(Earlier(id, 0))
                        finish()
                    }.onFailure { abandon() }
                }
            }
        }
        earlier = kept
        // And the short ones that stayed for a mark that is gone.
        store.eraseLeftovers(clock.wallMs())
    }

    override fun begin(atMs: Long) {
        finish()
        start(atMs)
    }

    override fun add(mark: TripMark) {
        val trip = open ?: earlier?.let(::reopen) ?: if (mark.kind == TripKind.STOP) return else start(mark.fix.atMs)
        val point = TripPoint.of(mark, trip.startMs)
        val offset = clock.offsetMin(trip.id + point.tMs)
        if (offset != trip.offsetMin) pending.put(TripOffset(point.tMs, offset))
        trip.offsetMin = offset
        trip.sum.add(point)
        pending.put(point)
    }

    /** Writes the points that wait; [toDisk] too, which takes longer. True when there were any. */
    fun flush(toDisk: Boolean = false): Boolean {
        val trip = open ?: return false
        val any = pending.size() > 0
        if (any) {
            trip.file.seek(trip.file.length())
            trip.file.write(pending.toByteArray())
            pending.reset()
        }
        if (toDisk) trip.file.fd.sync()
        return any
    }

    /** The trip is over, for now at least: its totals go to the top of its file, which is closed. One too short to be a trip leaves nothing, unless the rider marked a place on it. */
    fun finish() {
        val trip = open ?: return
        flush()
        val totals = trip.sum.totals
        val short = !store.isKept(trip.id, totals.meters)
        if (!short) {
            trip.file.seek(0)
            trip.file.write(TripFormat.header(TripHeader(trip.startOffsetMin, trip.offsetMin, totals, TripStore.recordBytes(store.fileOf(trip.id)))))
            trip.file.fd.sync()
        }
        abandon()
        if (!short) return
        store.erase(trip.id)
        earlier = null
    }

    /** Lets go of the file as it is, writing nothing more. */
    fun abandon() {
        val trip = open ?: return
        runCatching { trip.file.close() }
        earlier = Earlier(trip.id, trip.startMs)
        open = null
        pending.reset()
    }

    /** Lets go of the last trip for good: the rider erased it. */
    fun forget() {
        abandon()
        earlier = null
    }

    private fun start(atMs: Long): Open {
        earlier = null
        val wallMs = clock.wallMs() - (clock.sinceStartMs() - atMs)
        // The clock may have been set back to a time that already has a trip: its file is never written over.
        val id = generateSequence(wallMs.coerceAtLeast(1)) { it + 1 }.first { !store.fileOf(it).exists() }
        val offset = clock.offsetMin(id)
        // What an erasing that failed may have left of another trip of this start is not this one's.
        store.bikes.erase(id)
        store.fileOf(id).parentFile?.mkdirs()
        val trip = Open(id, atMs, offset, TripSum(), RandomAccessFile(store.fileOf(id), "rw"))
        open = trip
        trip.file.write(TripFormat.header(TripHeader(offset)))
        pending.put(TripOffset(0, offset))
        return trip
    }

    private fun reopen(earlier: Earlier): Open? {
        val reading = store.read(earlier.id, keepPoints = false) ?: return null
        val entry = reading.entry(clock::offsetMin)
        val file = store.fileOf(entry.id)
        val whole = TripStore.recordBytes(file)
        val trip = Open(entry.id, earlier.startMs, entry.startOffsetMin, reading.sum, RandomAccessFile(file, "rw"))
        trip.offsetMin = entry.endOffsetMin
        open = trip
        // A record cut short goes, or the ones after it would not be found.
        trip.file.setLength(TripFormat.HEADER_BYTES.toLong() + whole)
        trip.file.write(TripFormat.header(TripHeader(entry.startOffsetMin)))
        return trip
    }

    private companion object {
        const val CLOCK_SET_MS = 60_000L

        fun ByteArrayOutputStream.put(record: TripRecord) = write(TripFormat.record(record), 0, TripFormat.RECORD_BYTES)
    }
}
