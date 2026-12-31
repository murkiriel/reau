package com.reau.app.trips

/** What the rider may have done to trips that are over, besides erasing them. */
internal sealed interface TripEdit {
    /** The trips [first] and [second], the one after the other, become one, from the start of the first. */
    class Join(val first: Long, val second: Long) : TripEdit

    /**
     * The trip [id], which was made of others, gives them back: the two of them, or, of more, the first one ([fromStart]) or the last, and the rest stays one. [stays] is the trip that the page shows next.
     */
    class Separate(val id: Long, val fromStart: Boolean, val stays: Long = id) : TripEdit
}

/**
 * Makes two trips one, and separates them again. Each point keeps its time, its place and its speed, and the numbers are worked out from the points by the rules they are recorded with ([TripSum]): two trips made one are what
 * they would have been had the stop between them been a short one. What each one had is kept beside the one they become ([TripSeam]), so that separated they are the very same files. The files change all at once
 * ([TripJournal]): REau ended in the middle, or a full disk, loses nothing and leaves no way twice. [held] is the one that the recorder may still write to ([TripStatus.held]): it is not touched.
 */
internal class TripEditor(private val store: TripStore, private val held: Long?) {
    /** True when it was done; if not, the trips are as they were. Nothing else is done to them meanwhile. */
    fun edit(what: TripEdit): Boolean = synchronized(store) {
        store.journal.finish()
        store.edits += 1
        when (what) {
            is TripEdit.Join -> join(what.first, what.second)
            is TripEdit.Separate -> separate(what.id, what.fromStart)
        }
    }

    /** The trips that the trip [id] can be separated into, as they would come back, the oldest first; none when it was not made of others, or cannot be read whole. */
    fun pieces(id: Long): List<TripEntry> = synchronized(store) {
        val pieces = originals(id).pieces.takeIf { it.size > 1 }.orEmpty()
        pieces.mapNotNull { piece -> readingOf(piece.id, piece.file)?.entry(store.offsetMin)?.copy(note = piece.note) }
    }

    private fun join(first: Long, second: Long): Boolean {
        val a = whole(first)
        val b = whole(second)
        val near = canJoin(store.entry(first), store.entry(second))
        val joined = if (a == null || b == null || !near) null else tripContent(listOf(TripPart(a, a.points), TripPart(b, b.points, (second - first).toInt())))
        val note = TripNote.both(store.notes.of(first), store.notes.of(second))
        if (joined == null || !note.fits) return false
        // What was hidden of either stays hidden in the one they become, also where they meet.
        val cuts = (store.cuts.of(first) + store.cuts.of(second)).distinct()
        val seam = TripSeam(note, originals(first).pieces + originals(second).pieces)
        return store.journal.apply(files(first, joined, note, cuts, seam) + files(second, null, TripNote(), emptyList(), null))
    }

    private fun separate(id: Long, fromStart: Boolean): Boolean {
        val change = if (id == held) null else separated(id, originals(id), fromStart)
        return change != null && store.journal.apply(change)
    }

    /** What the files are to have once the trip [id] is separated; null when it cannot be. */
    private fun separated(id: Long, originals: Originals, fromStart: Boolean): Map<String, ByteArray?>? {
        if (originals.pieces.size < 2) return null
        val pieces = originals.pieces
        val cut = if (fromStart) 1 else pieces.size - 1
        val groups = listOf(pieces.subList(0, cut), pieces.subList(cut, pieces.size))
        val contents = groups.map { if (it.size == 1) it.single().file else joinedContent(it) }
        // Another trip that began at that very moment, as one brought back from a copy, is not written over.
        if (groups.map { it.first() }.any { it.id != id && isAnother(it) } || null in contents) return null
        val hidden = store.cuts.of(id)
        val change = LinkedHashMap<String, ByteArray?>()
        for ((i, group) in groups.withIndex()) {
            // What was written of the one they were stays as it was written, with the group of the first; any other is called as its own trips were.
            val written = originals.written?.takeIf { i == 0 }
            val note = written ?: group.map { it.note }.reduce { all, next -> TripNote.both(all, next) }
            val seam = if (group.size == 1) null else TripSeam(note, group)
            // Where in doubt, hidden stays hidden: in each of them.
            change += files(group.first().id, contents[i], note, hidden, seam)
        }
        return change
    }

    private fun isAnother(piece: TripPiece): Boolean = store.fileOf(piece.id).let { it.exists() && !(it.isFile && it.readBytes().contentEquals(piece.file)) }

    /** The [pieces] that a trip comes apart into, and what the rider has [written] of it since they were joined, when that is not what it was given then. */
    private class Originals(val pieces: List<TripPiece>, val written: TripNote? = null)

    /** The trips that the trip [id] is made of, or itself alone; none when it cannot be read whole. What the rider wrote of it since they were joined is not lost: it stays with the first. */
    private fun originals(id: Long): Originals {
        val file = store.fileOf(id)
        val now = file.takeIf { it.isFile && store.read(id, keepPoints = false)?.damaged == false }?.readBytes() ?: return Originals(emptyList())
        val note = store.notes.of(id) ?: TripNote()
        val seam = store.seams.read(id)
        val pieces = seam?.let { piecesOf(id, it.pieces, now) }
        return when {
            pieces == null -> Originals(listOf(TripPiece(id, now, note)))
            note == seam.note -> Originals(pieces)
            else -> Originals(listOf(TripPiece(id, pieces.first().file, note)) + pieces.drop(1), note)
        }
    }

    /** What the files of the trip [id] are to have. */
    private fun files(id: Long, content: ByteArray?, note: TripNote, cuts: List<TripCut>, seam: TripSeam?): Map<String, ByteArray?> = linkedMapOf(
        store.fileOf(id).name to content,
        "$id${TripNotes.EXTENSION}" to note.takeUnless { it.isEmpty }?.content()?.toByteArray(),
        "$id${TripCuts.EXTENSION}" to cuts.takeIf { it.isNotEmpty() }?.joinToString("\n") { it.line() }?.toByteArray(),
        store.seams.fileOf(id).name to seam?.bytes(),
    )

    /** The trip [id], if all that its file has was read, and nobody else writes to it. */
    private fun whole(id: Long): TripReading? = if (id == held) null else store.read(id)?.takeIf { !it.damaged && it.offsetAt(0) != null }

    companion object {
        /** The longest time between two trips that can be made one. With a night between them they are two days of a journey, and go out together as they are ([TripExport]). */
        const val MOST_BETWEEN_MS = 12 * 3_600_000L

        /** Whether [second] can go on in the [first], which ended before it. */
        fun canJoin(first: TripEntry?, second: TripEntry?): Boolean = when {
            first == null || second == null || !first.readable || !second.readable -> false
            else -> second.id - first.endMs in 0..MOST_BETWEEN_MS && second.endMs - first.id <= TripRules.LONGEST_MS
        }

        /** The ones that [trip] can be made one with among [trips], the newest first: not when it is the one [held], nor with that one. */
        fun beside(trip: TripEntry, trips: List<TripEntry>, held: Long?): TripsBeside {
            val before = trips.firstOrNull { it.id < trip.id }?.takeIf { canJoin(it, trip) }
            val after = trips.lastOrNull { it.id > trip.id }?.takeIf { canJoin(trip, it) }
            fun isFree(other: TripEntry) = held != other.id && held != trip.id
            return TripsBeside(before?.takeIf(::isFree), after?.takeIf(::isFree), waits = listOfNotNull(before, after).any { !isFree(it) })
        }
    }
}

/** The trips that one can be made one with, the one right [before] it and the one right [after] it, each null when it cannot. [waits]: it could be with one more, were the recorder done with the two. */
internal class TripsBeside(val before: TripEntry? = null, val after: TripEntry? = null, val waits: Boolean = false)
