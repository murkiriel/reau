package com.reau.app.trips

import java.io.File

/**
 * The ride log of a trip: which files of [dir] have it, and what in them may call attention. Worked out from the times alone each time somebody asks, and it only reads: the log does not know of the trips, and nothing
 * of the log goes to a trip's file.
 */
internal class TripLogs(private val dir: File) {
    /** The log of [trip], whose file says [reading]; [goOn] is asked now and then, and once it says no, nobody waits for the answer any more. */
    fun of(trip: TripEntry, reading: TripReading, goOn: () -> Boolean = { true }): TripLog {
        val look = TripLogLook(trip, reading)
        val files = filesOf(trip.id - CLOCK_BACK_MS, look.book.time.last, goOn)
        val parts = partsOf(trip, files)
        look.lookForNoGps(parts)
        parts.forEach { look.lines(it, goOn) }
        files.forEach(look::exits)
        return TripLog(look.spots, look.whole, look.book.signs.sortedBy { it.atMs })
    }

    /**
     * Of the projections, the one that the trip began in, and the ones after it that it went on in: Desligar and Ligar right after the trip begin another story. What comes before is another ride's, though its hours, of
     * another time zone, may say that it was at the same time. Of two that do, the trip began in the last: they are counted back from the end of the file, and a border that no line tells of misplaces what came before it.
     */
    private fun partsOf(trip: TripEntry, files: List<TripLogFile>): List<TripLogPart> {
        val all = files.flatMap { it.parts }
        val at = all.indexOfLast { it.had(trip) }
        val parts = if (at >= 0) all.drop(at) else all.indices.firstNotNullOfOrNull { i -> all[i].moved(trip)?.let { listOf(it) + all.drop(i + 1) } } ?: all
        return parts.filter { it.endMs >= trip.id && it.baseMs <= trip.endMs }
    }

    /** The files written since [sinceMs], in order, up to the first process of REau that began after [untilMs]: it is the one that tells how the last one before it ended. */
    private fun filesOf(sinceMs: Long, untilMs: Long, goOn: () -> Boolean): List<TripLogFile> {
        // The time of change is asked once: the last file may be written to meanwhile.
        val written = dir.listFiles { file -> file.name.startsWith(RIDE) }.orEmpty().map { it to it.lastModified() }
        val files = ArrayList<TripLogFile>()
        for ((file, _) in written.filter { it.second >= sinceMs }.sortedBy { it.second }) {
            runCatching { TripLogFile.of(file, goOn) }.getOrNull()?.let { files += it }
            if (files.lastOrNull()?.let { it.opensProcess && it.startMs > untilMs } == true) break
        }
        return files
    }

    private companion object {
        /** The logcat and the reports of crashes are in the same folder. */
        const val RIDE = "ride-"

        /** The clock of the phone may have been set back this much in the middle of a trip, and the log of it still be found. */
        const val CLOCK_BACK_MS = 3 * 3_600_000L
    }
}
