package com.reau.app.trips

import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * A trip as it goes out of REau: what is [seen] of it, what the rider calls it ([called]), and the clock of where it was at the first and at the last moment seen. Its note does not go, nor when the rest of it was.
 */
internal class TripSent private constructor(
    private val id: Long,
    val called: String,
    val seen: TripSeen,
    private val clocks: List<TripOffset>,
    val untimed: Boolean,
    private val beside: TripSentBeside,
) {
    /** The places marked that go with it. */
    val places: List<TripPlaceMark> get() = beside.places

    /** And the waypoints that it came with. */
    val pins: List<TripPin> get() = beside.pins

    /** Those of [points], each of a moment of the trip, that may be seen: in no hidden area and within a part that is. */
    fun shown(points: List<TripPoint>): List<TripPoint> = points.filter(beside.sees)

    val startOffsetMin: Int get() = clocks.first().minutes
    val endOffsetMin: Int get() = clocks.last().minutes

    val startMs: Long get() = id + seen.first.tMs
    val endMs: Long get() = id + seen.last.tMs

    /** How far ahead of UTC the clock was at the last moment seen up to [tMs]: it may change on the way, at a border or with the summer time. */
    fun offsetAt(tMs: Int): Int = (clocks.lastOrNull { it.tMs <= tMs } ?: clocks.first()).minutes

    /** What it is called in a file: as the rider does, or else by the day and the hour of the first moment seen. */
    val name: String get() = called.ifEmpty { if (untimed) day else NAME.format(began) }

    /** The day of the first moment seen, for the name of a file. */
    val day: String get() = DateTimeFormatter.ISO_LOCAL_DATE.format(began)

    private val began: OffsetDateTime get() = Instant.ofEpochMilli(startMs + startOffsetMin * MS_PER_MINUTE).atOffset(ZoneOffset.UTC)

    companion object {
        private const val MS_PER_MINUTE = 60_000L
        private val NAME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.ROOT)

        /**
         * What [hiding] leaves to be seen of [trip], whose file said [reading]; null when that is nothing. Of the [marked] places only those go that are in no hidden area and fall, by their time, within a part that
         * is seen; and of the [pinned] waypoints, which have no part of the way, those that are in no hidden area, without their time when something of the way is hidden and it is in no part that is seen.
         */
        fun of(
            trip: TripEntry, reading: TripReading, hiding: TripHiding, marked: List<TripPlaceMark> = emptyList(), pinned: List<TripPin> = emptyList(),
        ): TripSent? {
            val seen = hiding.of(reading.points) ?: return null
            // The clock's changes as the points seen have it, so that nothing of when or where the hidden ones were goes with them.
            val clocks = ArrayList<TripOffset>()
            for (part in seen.parts) {
                for (point in part) {
                    val minutes = reading.offsetAt(point.tMs.toLong()) ?: trip.startOffsetMin
                    if (clocks.lastOrNull()?.minutes != minutes) clocks += TripOffset(point.tMs, minutes)
                }
            }
            val spans = spansOf(reading, seen)
            val sees = { point: TripPoint -> !hiding.hides(point) && spans.any { point.tMs in it } }
            val places = if (trip.untimed) emptyList() else marked.filter { mark -> !hiding.hides(mark.point()) && spans.any { mark.atMs - trip.id in it } }
            // With nothing of the way hidden no time can give a hidden place away: a waypoint keeps what its file had, also one off the way, whose moment the way may not have.
            val hidden = seen.parts.sumOf { it.size } < reading.points.count(TripSum()::add)
            // An untimed trip takes no time out with it, not even one that a waypoint of its file had.
            fun isSeen(atMs: Long) = !trip.untimed && (!hidden || spans.any { atMs - trip.id in it })
            val pins = pinned.filterNot { hiding.hides(it.point()) }.map { pin -> if (pin.atMs?.let(::isSeen) == false) pin.copy(atMs = null) else pin }
            return TripSent(trip.id, trip.note.name, seen, clocks, trip.untimed, TripSentBeside(places, pins, sees))
        }

        /** The moments of the trip that are seen, as spans of time after its start. */
        private fun spansOf(reading: TripReading, seen: TripSeen): List<LongRange> {
            val arrival = TripHiding.endsOf(reading.points).lastOrNull()
            // With the end of the trip seen, the stop there is seen too: what was marked in it comes after the last point.
            return seen.parts.map { part -> part.first().tMs.toLong()..part.last().tMs + if (part.last() == arrival) TripRules.PAUSE_MS else 0 }
        }

        /** "REau_2026-12-28.gpx", or from the first day to the last when [days] has more than one: no file is called by where it was, nor by its hour. */
        fun fileName(days: List<String>, extension: String): String = "REau_${listOf(days.min(), days.max()).distinct().joinToString("_")}.$extension"
    }
}

/** What goes beside the way of a [TripSent]. */
private class TripSentBeside(val places: List<TripPlaceMark>, val pins: List<TripPin>, val sees: (TripPoint) -> Boolean)
