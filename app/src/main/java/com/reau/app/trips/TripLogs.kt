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
     * Of the projections, the one that the trip was in, or the ones: Desligar and Ligar right after the trip begin another story. What comes before the one that it began in is another ride's, though its hours, of another
     * time zone, may say that it was at the same time.
     */
    private fun partsOf(trip: TripEntry, files: List<TripLogFile>): List<TripLogPart> {
        // A file of another time zone than the trip's is as its hours say, unless the trip began in none of the others.
        val found = files.any { file -> file.isNear(trip) && file.partsFor(trip).any { trip.id in it.startMs..it.endMs } }
        val parts = files.flatMap { if (found && !it.isNear(trip)) it.parts else it.partsFor(trip) }.filter { it.endMs >= trip.id && it.baseMs <= trip.endMs }
        val first = parts.filter { it.startMs <= trip.id }.minByOrNull { it.farFrom(trip) } ?: return parts
        return parts.dropWhile { it !== first }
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
