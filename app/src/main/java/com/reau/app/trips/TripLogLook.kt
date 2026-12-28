package com.reau.app.trips

import com.reau.app.data.LogFiles
import com.reau.app.data.SystemClosedRide
import java.time.LocalDateTime
import java.time.ZoneOffset

/** One look at the log for [trip], whose file says [reading]: it is given the projections of the trip's time in order ([lines]), then the files with how the processes ended ([exits]). */
internal class TripLogLook(private val trip: TripEntry, private val reading: TripReading) {
    val book = TripSignBook(trip, reading)

    /** Where each file begins to be about the trip. */
    val spots = ArrayList<LogFiles.Spot>()
    private val signs = TripSigns(book, TripMoves(trip.id, reading)::rodeOn)

    /** The last time read in the log, by the phone's clock, and how far that clock was set back since the trip began: the trip's own times are not. */
    private var lastMs = 0L
    private var backMs = 0L

    /** When the first of the trip's lines was, and the last. */
    private var fromMs = 0L
    private var toMs = 0L

    /** The log goes from the trip's start to its end. */
    val whole: Boolean get() = spots.isNotEmpty() && fromMs <= trip.id + EDGE_MS && toMs >= trip.endMs - EDGE_MS

    /** When each long stretch with no GPS began, REau being there to see it: the ones that the log's lines have not come to yet. */
    private val noGps = ArrayDeque<Long>()

    /** What follows a stop is no fault of the GPS's: with the bike parked and its panel gone REau itself lets go of it ([TripGpsRule]), and the bike may be on its way again before the panel is back. */
    fun lookForNoGps(parts: List<TripLogPart>) {
        reading.points.zipWithNext { from, to ->
            val hole = trip.id + from.tMs..trip.id + to.tMs
            val seen = parts.any { it.startMs <= hole.first && it.endMs >= hole.last }
            val lost = from.kind != TripKind.STOP && TripStretch.between(from, to) == TripStretch.LOST
            if (to.tMs - from.tMs >= NO_GPS_MS && seen && lost) noGps += hole.first
        }
    }

    /** The lines of one projection. */
    fun lines(part: TripLogPart, goOn: () -> Boolean) {
        TripLogReader.read(part.file, part.from, part.to, goOn) { line ->
            val clockMs = part.baseMs + (line.sinceMs ?: return@read)
            if (lastMs >= trip.id && clockMs < lastMs - BACK_MS) backMs += lastMs - clockMs
            lastMs = clockMs
            if (clockMs + backMs in book.time) take(line, clockMs + backMs, LogFiles.Spot(part.file, line.at))
        }
        signs.endProjection()
    }

    private fun take(line: TripLogLine, atMs: Long, spot: LogFiles.Spot) {
        if (spots.isEmpty()) fromMs = atMs
        toMs = atMs
        if (spots.lastOrNull()?.file != spot.file) spots += spot
        while (noGps.isNotEmpty() && noGps.first() <= atMs) book.add(TripTrouble.NO_GPS, noGps.removeFirst(), spot)
        if (line.text.isNotEmpty()) signs.take(atMs, line.text, spot)
    }

    /**
     * How the processes of REau ended, as Android told the next one. The line has the day and the hour, by the clock of the phone when it was written: the trip's own is taken for it. One that ended with its projection
     * over ended nothing of the ride, though the app may still have been in front of the rider.
     */
    fun exits(log: TripLogFile) = log.exits.filter { IDLE !in it.text }.forEach { line ->
        val (reason, at, importance) = EXIT.find(line.text)?.destructured ?: return@forEach
        val atMs = LocalDateTime.parse(at.replace(' ', 'T')).toInstant(ZoneOffset.UTC).toEpochMilli() - trip.endOffsetMin * 60_000L
        troubleOf(reason.toInt(), importance.toInt(), line.text)?.let { book.add(it, atMs, LogFiles.Spot(log.file, line.at)) }
    }

    private companion object {
        /** A thread may write a line some milliseconds after one that is later than it: only more than this is the clock set back. */
        const val BACK_MS = 2_000L

        /** A log that begins this long after the trip, or ends this long before it, still has all of it. */
        const val EDGE_MS = 60_000L
        const val NO_GPS_MS = 60_000L

        /** What a process whose projection was over had told Android of itself ([com.reau.app.data.ProcessStateSummary]). */
        const val IDLE = "state \"projecting=no"

        /** A crash, one in the native code, and an app that stopped answering. */
        val ERRORS = setOf(4, 5, 6)
        val EXIT = Regex("""past exit: .*? \((\d+)\) at (\d{4}-\d\d-\d\d \d\d:\d\d:\d\d\.\d{3}),.*?, was [^(]*\((\d+)\)""")

        /** The app's own judgement of an exit, which the main screen's notices go by ([SystemClosedRide]). */
        fun troubleOf(reason: Int, importance: Int, line: String): TripTrouble? = when {
            reason in ERRORS -> TripTrouble.CRASHED
            SystemClosedRide.clearedByRider(reason, importance, line, 0, 0) -> TripTrouble.CLEARED
            SystemClosedRide.decide(reason, importance, line, 0, 0) -> TripTrouble.ENDED
            else -> null
        }
    }
}
