package com.reau.app.trips

import java.io.File

/** What a file of the ride log has of one projection: the lines that begin from the byte [from] up to the byte [to], written from [startMs] to [endMs]. It began at [baseMs]. All by the phone's clock at each moment. */
internal class TripLogPart(val file: File, val from: Long, val to: Long, val baseMs: Long, val startMs: Long, val endMs: Long)

/**
 * A file of the ride log: the projections in it, when its first line was written, whether that was a process of REau beginning (not the day turning), and what it says of how the ones before ended.
 *
 * Its lines say the hour and, within a projection, how long it is since it began, but not the day, nor in which time zone. The file itself was last written at its last line, though, and from there each time is counted
 * back: by what the lines of a projection say of its start, which no time zone nor midnight changes, and between two of them by the hours.
 */
internal class TripLogFile private constructor(
    val file: File, val parts: List<TripLogPart>, val startMs: Long, val opensProcess: Boolean, val exits: List<TripLogLine>,
) {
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
        private const val HOUR_MS = 3_600_000
        private const val DAY_MS = 24 * HOUR_MS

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
            var at = file.lastModified()
            var hourMs = (last ?: top).hourMs
            val parts = runs.asReversed().map { run ->
                val base = at - between(run.last.hourMs, hourMs) - (run.last.sinceMs ?: 0)
                at = base + (run.first.sinceMs ?: 0)
                hourMs = run.first.hourMs
                TripLogPart(file, run.first.at, run.last.at + 1, base, at, base + run.mostMs)
            }
            return TripLogFile(file, parts.asReversed(), at - between(top.hourMs, hourMs), top.text.startsWith(PROCESS), exits)
        }

        /** From the hour [from] to the hour [to], over midnight too. A file has less than a day in it, and two threads may write some milliseconds out of order: a little back is back, not a day ahead. */
        private fun between(from: Int, to: Int): Int = Math.floorMod(to - from + HOUR_MS, DAY_MS) - HOUR_MS
    }
}
