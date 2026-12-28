package com.reau.app.trips

import java.io.File
import kotlin.math.abs

private const val MINUTE_MS = 60_000
private const val HOUR_MS = 60 * MINUTE_MS
private const val DAY_MS = 24 * HOUR_MS

/** No two time zones are nearer than this. */
private const val ZONE_MS = 15 * MINUTE_MS

/**
 * What a file of the ride log has of one projection: the lines that begin from the byte [from] up to the byte [to], written from [startMs] to [endMs]. It began at [baseMs]. All by the phone's clock at each moment.
 *
 * A line says the hour, where the phone was, and for how long the projection had been on. The one less the other is the hour at its start, which only a border on the way changes: [hours] has each one that the lines give,
 * from midnight, with how long after the start the first line is that gives it.
 */
internal class TripLogPart(val file: File, val from: Long, val to: Long, val baseMs: Long, val endMs: Long, private val hours: List<Pair<Long, Int>>) {
    val startMs: Long get() = baseMs + hours.first().first

    /** Whether [trip] began in it: it has lines of then, with the hour of the time zone that the trip began in. */
    fun had(trip: TripEntry): Boolean = trip.id in startMs..endMs && ahead(hours.last { it.first <= trip.id - baseMs }.second, trip) == 0

    /** This projection at the time when [trip] began in it, if its hours seem to say another; null when it did not. No line tells of a border crossed with REau off, and what came before it is counted wrong. */
    fun moved(trip: TripEntry): TripLogPart? = hours.map { ahead(it.second, trip) }.filter { it != 0 }.flatMap { listOf(it, it + DAY_MS) }
        .map { TripLogPart(file, from, to, baseMs + it, endMs + it, hours) }.firstOrNull { it.had(trip) }

    /** How far the hour [hourMs] is ahead of the one that it was, at the start of the projection, where [trip] began. */
    private fun ahead(hourMs: Int, trip: TripEntry): Int = apart((baseMs + trip.startOffsetMin * MINUTE_MS).mod(DAY_MS), hourMs)
}

/** From the hour [from] to the hour [to], back or ahead; 0 when they are nearer to each other than two time zones are. */
private fun apart(from: Int, to: Int): Int = ((to - from + DAY_MS / 2).mod(DAY_MS) - DAY_MS / 2).let { if (abs(it) < ZONE_MS) 0 else it }

/**
 * A file of the ride log: the projections in it, when its first line was written, whether that was a process of REau beginning (not the day turning), and what it says of how the ones before ended.
 *
 * Its lines say the hour and, within a projection, how long it is since it began, but not the day, nor in which time zone. The file itself was last written at its last line, though. From there the hours are counted
 * back, one projection after the other, to its last line, and what that one says goes back to its start, which no time zone nor midnight changes.
 */
internal class TripLogFile private constructor(
    val file: File, val parts: List<TripLogPart>, val startMs: Long, val opensProcess: Boolean, val exits: List<TripLogLine>,
) {
    /** The lines of one projection, from its [first] on. */
    private class Run(val first: TripLogLine) {
        var last = first
        var mostMs = 0L
        val hours = ArrayList<Pair<Long, Int>>()

        fun take(line: TripLogLine) {
            last = line
            val since = line.sinceMs ?: 0
            mostMs = maxOf(mostMs, since)
            val hour = (line.hourMs - since).mod(DAY_MS)
            if (hours.isEmpty() || apart(hours.last().second, hour) != 0) hours += since to hour
        }
    }

    companion object {
        private const val PROCESS = "==== process start: "
        private const val EXIT = "[exit] past exit: "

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
            var atMs = file.lastModified()
            var hourMs = (last ?: top).hourMs
            val parts = runs.asReversed().map { run ->
                val base = atMs - between(run.last.hourMs, hourMs) - (run.last.sinceMs ?: 0)
                val part = TripLogPart(file, run.first.at, run.last.at + 1, base, base + run.mostMs, run.hours)
                atMs = part.startMs
                hourMs = run.first.hourMs
                part
            }.asReversed()
            return TripLogFile(file, parts, atMs - between(top.hourMs, hourMs), top.text.startsWith(PROCESS), exits)
        }

        /** From the hour [from] to the hour [to], over midnight too. A file has less than a day in it, and two threads may write some milliseconds out of order: a little back is back, not a day ahead. */
        private fun between(from: Int, to: Int): Int = Math.floorMod(to - from + HOUR_MS, DAY_MS) - HOUR_MS
    }
}
