package com.reau.app.trips

import java.io.File
import java.io.OutputStream

/**
 * The names and the notes of the trips, in [dir]: each in a small text file beside that of its trip, so that the recorder never waits for them and no failure of one harms the other. Nobody else writes them, so they
 * are read once. [isTrip]: whether there is a trip that began then. [hold] does a writing with the trips held, and not at all while a change to their files is left to be done ([TripJournal]).
 */
internal class TripNotes(private val dir: File, private val hold: (() -> Boolean) -> Boolean = { it() }, private val isTrip: (Long) -> Boolean) {
    private var kept: HashMap<Long, TripNote>? = null

    @Synchronized
    fun of(id: Long): TripNote? = read()[id]

    /** As [of], reading the note of this one alone when the others have not been read. */
    @Synchronized
    fun peek(id: Long): TripNote? = kept?.let { it[id] } ?: runCatching { TripNote.read(fileOf(id).readText()) }.getOrNull()

    /**
     * Keeps [note] for the trip [id]; an empty one takes away the one it had. False when it could not be done, or is too long to be ([TripNote.fits]), and then the trip has what it had. [ahead]: the trip is not here yet,
     * and comes right after its note.
     */
    fun write(id: Long, note: TripNote, ahead: Boolean = false): Boolean = hold {
        synchronized(this) {
            when {
                !(ahead || isTrip(id)) || !note.fits -> false
                note.isEmpty -> erase(id)
                else -> {
                    // Before the file is there: the first reading takes away the notes that have no trip.
                    val all = read()
                    val done = fileOf(id).writeWhole { it.write(note.content().toByteArray()) }
                    if (done) all[id] = note
                    done
                }
            }
        }
    }

    /** True when the trip [id] has none any more. */
    @Synchronized
    fun erase(id: Long): Boolean {
        read().remove(id)
        return fileOf(id).vanish()
    }

    /** The files may be others now ([TripJournal]): they are read again when next asked for. */
    @Synchronized
    fun forget() {
        kept = null
    }

    /** All of them, those of trips that are gone too; true when none is left. */
    @Synchronized
    fun eraseAll(): Boolean {
        kept = HashMap()
        return files().map { it.vanish() }.all { it }
    }

    fun bytes(): Long = files().sumOf { it.length() }

    private fun fileOf(id: Long) = File(dir, "$id$EXTENSION")

    private fun files(): List<File> =
        dir.listFiles { file -> file.name.endsWith(EXTENSION) || file.name.endsWith(NEW) && OTHERS.none { it in file.name } }.orEmpty().toList()

    /** The first time, what an end of the app in the middle of something left behind goes: a note whose trip was erased, and a file that was not written whole. */
    private fun read(): HashMap<Long, TripNote> = kept ?: HashMap<Long, TripNote>().also { all ->
        for (file in files()) {
            val id = file.name.removeSuffix(EXTENSION).toLongOrNull()
            // An error is said nowhere: the file's name, which is when the trip began, is in its message.
            if (id == null || !isTrip(id)) file.delete() else runCatching { all[id] = TripNote.read(file.readText()) }
        }
        kept = all
    }

    companion object {
        const val EXTENSION = ".note"

        /** What is half written of these is not this class's to take away. */
        private val OTHERS =
            listOf(TripCuts.EXTENSION, TripSeams.EXTENSION, TripPartials.EXTENSION, TripPins.EXTENSION, TripBikes.EXTENSION, TripJournal.NAME) +
                TripOrigins.MARKS
    }
}

/** What a file is called until it is whole. */
private const val NEW = ".new"

/** Deletes this file; true when it is not there any more, also when it was not before. */
internal fun File.vanish(): Boolean = delete() || !exists()

/** Has [write] fill a new file, which takes the place of this one only when it is whole and on the disk: whatever goes wrong before that leaves this one as it was. False when it did not go. */
internal fun File.writeWhole(write: (OutputStream) -> Unit): Boolean {
    val new = File(parentFile, name + NEW)
    val whole = runCatching {
        new.outputStream().use { out ->
            out.buffered().apply(write).flush()
            out.fd.sync()
        }
    }.isSuccess && new.renameTo(this)
    if (!whole) new.delete()
    return whole
}
