package com.reau.app.trips

import java.io.ByteArrayOutputStream

/** What the rider may have done to trips that are over, besides erasing them. */
internal sealed interface TripEdit {
    /** The trip [id] becomes two: what it had until [tMs] after its start, and what came after that. */
    class Cut(val id: Long, val tMs: Int) : TripEdit

    /** The trips [first] and [second], the one after the other, become one, from the start of the first. */
    class Join(val first: Long, val second: Long) : TripEdit
}

/**
 * Cuts a trip in two, and makes two of them one. Each point keeps its time, its place and its speed, and the numbers are worked out from the points by the rules they are recorded with ([TripSum]): two trips made one are what
 * they would have been had the stop between them been a short one, and one that was cut is, joined again, the very same file. A new file is whole on the disk before anything is taken away, so REau ended in the middle
 * leaves, at the worst, some of the way in two trips. [held] is the one that the recorder may still write to ([TripStatus.held]): it is not touched. [erase] is another in the tests.
 */
internal class TripEditor(private val store: TripStore, private val held: Long?, private val erase: (Long) -> Boolean = store::erase) {
    /** True when it was done; if not, the trips are as they were. Nothing else is done to them meanwhile. */
    fun edit(what: TripEdit): Boolean = synchronized(store) {
        store.edits += 1
        when (what) {
            is TripEdit.Cut -> cut(what.id, what.tMs)
            is TripEdit.Join -> join(what.first, what.second)
        }
    }

    private fun cut(id: Long, tMs: Int): Boolean {
        val trip = whole(id) ?: return false
        val at = secondAt(trip.points, tMs)
        return at > 0 && cut(id, trip, at)
    }

    private fun cut(id: Long, trip: TripReading, at: Int): Boolean {
        val sinceMs = trip.points[at].tMs
        val first = content(TripPart(trip, trip.points.subList(0, at)))
        val second = content(TripPart(trip, trip.points.subList(at, trip.points.size), laterMs = -sinceMs))
        if (first == null || second == null || store.fileOf(id + sinceMs).exists()) return false
        val called = store.notes.of(id)
        // What is made here is no longer the part of a ride that came as a file, and a copy must not take its place. The mark goes before the files change.
        val came = store.partials.of(id)
        // Where the whole trip started and ended stays hidden in what either part gives, also where one of the two is now on the way of a part.
        val hidden = store.cuts.of(id) + TripHiding.endsOf(trip.points).map(TripCut::at)
        val done = store.partials.erase(id) && store.partials.erase(id + sinceMs) &&
            store.cuts.add(id + sinceMs, hidden, ahead = true) && store.cuts.add(id, hidden) && put(id + sinceMs, second) &&
            (called == null || store.notes.write(id + sinceMs, called)) && put(id, first)
        if (!done) {
            store.erase(id + sinceMs)
            came?.let { store.partials.mark(id, it) }
        }
        return done
    }

    private fun join(first: Long, second: Long): Boolean {
        val a = whole(first)
        val b = whole(second)
        val near = canJoin(store.entry(first), store.entry(second))
        val joined = if (a == null || b == null || !near) null else content(TripPart(a, a.points), TripPart(b, b.points, laterMs = (second - first).toInt()))
        if (joined == null) return false
        val called = store.notes.of(first) ?: TripNote()
        val was = store.fileOf(first).readBytes()
        // As in a cut: what is made of two is no part of a ride that came.
        val came = store.partials.of(first)
        // What was hidden of either stays hidden in the one they become, also where they meet.
        val written = store.partials.erase(first) && store.cuts.add(first, store.cuts.of(second)) &&
            store.notes.write(first, TripNote.both(called, store.notes.of(second))) && put(first, joined)
        if (written) erase(second)
        // Its name may stay behind, and goes the next time REau opens; its way may not, or it would be in two trips.
        val done = written && !store.fileOf(second).exists()
        if (!done) {
            // Marked again only with its own file back: the mark on the joined one would let a copy take both away.
            if (put(first, was)) came?.let { store.partials.mark(first, it) }
            store.notes.write(first, called)
        }
        return done
    }

    /** The trip [id], if all that its file has was read, and nobody else writes to it. */
    private fun whole(id: Long): TripReading? = if (id == held) null else store.read(id)?.takeIf { !it.damaged && it.offsetAt(0) != null }

    private fun put(id: Long, bytes: ByteArray): Boolean = store.fileOf(id).writeWhole { it.write(bytes) }

    /** The file of a trip that has all of the [parts], one after the other, as the recorder would have written it; null when it is too short for a trip. */
    private fun content(vararg parts: TripPart): ByteArray? {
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

    companion object {
        /** The longest time between two trips that can be made one. With a night between them they are two days of a journey, and go out together as they are ([TripExport]). */
        const val MOST_BETWEEN_MS = 12 * 3_600_000L

        /** Whether the trip with these [points] can be cut [tMs] after its start: each of the two has to have enough of a way for a trip, as any two that were made one have where they were joined. */
        fun canCut(points: List<TripPoint>, tMs: Int): Boolean {
            val at = secondAt(points, tMs)
            return at > 0 && enoughBy(points.subList(0, at)) != null && enoughBy(points.subList(at, points.size)) != null
        }

        /** Whether it can be cut anywhere at all: if what comes after the first place with enough before it is too short, so it is further on. */
        fun canCut(points: List<TripPoint>): Boolean = enoughBy(points)?.let { canCut(points, it.tMs) } ?: false

        /** Which of the [points] is the first of the second trip, cut [tMs] after the start; not over 0 when there would be none on one side. A stop goes with the way to it, since a trip begins with a movement. */
        private fun secondAt(points: List<TripPoint>, tMs: Int): Int = points.indexOfFirst { it.tMs > tMs && it.kind != TripKind.STOP }

        /** The first of the [points] by which there is enough of a way for a trip, null when there never is. */
        private fun enoughBy(points: List<TripPoint>): TripPoint? {
            val sum = TripSum()
            return points.find { sum.add(it) && sum.totals.meters >= TripRules.LEAST_TRIP_M }
        }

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

/** Some [points] in a row of a [trip], to be written [laterMs] later than its file has them. */
private class TripPart(private val trip: TripReading, val points: List<TripPoint>, private val laterMs: Int = 0) {
    fun later(i: Int): TripPoint = points[i].copy(tMs = points[i].tMs + laterMs)

    /** How far ahead of UTC the phone's clock was at the point [i]. */
    fun offsetMin(i: Int): Int = trip.offsetAt(points[i].tMs.toLong()) ?: 0
}
