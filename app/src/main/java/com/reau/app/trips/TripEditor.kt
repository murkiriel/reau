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
        // A trip received from someone else is made one with none: its way would count as the rider's.
        val ids = when (what) {
            is TripEdit.Join -> listOf(what.first, what.second)
            is TripEdit.Separate -> listOf(what.id)
        }
        if (ids.any(store.origins::isReceived)) return@synchronized false
        store.edits += 1
        // With something left to be done, what is done now would be undone by it.
        store.journal.finish() && when (what) {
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
        val one = originals(first).pieces
        val other = originals(second).pieces
        val seam = TripSeam(note, one + other)
        val bikes = store.bikes
        val label = TripLabel(bikes.of(first) ?: bikes.of(second), bikes.ofPieces(first, one) + bikes.ofPieces(second, other))
        val change = files(first, joined, note, cuts, seam) + files(second, null, TripNote(), emptyList(), null)
        return store.journal.apply(change + bikeChange(first, label) + bikeChange(second, null))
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
            val first = group.first().id
            // What was written anew of the one they were stays with the group of the first; the rest of it, and all of any other, is as its own trips had it.
            val named = group.map { it.note }.reduce { all, next -> TripNote.both(all, next) }
            val own = if (i == 0) originals.written.over(named) else named
            // One that is there already, as brought back from a copy, keeps what it has: its name, with what this one would get, and all that it hides.
            val there = first != id && store.fileOf(first).isFile
            val had = store.notes.of(first).takeIf { there }
            val note = if (had == null) own else TripNote.both(had, own).takeIf { it.fits } ?: had
            val seam = if (group.size > 1) TripSeam(note, group) else store.seams.read(first).takeIf { there }
            // Where in doubt, hidden stays hidden: in each of them.
            change += files(first, contents[i], note, (store.cuts.of(first) + hidden).distinct(), seam)
            if (!there) {
                val bikes = store.bikes.ofPieces(id, group)
                change += bikeChange(first, TripLabel(bikes.values.firstNotNullOfOrNull { it }, bikes.takeIf { group.size > 1 }.orEmpty()))
            }
        }
        return change
    }

    private fun isAnother(piece: TripPiece): Boolean = store.fileOf(piece.id).let { it.exists() && !(it.isFile && it.readBytes().contentEquals(piece.file)) }

    /** The [pieces] that a trip comes apart into, and what the rider has [written] of it anew since they were joined: each of the name and the note, empty when it was not. */
    private class Originals(val pieces: List<TripPiece>, val written: TripNote = TripNote())

    /**
     * The trips that the trip [id] is made of, or itself alone; none when it cannot be read whole. Of its name and of its note, each that the rider wrote anew since they were joined stays with the first; one that was
     * not touched, or was emptied, is again what that one had.
     */
    private fun originals(id: Long): Originals {
        val file = store.fileOf(id)
        val now = file.takeIf { it.isFile && store.read(id, keepPoints = false)?.damaged == false }?.readBytes() ?: return Originals(emptyList())
        val note = store.notes.of(id) ?: TripNote()
        val seam = store.seams.read(id)
        val pieces = seam?.let { piecesOf(id, it.pieces, now) }
        return if (seam == null || pieces == null) Originals(listOf(TripPiece(id, now, note))) else since(id, note, seam.note, pieces)
    }

    /** The [pieces] of the trip [id], which was given the name and the note [joined] and has those of [note] now. */
    private fun since(id: Long, note: TripNote, joined: TripNote, pieces: List<TripPiece>): Originals {
        val written = TripNote(note.name.takeIf { it != joined.name }.orEmpty(), note.text.takeIf { it != joined.text }.orEmpty())
        val first = pieces.first()
        return Originals(listOf(TripPiece(id, first.file, written.over(first.note))) + pieces.drop(1), written)
    }

    /** What the files of the trip [id] are to have. */
    private fun files(id: Long, content: ByteArray?, note: TripNote, cuts: List<TripCut>, seam: TripSeam?): Map<String, ByteArray?> = linkedMapOf(
        store.fileOf(id).name to content,
        "$id${TripNotes.EXTENSION}" to note.takeUnless { it.isEmpty }?.content()?.toByteArray(),
        "$id${TripCuts.EXTENSION}" to cuts.takeIf { it.isNotEmpty() }?.joinToString("\n") { it.line() }?.toByteArray(),
        store.seams.fileOf(id).name to seam?.bytes(),
        // What is made here is no longer the part of a ride that came as a file, and a copy must not take its place: the mark goes, and does not come back with a separation.
        "$id${TripPartials.EXTENSION}" to null,
    )

    /** The trip [id], if all that its file has was read, and nobody else writes to it. */
    private fun whole(id: Long): TripReading? = if (id == held) null else store.read(id)?.takeIf { !it.damaged && it.offsetAt(0) != null }

    companion object {
        /** The longest time between two trips that can be made one. With a night between them they are two days of a journey, and go out together as they are ([TripExport]). */
        const val MOST_BETWEEN_MS = 12 * 3_600_000L

        /** Whether [second] can go on in the [first], which ended before it. */
        fun canJoin(first: TripEntry?, second: TripEntry?): Boolean = when {
            first == null || second == null || !first.readable || !second.readable || first.received || second.received -> false
            // Only of one motorcycle, or of none with one, which the two become.
            first.bike != null && second.bike != null && first.bike != second.bike -> false
            else -> second.id - first.endMs in 0..MOST_BETWEEN_MS && second.endMs - first.id <= TripRules.LONGEST_MS
        }

        /**
         * The ones that [trip] can be made one with among [all], the newest first, which has to be all the trips there are, of every motorcycle: one of another in between is in the way. Not when it is the one [held], nor
         * with that one, nor two that [makes] says would be no trip. One that is held may still grow.
         */
        fun beside(trip: TripEntry, all: List<TripEntry>, held: Long?, makes: (TripEntry, TripEntry) -> Boolean = { _, _ -> true }): TripsBeside {
            // One received in between stands in nobody's way.
            val trips = all.filterNot { it.received }
            fun joins(first: TripEntry, second: TripEntry) = canJoin(first, second) && (held == first.id || held == second.id || makes(first, second))
            val before = trips.firstOrNull { it.id < trip.id }?.takeIf { joins(it, trip) }
            val after = trips.lastOrNull { it.id > trip.id }?.takeIf { joins(trip, it) }
            fun isFree(other: TripEntry) = held != other.id && held != trip.id
            return TripsBeside(before?.takeIf(::isFree), after?.takeIf(::isFree), waits = listOfNotNull(before, after).any { !isFree(it) })
        }
    }
}

/**
 * Whether [first] and [second] made one are long enough for a trip ([tripContent]). Two short ones, kept for the places marked on them, may not be, and only those are read: the way between them may count.
 */
internal fun TripStore.joinMakesTrip(first: TripEntry, second: TripEntry): Boolean {
    if (longWithNoneEmpty(listOf(first, second))) return true
    val both = listOf(first, second).mapNotNull { trip -> read(trip.id)?.takeIf { it.offsetAt(0) != null && !it.damaged } }
    return both.size == 2 && tripContent(listOf(TripPart(both[0], both[0].points), TripPart(both[1], both[1].points, (second.id - first.id).toInt()))) != null
}

/**
 * Whether what stays together, once the first ([fromStart]) or the last of the [parts] of the trip [id] comes out, is long enough for a trip. Only short ones alone are read, and then as the separation does.
 */
internal fun TripStore.splitMakesTrip(id: Long, parts: List<TripEntry>, fromStart: Boolean): Boolean {
    fun <T> rest(of: List<T>) = if (fromStart) of.drop(1) else of.dropLast(1)
    val stays = rest(parts)
    if (stays.size < 2 || longWithNoneEmpty(stays)) return true
    val pieces = seams.read(id)?.let { seam -> runCatching { piecesOf(id, seam.pieces, fileOf(id).readBytes()) }.getOrNull() }
    return pieces != null && joinedContent(rest(pieces)) != null
}

/** Whether one of [trips] is long enough by itself, and all have a way, by their totals alone: then what they make is a trip, with nothing to be read. */
private fun longWithNoneEmpty(trips: List<TripEntry>): Boolean = trips.all { it.totals.meters > 0 } && trips.any { it.totals.meters >= TripRules.LEAST_TRIP_M }

/** Which of the two separations of a trip made of three or more would leave a trip together. */
internal class TripSplits(val first: Boolean = true, val last: Boolean = true)

/** The trips that one can be made one with, the one right [before] it and the one right [after] it, each null when it cannot. [waits]: it could be with one more, were the recorder done with the two. */
internal class TripsBeside(val before: TripEntry? = null, val after: TripEntry? = null, val waits: Boolean = false)
