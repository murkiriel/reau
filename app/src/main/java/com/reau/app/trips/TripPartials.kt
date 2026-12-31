package com.reau.app.trips

import java.io.File

/**
 * Beside a trip that came from a GPX file, in [dir]: the name and note it came with. Such a trip may be no more than a part of the ride, as a shared file has, so a copy that has the whole one takes its place
 * ([TripCopy]), and what the rider wrote since is told from what came with it. A trip recorded on this phone has none, and is never replaced.
 */
internal class TripPartials(private val dir: File) {
    fun of(id: Long): TripNote? = fileOf(id).takeIf { it.isFile }?.let { runCatching { TripNote.read(it.readText()) }.getOrNull() }

    /** Marks the trip [id] as one that came with [note]; false when it could not be written. */
    fun mark(id: Long, note: TripNote): Boolean {
        dir.mkdirs()
        return fileOf(id).writeWhole { it.write(note.content().toByteArray()) }
    }

    fun erase(id: Long): Boolean = fileOf(id).vanish()

    /** All of them; true when none is left. */
    fun eraseAll(): Boolean = files().map { it.vanish() }.all { it }

    fun bytes(): Long = files().sumOf { it.length() }

    /**
     * The note of a trip that takes the place of [parts]: the name and the note that the rider wrote on them since they came, kept in [notes], and the [copy]'s where nothing was written. What both have written of
     * the ride is kept, the rider's first.
     */
    fun merged(copy: TripNote?, parts: List<Long>, notes: TripNotes): TripNote? {
        if (parts.isEmpty()) return copy
        val written = parts.mapNotNull { id -> notes.of(id)?.let { it to (of(id) ?: TripNote()) } }
        val name = written.firstOrNull { (now, came) -> now.name.isNotEmpty() && now.name != came.name }?.first?.name
            ?: copy?.name?.takeIf { it.isNotEmpty() }
            ?: written.firstOrNull { it.first.name.isNotEmpty() }?.first?.name.orEmpty()
        val texts = written.filter { (now, came) -> now.text != came.text }.map { it.first.text } + listOfNotNull(copy?.text)
        val whole = TripNote(name, texts.filter { it.isNotEmpty() }.distinct().joinToString("\n"))
        return whole.takeIf { it.fits } ?: TripNote(name, texts.first())
    }

    private fun fileOf(id: Long) = File(dir, "$id$EXTENSION")

    private fun files(): List<File> = dir.listFiles { file -> EXTENSION in file.name }.orEmpty().toList()

    companion object {
        const val EXTENSION = ".from"
    }
}

/** What the records in the bytes of a trip's file [bytes] say of the trip that began at [id]; the numbers at its top are not believed. */
internal fun readingIn(id: Long, bytes: ByteArray): TripReading {
    val reading = TripReading(id, TripFormat.header(bytes)?.startOffsetMin, keepPoints = false)
    for (i in 0 until (bytes.size - TripFormat.HEADER_BYTES) / TripFormat.RECORD_BYTES) {
        TripFormat.record(bytes, TripFormat.HEADER_BYTES + i * TripFormat.RECORD_BYTES)?.let(reading::add)
    }
    return reading
}

/** The clocks of two files of one ride may differ by this. */
private const val SAME_MOMENT_MS = 1_000

/** Which of the trips that came from a GPX file ([marked]) are parts of the ride from [id] to [endMs]. */
internal fun partsOf(id: Long, endMs: Long, marked: List<TripEntry>): List<Long> =
    marked.filter { it.id == id || it.id >= id - SAME_MOMENT_MS && it.endMs <= endMs + SAME_MOMENT_MS }.map { it.id }
