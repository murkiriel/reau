package com.reau.app.trips

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File

/** One of the trips that another was made of: its start, which is its file's name, what that file had, to the last byte, and what the rider called it and wrote of it. */
internal class TripPiece(val id: Long, val file: ByteArray, val note: TripNote) {
    override fun toString(): String = "TripPiece"
}

/**
 * Where a trip that was made of others has its seams: the [pieces] as they were, the oldest first, and the [note] that it was given when they were joined, by which what the rider wrote since is told apart. It is kept
 * whole beside the trip's file ([TripSeams]), so that they come back exactly as they were.
 */
internal class TripSeam(val note: TripNote, val pieces: List<TripPiece>) {
    fun bytes(): ByteArray = ByteArrayOutputStream().also { out ->
        DataOutputStream(out).run {
            writeInt(MARK)
            text(note.content().toByteArray())
            writeInt(pieces.size)
            for (piece in pieces) {
                writeLong(piece.id)
                text(piece.note.content().toByteArray())
                text(piece.file)
            }
        }
    }.toByteArray()

    override fun toString(): String = "TripSeam"

    companion object {
        /** "RSEA", and the version of the format in its last byte. */
        private const val MARK = 0x52534501

        /** Every one of them has a way of its own, so there are never near this many. */
        private const val MOST_PIECES = 1_000

        /** The seam in [bytes], or null when they are none: a copy may be anybody's file. */
        fun of(bytes: ByteArray): TripSeam? = runCatching {
            val from = DataInputStream(ByteArrayInputStream(bytes))
            check(from.readInt() == MARK)
            val note = TripNote.read(from.text(TripNote.BYTES_KEPT).decodeToString())
            val count = from.readInt().also { check(it in 2..MOST_PIECES) }
            val pieces = List(count) {
                val id = from.readLong().also { check(it > 0) }
                val of = TripNote.read(from.text(TripNote.BYTES_KEPT).decodeToString())
                TripPiece(id, from.text(from.available()), of)
            }
            // The oldest first, or they are not the way they were joined.
            check(pieces.zipWithNext().all { (a, b) -> a.id < b.id })
            TripSeam(note, pieces)
        }.getOrNull()

        private fun DataOutputStream.text(bytes: ByteArray) {
            writeInt(bytes.size)
            write(bytes)
        }

        private fun DataInputStream.text(most: Int): ByteArray {
            val size = readInt()
            check(size in 0..minOf(most, available()))
            return ByteArray(size).also(::readFully)
        }
    }
}

/** The seams of the trips that were made of others, in [dir], each beside that of its trip. They have the way of those, so they go with it ([TripStore.erase]) and nothing of them goes to the log. */
internal class TripSeams(private val dir: File) {
    fun fileOf(id: Long): File = File(dir, "$id$EXTENSION")

    fun read(id: Long): TripSeam? = fileOf(id).takeIf { it.isFile }?.let { file -> runCatching { TripSeam.of(file.readBytes()) }.getOrNull() }

    /** Keeps the seam in [bytes] for the trip [id]; false when they are none, or could not be written. */
    fun write(id: Long, bytes: ByteArray): Boolean = TripSeam.of(bytes) != null && fileOf(id).writeWhole { it.write(bytes) }

    /** The first and the last point of each of the trips that the trip [id] was made of. */
    fun ends(id: Long): List<TripPoint> = read(id)?.pieces.orEmpty().flatMap { piece ->
        val bytes = piece.file
        val records = if (TripFormat.isNewer(bytes)) 0 else (bytes.size - TripFormat.HEADER_BYTES).coerceAtLeast(0) / TripFormat.RECORD_BYTES
        endsOf(records) { TripFormat.record(bytes, TripFormat.HEADER_BYTES + it * TripFormat.RECORD_BYTES) as? TripPoint }
    }

    /** True when the trip [id] has none any more, nor what was half written of one. */
    fun erase(id: Long): Boolean = listOf(fileOf(id), File(dir, "$id$EXTENSION.new")).map { it.vanish() }.all { it }

    fun eraseAll(): Boolean = files().map { it.vanish() }.all { it }

    fun bytes(): Long = files().sumOf { it.length() }

    private fun files(): List<File> = dir.listFiles { file -> EXTENSION in file.name }.orEmpty().toList()

    companion object {
        const val EXTENSION = ".seam"
    }
}

/** What the file in [bytes] of the trip [id] says; null when it is none, or one that a later version wrote. */
internal fun readingOf(id: Long, bytes: ByteArray): TripReading? {
    if (bytes.size < TripFormat.HEADER_BYTES || TripFormat.isNewer(bytes)) return null
    val reading = TripReading(id, TripFormat.header(bytes)?.startOffsetMin, keepPoints = true)
    for (i in 0 until (bytes.size - TripFormat.HEADER_BYTES) / TripFormat.RECORD_BYTES) {
        TripFormat.record(bytes, TripFormat.HEADER_BYTES + i * TripFormat.RECORD_BYTES)?.let(reading::add) ?: run { reading.damaged = true }
    }
    return reading
}

/** Some [points] in a row of a [trip], to be written [laterMs] later than its file has them. */
internal class TripPart(private val trip: TripReading, val points: List<TripPoint>, private val laterMs: Int = 0) {
    fun later(i: Int): TripPoint = points[i].copy(tMs = points[i].tMs + laterMs)

    /** How far ahead of UTC the phone's clock was at the point [i]. */
    fun offsetMin(i: Int): Int = trip.offsetAt(points[i].tMs.toLong()) ?: 0
}

/** The file of a trip that has all of the [parts], one after the other, as the recorder would have written it; null when it is too short for a trip, or one of them has no point. */
internal fun tripContent(parts: List<TripPart>): ByteArray? {
    if (parts.any { it.points.isEmpty() }) return null
    val sum = TripSum()
    val records = ByteArrayOutputStream()
    fun put(record: TripRecord) = records.write(TripFormat.record(record), 0, TripFormat.RECORD_BYTES)
    val start = parts.first().offsetMin(0)
    var offset = start
    put(TripOffset(0, start))
    for (part in parts) for (i in part.points.indices) {
        val point = part.later(i)
        val now = part.offsetMin(i)
        if (now != offset) put(TripOffset(point.tMs, now))
        offset = now
        sum.add(point)
        put(point)
    }
    val totals = sum.totals
    if (totals.meters < TripRules.LEAST_TRIP_M) return null
    return TripFormat.header(TripHeader(start, offset, totals, covered = records.size())) + records.toByteArray()
}

/** The trip made of the [pieces], from the start of the first; null when one of them cannot be read whole, or they make none. */
internal fun joinedContent(pieces: List<TripPiece>): ByteArray? {
    val start = pieces.first().id
    val parts = pieces.mapNotNull { piece ->
        val later = piece.id - start
        val reading = readingOf(piece.id, piece.file)?.takeIf { !it.damaged && it.points.isNotEmpty() && later in 0..TripRules.LONGEST_MS }
        reading?.let { TripPart(it, it.points, later.toInt()) }
    }
    if (parts.size < pieces.size) return null
    return tripContent(parts)
}

/**
 * The [pieces] of the trip [id] as they come back from its file, [now], which has all of them at its start; what the recorder wrote at its end since they were joined goes to the last one. Null when the file is not
 * the one that they make.
 */
internal fun piecesOf(id: Long, pieces: List<TripPiece>, now: ByteArray): List<TripPiece>? {
    val header = TripFormat.HEADER_BYTES
    val joined = joinedContent(pieces)?.takeIf { pieces.first().id == id && now.size >= it.size }
        ?.takeIf { it.copyOfRange(header, it.size).contentEquals(now.copyOfRange(header, it.size)) }
    return joined?.let { withAdded(id, pieces, now.copyOfRange(it.size, now.size)) }
}

/** The [pieces] of the trip [id] with what its file has after what they make, in [more], at the end of the last one. A record cut short is left out. */
private fun withAdded(id: Long, pieces: List<TripPiece>, more: ByteArray): List<TripPiece>? {
    if (more.size < TripFormat.RECORD_BYTES) return pieces
    val last = pieces.last()
    return extended(last, more, (last.id - id).toInt())?.let { pieces.dropLast(1) + TripPiece(last.id, it, last.note) }
}

/** The record [earlierMs] before what it says. */
private fun TripRecord.earlier(earlierMs: Int): TripRecord = when (this) {
    is TripPoint -> copy(tMs = tMs - earlierMs)
    is TripOffset -> copy(tMs = tMs - earlierMs)
}

/** The file of the [piece] with the records in [more] after its own, their times [earlierMs] before what they say; null when one of them is not whole. */
private fun extended(piece: TripPiece, more: ByteArray, earlierMs: Int): ByteArray? {
    val own = (piece.file.size - TripFormat.HEADER_BYTES) / TripFormat.RECORD_BYTES * TripFormat.RECORD_BYTES
    val added = List(more.size / TripFormat.RECORD_BYTES) { TripFormat.record(more, it * TripFormat.RECORD_BYTES)?.earlier(earlierMs) }
    val records = ByteArrayOutputStream().apply {
        write(piece.file, TripFormat.HEADER_BYTES, own)
        for (record in added.filterNotNull()) write(TripFormat.record(record), 0, TripFormat.RECORD_BYTES)
    }.toByteArray()
    val reading = readingOf(piece.id, TripFormat.header(TripHeader(0)) + records).takeIf { null !in added }
    val start = TripFormat.header(piece.file)?.startOffsetMin ?: reading?.offsetAt(0)
    if (reading == null || start == null) return null
    val end = reading.offsetAt(Int.MAX_VALUE.toLong()) ?: start
    return TripFormat.header(TripHeader(start, end, reading.sum.totals, records.size)) + records
}
