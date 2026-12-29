package com.reau.app.trips

import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * A trip as it goes out of REau: what is [seen] of it, what the rider calls it ([called]), and the clock of where it was at the first and at the last moment seen. Its note does not go, nor when the rest of it was.
 */
internal class TripSent private constructor(private val id: Long, val called: String, val seen: TripSeen, val startOffsetMin: Int, val endOffsetMin: Int) {
    val startMs: Long get() = id + seen.first.tMs
    val endMs: Long get() = id + seen.last.tMs

    /** What it is called in a file: as the rider does, or else by the day and the hour of the first moment seen. */
    val name: String get() = called.ifEmpty { NAME.format(began) }

    /** The day of the first moment seen, for the name of a file. */
    val day: String get() = DateTimeFormatter.ISO_LOCAL_DATE.format(began)

    private val began: OffsetDateTime get() = Instant.ofEpochMilli(startMs + startOffsetMin * MS_PER_MINUTE).atOffset(ZoneOffset.UTC)

    companion object {
        private const val MS_PER_MINUTE = 60_000L
        private val NAME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.ROOT)

        /** What [hiding] leaves to be seen of [trip], whose file said [reading]; null when that is nothing. */
        fun of(trip: TripEntry, reading: TripReading, hiding: TripHiding): TripSent? {
            val seen = hiding.of(reading.points) ?: return null
            fun offsetAt(point: TripPoint) = reading.offsetAt(point.tMs.toLong()) ?: trip.startOffsetMin
            return TripSent(trip.id, trip.note.name, seen, offsetAt(seen.first), offsetAt(seen.last))
        }

        /** "REau_2026-12-28.gpx", or from the first day to the last when [days] has more than one: no file is called by where it was, nor by its hour. */
        fun fileName(days: List<String>, extension: String): String = "REau_${listOf(days.min(), days.max()).distinct().joinToString("_")}.$extension"
    }
}
