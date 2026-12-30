package com.reau.app.trips

import java.util.Locale

/**
 * Where the bike was left: the last point that the last trip recorded, as it is, since it is shown to the owner of the phone alone (what is hidden of a trip is for what is shared). [endMs] and [offsetMin] are
 * those of the end of that trip. It never says where or when in a text.
 */
internal class TripParked(val endMs: Long, val offsetMin: Int, private val point: TripPoint) {
    /** What a map app is asked to show: the place with a pin on it, written the same way in every language. */
    val place: String get() = String.format(Locale.ROOT, "%.7f,%.7f", point.lat, point.lon).let { "geo:$it?q=$it" }

    override fun toString(): String = "TripParked"

    companion object {
        /** A trip that starts further ahead of now than this was written with the time of day wrong, and would be the last one for as long as that. */
        private const val CLOCK_SET_MS = 60_000L

        /**
         * That of the trip of [trips] that ended last; null when that one cannot be read or has no point. An older one never stands in for it: the bike left from there. Read off the main thread: only the two
         * ends of one file are read.
         */
        fun of(trips: List<TripEntry>, store: TripStore, nowMs: Long): TripParked? {
            val last = trips.filter { it.id <= nowMs + CLOCK_SET_MS }.maxByOrNull { it.endMs }?.takeIf { it.readable } ?: return null
            return store.lastPoint(last.id)?.let { TripParked(last.endMs, last.endOffsetMin, it) }
        }
    }
}
