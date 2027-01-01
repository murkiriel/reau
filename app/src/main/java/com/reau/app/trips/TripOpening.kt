package com.reau.app.trips

import java.io.CharConversionException
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.nio.charset.CharacterCodingException

/** Why a file that was opened has no trip to show. */
internal enum class TripRefusal { NOT_GPX, BROKEN, TOO_LARGE, POINTS_ONLY, NO_PATH, SHORT, UNREADABLE }

/**
 * One trip of a file that was opened, not kept: its [records] as a trip's file has them after its header, the line it would have in the list ([entry], its id the hour it began or, untimed, one of when it was opened)
 * and its drawing. Nothing of it is in any text.
 */
internal class TripOffer(
    val records: ByteArray, val entry: TripEntry, val shape: TripShape?,
    /** The waypoints of the file that are nearer to this trip than to any other of it. */
    val pins: List<TripPin> = emptyList(),
) {
    /** The records taken in, with their points: made again at each call, so that a file with many trips does not hold them all. */
    fun reading(): TripReading = readingIn(entry.id, ByteArray(TripFormat.HEADER_BYTES) + records, keepPoints = true)

    override fun toString(): String = "TripOffer"
}

/** What came of opening a file: its trips, [incomplete] when not all of it could be read, or why there are none ([refused]). */
internal class TripOpened(val offers: List<TripOffer>, val incomplete: Boolean = false, val refused: TripRefusal? = null)

/** How much of a file that is opened is read, and how many trips it may have: less than a copy ([TripCopy]), since all of them are held while the rider looks. */
internal const val MOST_OPENED_CHARS = 64L shl 20
internal const val MOST_OPENED_TRACKS = 200

/** And how many records all of them may have together, held while the rider looks: 14 MB of them, near two hundred hours at a point a second, which is what a file within [MOST_OPENED_CHARS] has. A route of far places makes many of a small file. */
internal const val MOST_OPENED_RECORDS = 700_000

/**
 * Reads a file that the rider opened or handed over, which may be anything, and keeps nothing. The reader is [TripGpxReader]'s: it refuses what is no GPX at its first element, and counts as it reads. [open] gives
 * its text; [offsetMin] is the phone's offset from UTC at a time, [nowMs] the time now, and [alive] throws once nobody waits for it.
 */
internal fun openGpx(
    open: () -> InputStream?, offsetMin: (Long) -> Int, nowMs: Long, geoid: TripGeoid = TripGeoid.phone, alive: () -> Unit = {},
): TripOpened {
    val from = runCatching { open() }.getOrNull() ?: return TripOpened(emptyList(), refused = TripRefusal.UNREADABLE)
    val offers = ArrayList<TripOffer>()
    var tracks = 0
    val most = TripGpxReader.Most(chars = MOST_OPENED_CHARS, all = MOST_OPENED_CHARS, tracks = MOST_OPENED_TRACKS, records = MOST_OPENED_RECORDS)
    val reader = TripGpxReader(offsetMin, geoid, most, takeUntimed = true) { track ->
        alive()
        tracks++
        offerOf(track, nowMs + offers.size, offsetMin)?.let { offers += it }
    }
    val read = runCatching { Watched(from, alive).use { reader.read(it) } }
    val failure = read.exceptionOrNull()
    val refused = when {
        failure != null -> refusalOf(failure, reader.sawGpx, offers.isEmpty())
        offers.isNotEmpty() -> null
        tracks > 0 -> TripRefusal.SHORT
        read.getOrNull()?.loose == true -> TripRefusal.POINTS_ONLY
        else -> TripRefusal.NO_PATH
    }
    if (refused != null) return TripOpened(emptyList(), refused = refused)
    return TripOpened(withPins(offers, reader.pinsRead, alive), incomplete = failure != null || read.getOrNull()?.lacking == true)
}

/** Each of [offers] with its waypoints among [pins]. */
private fun withPins(offers: List<TripOffer>, pins: List<TripPin>, alive: () -> Unit): List<TripOffer> {
    if (pins.isEmpty()) return offers
    // With one trip alone its path is not looked at.
    // Of each only the points that are looked at are held: all of them, of many trips, would not fit in the memory.
    val paths = offers.map { offer -> if (offers.size == 1) emptyList() else offer.reading().points.lookedAmong(offers.size).also { alive() } }
    return offers.zip(pinsByPath(pins, paths)) { offer, its -> TripOffer(offer.records, offer.entry, offer.shape, its) }
}

/** Null when what was read before the failure can be shown, incomplete. */
private fun refusalOf(failure: Throwable, sawGpx: Boolean, nothing: Boolean): TripRefusal? = when {
    // The file could not be had; text that is not in its encoding is the file's own fault.
    failure is IOException && failure !is CharacterCodingException && failure !is CharConversionException -> TripRefusal.UNREADABLE
    failure is SecurityException -> TripRefusal.UNREADABLE
    !sawGpx -> TripRefusal.NOT_GPX
    failure is TripsTooMuch || failure is OutOfMemoryError -> TripRefusal.TOO_LARGE
    nothing -> TripRefusal.BROKEN
    else -> null
}

/** The [track] as it is offered, or null when it is too short to be a trip. An untimed one gets the hour it was opened ([atMs]) and the phone's clock of then. */
private fun offerOf(track: TripGpxTrack, atMs: Long, offsetMin: (Long) -> Int): TripOffer? {
    val id = if (track.untimed) atMs else track.startMs
    if (id <= 0) return null
    val records = if (track.untimed) TripFormat.record(TripOffset(0, offsetMin(id))) + track.records else track.records
    val reading = readingIn(id, ByteArray(TripFormat.HEADER_BYTES) + records, keepPoints = true)
    val note = TripNote.of(TripNote.cut(track.name, TripNote.NAME_MOST), "")
    val entry = reading.entry(offsetMin).copy(note = note, received = true, untimed = track.untimed)
    return if (entry.totals.meters < TripRules.LEAST_TRIP_M) null else TripOffer(records, entry, TripShape.of(reading.points))
}

/** Asks [alive] as the file is read, so that a slow one is let go of. */
private class Watched(from: InputStream, private val alive: () -> Unit) : FilterInputStream(from) {
    override fun read(): Int = super.read().also { alive() }

    override fun read(into: ByteArray, at: Int, size: Int): Int = super.read(into, at, size).also { alive() }
}
