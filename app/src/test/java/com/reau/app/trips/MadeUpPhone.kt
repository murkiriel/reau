package com.reau.app.trips

import com.reau.app.data.LogFiles
import com.reau.app.stream.LinkSample
import com.reau.app.stream.LinkWindow
import java.io.File
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * A phone that does not exist, on one ride: the log that REau writes there, in [dir], as [com.reau.app.data.RideDiagnostics] does (TripLogFileTest holds the two to each other), and the trip, both by a clock that the
 * test moves. The bike goes north at 15 m/s from nowhere in particular.
 */
internal class MadeUpPhone(val dir: File, var nowMs: Long = FakeClock.NOON, private var offsetMin: Int = -180) {
    /** The file being written. */
    lateinit var file: File
        private set
    private var onSinceMs: Long? = null

    /** The time zone that the lines say the hour of, if they say nothing else: each thread of REau has a clock of its own, which goes on in the zone that the thread began in. */
    private var linesMin = offsetMin
    private val points = ArrayList<TripPoint>()
    private val offsets = ArrayList<TripOffset>()
    private var startMs = nowMs
    private var startOffsetMin = offsetMin

    /** Since the trip began, whatever the clock was set to. */
    private var gone = 0
    private var latE7 = 100_000_000

    // -- the log ---------------------------------------------------------------------------------------------------------

    /** A process of REau begins. */
    fun process() = apply {
        onSinceMs = null
        linesMin = offsetMin
        open("==== process start: app — app 0.6.0 (60000, abc1234), Maker Phone, Android 16 (API 36) ====")
    }

    /** The day turned, or the file was full: the process goes on in another. */
    fun roll() = apply { open("==== continued from ${file.name} ====") }

    /** The projection has threads of its own. */
    fun turnOn() = apply {
        linesMin = offsetMin
        raw("---- projeção ligada: rider ----")
        onSinceMs = nowMs
    }

    fun turnOff() = apply {
        raw("---- projeção desligada: rider ----")
        onSinceMs = null
    }

    /** A line of the log: its tag, and what it says; by a thread that began in the time zone [zoneMin]. */
    fun say(line: String, zoneMin: Int = linesMin) = apply { raw((onSinceMs?.let { "+%6dms".format(Locale.US, nowMs - it) } ?: " ".repeat(9)) + "  " + line, zoneMin) }

    /** A line as it is, with nothing of a projection. */
    fun raw(line: String, zoneMin: Int = linesMin) = apply {
        file.appendText("${hourOf(nowMs, zoneMin, MILLIS)}  $line\n")
        file.setLastModified(nowMs)
    }

    private fun open(line: String) {
        val stamp = Instant.ofEpochMilli(nowMs).atOffset(ZoneOffset.ofTotalSeconds(offsetMin * 60)).format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"))
        file = generateSequence(1) { it + 1 }.map { File(dir, if (it == 1) "ride-$stamp.log" else "ride-$stamp-$it.log") }.first { !it.exists() }
        dir.mkdirs()
        raw(line)
    }

    // -- the trip --------------------------------------------------------------------------------------------------------

    /** The trip begins here and now. */
    fun begin() = apply {
        startMs = nowMs
        startOffsetMin = offsetMin
        gone = 0
        points.clear()
        offsets.clear()
        point(TripKind.MOVE)
    }

    /** Rides for so many [seconds], the dash's signal being [dbm]: a point each second, and the line of the video every five. [heard]: the GPS sees the way. */
    fun ride(seconds: Int, dbm: Int = -50, heard: Boolean = true) = apply {
        repeat(seconds) {
            pass(1_000)
            latE7 += SECOND_E7
            if (heard) point(TripKind.MOVE)
            if (gone / 1_000 % 5 == 0) say(video(dbm))
        }
    }

    /** Stands there for so many [seconds]. */
    fun stand(seconds: Int, dbm: Int = -50) = apply {
        if (points.last().kind != TripKind.STOP) point(TripKind.STOP)
        repeat(seconds) {
            pass(1_000)
            if (gone / 1_000 % 5 == 0) say(video(dbm))
        }
    }

    fun pass(ms: Int) = apply {
        nowMs += ms
        gone += ms
    }

    /** The network, or the rider, sets the clock. */
    fun set(ms: Long) = apply { nowMs += ms }

    /** The bike went into another time zone, and [all] the threads with it, or none. */
    fun cross(minutes: Int, all: Boolean = true) = apply {
        offsetMin = minutes
        if (all) linesMin = minutes
        offsets += TripOffset(gone, minutes)
    }

    private fun point(kind: TripKind) {
        points += TripPoint(kind, gone, latE7, 200_000_000)
    }

    val reading: TripReading get() = TripReading(startMs, startOffsetMin, keepPoints = true).also { (offsets + points).forEach(it::add) }
    val trip: TripEntry get() = reading.entry { offsetMin }

    /** What the log has of the trip. */
    fun look(): TripLog = TripLogs(dir).of(trip, reading)

    /** What it points out: "DASH_GONE 12:03:10". */
    fun signs(): List<String> = look().signs.map { "${it.trouble} ${hourOf(it.atMs, it.offsetMin)}" }

    companion object {
        private const val SECOND_E7 = 1_349
        private val MILLIS = DateTimeFormatter.ofPattern("HH:mm:ss.SSS")
        private val SECONDS = DateTimeFormatter.ofPattern("HH:mm:ss")

        fun hourOf(ms: Long, offsetMin: Int, format: DateTimeFormatter = SECONDS): String =
            LocalTime.from(Instant.ofEpochMilli(ms).atOffset(ZoneOffset.ofTotalSeconds(offsetMin * 60))).format(format)

        /** The line of a window of video ([com.reau.app.stream.StreamGovernor]) with the dash's signal at [dbm]; null when Android does not say it. */
        fun video(dbm: Int?): String {
            val link = LinkWindow().apply { add(LinkSample(null, dbm, null)) }.text()
            return "[stream] video fps target=4 sent=4.0 (20frames/5.0s) composed=4.0 kbps=390 set=600k frame=12190B source=21 drawn=20 repeated=0 thermal=OK $link kf=2s idr=2(max 20480B/15pkt) idrcap=1.00"
        }

        /** What the log says at [spot], from the tag on. */
        fun lineAt(spot: LogFiles.Spot): String = LogFiles.around(spot, 1 shl 20).line.substringAfter("ms  ")
    }
}
