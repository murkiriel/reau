package com.reau.app.trips

import java.io.File
import kotlin.math.abs

/** What a file of the ride log has of one projection: the lines that begin from the byte [from] up to the byte [to], written from [startMs] to [endMs]. It began at [baseMs]. All by the phone's clock at each moment. */
internal class TripLogPart(val file: File, val from: Long, val to: Long, val baseMs: Long, val startMs: Long, val endMs: Long) {
    fun movedBy(ms: Int) = TripLogPart(file, from, to, baseMs + ms, startMs + ms, endMs + ms)

    /** How far its two ends are from the ones of [trip]. */
    fun farFrom(trip: TripEntry): Long = abs(trip.id - startMs) + abs(endMs - trip.endMs)
}

/**
 * A file of the ride log: the projections in it, when its first line was written, whether that was a process of REau beginning (not the day turning), and what it says of how the ones before ended.
 *
 * Its lines say the hour and, within a projection, how long it is since it began, but not the day, nor in which time zone. The file itself was last written at its last line, though, and from there the hours are counted
 * back to the last line of each projection, and what that one says goes back to its start, which no time zone nor midnight changes. How far the hour of the file's last line is from the one of UTC is its [zoneMs].
 */
internal class TripLogFile private constructor(
    val file: File, val parts: List<TripLogPart>, private val zoneMs: Int, val startMs: Long, val opensProcess: Boolean, val exits: List<TripLogLine>,
) {
    /**
     * The [parts], each where it fits [trip] best: as its hours say, or as far from there as the time zones are apart. The lines do not say which zone their hour is of, and a thread of REau goes on in the one that it
     * began in: with a border on the way, a projection that the trip was in may have the hours of one zone and the file's last line those of another. An hour that went back, from the one to the other, seems to be of the
     * day before.
     */
    fun partsFor(trip: TripEntry): List<TripLogPart> {
        val moves = apart(trip).flatMap { if (it == 0) listOf(it) else listOf(it, it + DAY_MS) } + 0
        return parts.map { part -> moves.map(part::movedBy).minBy { it.farFrom(trip) } }
    }

    /** Whether the hour of its last line is of a time zone that [trip] was in. */
    fun isNear(trip: TripEntry) = 0 in apart(trip)

    /** How far the time zone of its last line is from the ones that [trip] was in, at the start and at the end. */
    private fun apart(trip: TripEntry) = listOf(trip.startOffsetMin, trip.endOffsetMin)
        .map { (zoneMs - it * MINUTE_MS + DAY_MS / 2).mod(DAY_MS) - DAY_MS / 2 }.map { if (abs(it) < ZONE_MS) 0 else it }

    /** The lines of one projection, from its [first] on. */
    private class Run(val first: TripLogLine) {
        var last = first
        var mostMs = 0L

        fun take(line: TripLogLine) {
            last = line
            mostMs = maxOf(mostMs, line.sinceMs ?: 0)
        }
    }

    companion object {
        private const val PROCESS = "==== process start: "
        private const val EXIT = "[exit] past exit: "
        private const val MINUTE_MS = 60_000
        private const val HOUR_MS = 60 * MINUTE_MS
        private const val DAY_MS = 24 * HOUR_MS

        /** No two time zones are nearer than this. */
        private const val ZONE_MS = 15 * MINUTE_MS

        /** What [file] has, or null when it has no line; read from end to end, but for the text of the details. */
        fun of(file: File, goOn: () -> Boolean): TripLogFile? {
            val runs = ArrayList<Run>()
            val exits = ArrayList<TripLogLine>()
            var first: TripLogLine? = null
            var last: TripLogLine? = null
            TripLogReader.read(file, goOn = goOn) { line ->
                if (first == null) first = line
                if (line.text.startsWith(EXIT)) exits += line
                if (line.sinceMs != null) {
                    if (last?.sinceMs == null) runs += Run(line)
                    runs.last().take(line)
                }
                last = line
            }
            val top = first ?: return null
            val endMs = file.lastModified()
            val hourMs = (last ?: top).hourMs
            val parts = runs.map { run ->
                val base = endMs - between(run.last.hourMs, hourMs) - (run.last.sinceMs ?: 0)
                TripLogPart(file, run.first.at, run.last.at + 1, base, base + (run.first.sinceMs ?: 0), base + run.mostMs)
            }
            return TripLogFile(file, parts, (hourMs - endMs).mod(DAY_MS), endMs - between(top.hourMs, hourMs), top.text.startsWith(PROCESS), exits)
        }

        /** From the hour [from] to the hour [to], over midnight too. A file has less than a day in it, and two threads may write some milliseconds out of order: a little back is back, not a day ahead. */
        private fun between(from: Int, to: Int): Int = Math.floorMod(to - from + HOUR_MS, DAY_MS) - HOUR_MS
    }
}
