package com.reau.app.trips

import java.math.BigDecimal
import java.time.Instant
import kotlin.math.roundToInt

/**
 * Writes trips as a GPX 1.1 file, the one that maps and other apps read: a track for each trip, and in it a segment for each piece of the way that was seen, so that no program joins two places by a way nobody saw. A
 * point has its place, its height over the sea level ([TripGeoid]), as GPX has it, when the phone said one, and its time in UTC. Besides, the places that the rider marked, in the Dev build, and the waypoints that a trip came with, each a point of no way.
 * Nothing else goes: not what REau's ride log marks, not the note of the trip, not when the file was made.
 */
internal class TripGpx(private val out: Appendable, private val geoid: TripGeoid = TripGeoid.phone) {
    fun begin() {
        out.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<gpx version=\"1.1\" creator=\"REau\" xmlns=\"$SCHEMA\"")
        out.append(" xmlns:xsi=\"http://www.w3.org/2001/XMLSchema-instance\" xsi:schemaLocation=\"$SCHEMA $SCHEMA/gpx.xsd\">\n")
    }

    /** Says at the top of the file that it has all the trips together, which have a file of their own each beside it ([TripGpxReader]). Before the first track. */
    fun together() {
        out.append(" <metadata>\n  <keywords>$TOGETHER</keywords>\n </metadata>\n")
    }

    /** The [places] marked, each with what it is called. Before the first track, as GPX has the order. */
    fun places(places: List<Pair<TripPlaceMark, String>>) {
        for ((mark, name) in places) {
            out.append(" <wpt lat=\"${degrees(mark.latE7)}\" lon=\"${degrees(east(mark.lonE7))}\">")
            out.append("<time>${Instant.ofEpochMilli(mark.atMs)}</time><name>").append(plain(name)).append("</name></wpt>\n")
        }
    }

    /** The waypoints that the trips came with, each with its time and its name only when it has them. Before the first track, after the [places]. */
    fun pins(pins: List<TripPin>) {
        for (pin in pins) {
            out.append(" <wpt lat=\"${degrees(pin.latE7)}\" lon=\"${degrees(east(pin.lonE7))}\">")
            pin.atMs?.let { out.append("<time>${Instant.ofEpochMilli(it)}</time>") }
            if (pin.name.isNotEmpty()) out.append("<name>").append(plain(pin.name)).append("</name>")
            out.append("</wpt>\n")
        }
    }

    /** One trip more, that started at [startMs] and is called [name]; only what is [seen] of it. Of one that is not [timed] no time is written, nor that the phone's GPS saw it. */
    fun track(name: String, startMs: Long, seen: TripSeen, timed: Boolean = true) {
        out.append(" <trk>\n  <name>").append(plain(name)).append("</name>\n")
        if (timed) out.append("  <src>${if (geoid.known) SOURCE else SOURCE_ELLIPSOID}</src>\n")
        for (run in seen.runs()) {
            out.append("  <trkseg>\n")
            for (point in run) point(point, startMs.takeIf { timed })
            out.append("  </trkseg>\n")
        }
        out.append(" </trk>\n")
    }

    fun end() {
        out.append("</gpx>\n")
    }

    private fun point(point: TripPoint, startMs: Long?) {
        out.append("   <trkpt lat=\"${degrees(point.latE7)}\" lon=\"${degrees(east(point.lonE7))}\">")
        // To the tenth of a metre, which is finer than the phone knows it.
        geoid.seaLevel(point)?.let { out.append("<ele>${(it * TENTHS).roundToInt() / TENTHS}</ele>") }
        startMs?.let { out.append("<time>${Instant.ofEpochMilli(it + point.tMs)}</time>") }
        out.append("</trkpt>\n")
    }

    /** The meridian of 180 degrees has two names, and GPX takes only the one with the minus. */
    private fun east(lonE7: Int): Int = if (lonE7 == HALF_TURN_E7) -HALF_TURN_E7 else lonE7

    private fun degrees(e7: Int): String = BigDecimal.valueOf(e7.toLong(), 7).toPlainString()

    companion object {
        const val MIME = "application/gpx+xml"

        /** The mark of the file of all the trips together: it is by this, and not by its name, which is in the language of the app, that it is known. */
        const val TOGETHER = "REau all trips"
        private const val SCHEMA = "http://www.topografix.com/GPX/1/1"

        private const val SOURCE = "Phone GPS; heights over mean sea level (EGM96)"

        /** Without the table of the geoid they are as the phone gave them, which may be tens of metres off the heights of a map. */
        private const val SOURCE_ELLIPSOID = "Phone GPS; heights over the WGS 84 ellipsoid"
        private const val TENTHS = 10f
        private const val HALF_TURN_E7 = 1_800_000_000

        /** [text] as it may be in the file: with none of the marks of XML, nor of the characters that it does not have (half of a pair, as a name cut in the middle of one would end in, too). */
        fun plain(text: String): String = buildString {
            for (code in text.codePoints()) when {
                code == '&'.code -> append("&amp;")
                code == '<'.code -> append("&lt;")
                code == '>'.code -> append("&gt;")
                Character.isWhitespace(code) -> append(' ')
                code >= ' '.code && code !in 0xD800..0xDFFF && code != 0xFFFE && code != 0xFFFF -> appendCodePoint(code)
            }
        }
    }
}
