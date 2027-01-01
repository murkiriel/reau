package com.reau.app.trips

import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.FilterReader
import java.io.InputStream
import java.io.InputStreamReader
import java.io.PushbackReader
import java.io.Reader
import java.io.StringReader
import java.nio.charset.Charset
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneOffset
import javax.xml.parsers.SAXParserFactory
import kotlin.math.abs
import kotlin.math.roundToInt
import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.SAXException
import org.xml.sax.ext.DefaultHandler2

/**
 * A track of a GPX file as a trip: when it began, what it is called there (empty when it says nothing, or only its day and hour) and its records, as a trip's file has them after its header. An [untimed] one had no
 * times: its records have none of the phone's clock and their times are made of the distance ([untimedRecords]), [startMs] is 0.
 */
internal class TripGpxTrack(val startMs: Long, val name: String, val records: ByteArray, val untimed: Boolean = false) {
    override fun toString(): String = "TripGpxTrack"
}

/**
 * What a file had besides the tracks given: points with no time, which a trip cannot do without, or a part too long or too big to be a trip; [passed]: nothing of it was read, as asked; [loose]: it had points that are
 * of no way (`wpt`), and [pins] are those, as far as they are taken (only with `takeUntimed`, and no more than [TripPins.MOST_OF_FILE]).
 */
internal class TripGpxRead(
    val untimed: Boolean, val lacking: Boolean, val passed: Boolean = false, val loose: Boolean = false, val pins: List<TripPin> = emptyList(),
)

/**
 * Reads a GPX file, which may be anybody's: each of its tracks that has places with their times is given to [onTrack], one at a time, and no more than one is in memory. A segment after the first begins where nobody saw
 * the way to. A file that declares a document type or an entity is refused whole (what one says may take all the memory, or read other files), as is one that is not text in the encoding that it names (UTF-8 when
 * it names none), has a track larger than [Most.chars], is larger than [Most.all] in all, or has more than [Most.run] characters of one element, comment or text, which the parser would hold at once.
 * One track is in memory at a time.
 * [offsetMin] is the phone's offset from UTC at a time, since a GPX file says only UTC. Nothing of it is ever written in a message.
 * With [takeUntimed] a track or a route (`rte`, with Garmin's `rpt` line) whose points mostly have no time is given too, as an untimed one; without it, as for a copy, only tracks with times are.
 */
internal class TripGpxReader(
    private val offsetMin: (Long) -> Int,
    private val geoid: TripGeoid = TripGeoid.phone,
    private val most: Most = Most(),
    private val takeUntimed: Boolean = false,
    private val onTrack: (TripGpxTrack) -> Unit,
) {
    /**
     * The most that is read: of one track (and of what is between two) so many [chars], of the file [all] of them, so many [tracks], and of one element, comment or text [run]. Years of trips are in one file of all of
     * them, some 16 GB.
     */
    class Most(
        val chars: Long = 64L shl 20, val all: Long = 64L shl 30, val tracks: Int = 500_000, val run: Int = 256 * 1024,
        /** The records of all the trips of the file together, for who holds them all: each place that becomes one counts as it is written. */
        val records: Int = Int.MAX_VALUE,
    )

    private var written = 0
    private var untimed = false
    private var lacking = false
    private var loose = false
    private val pins = ArrayList<TripPin>()

    /** The waypoints read so far: when a file fails in the middle, those before that hold, as its tracks do. */
    val pinsRead: List<TripPin> get() = pins

    /** The first element was `gpx`: what fails before that is no GPX file at all. */
    var sawGpx = false
        private set

    /** The mark of the file of all the trips was found, with the asking to pass it over. */
    private class Passed : RuntimeException()

    /** Throws when [from] is not a file that can be read. [passTogether]: a file of all the trips together ([TripGpx.TOGETHER]) is left at its mark. */
    fun read(from: InputStream, passTogether: Boolean = false): TripGpxRead {
        val guarded = Guarded(decoded(from.buffered()), most)
        val text = PushbackReader(guarded)
        val first = text.read()
        if (first >= 0 && first != BYTE_ORDER_MARK) text.unread(first)
        val factory = SAXParserFactory.newInstance().apply { isNamespaceAware = true }
        val reader = factory.newSAXParser().xmlReader
        val handler = Handler(guarded, passTogether)
        reader.contentHandler = handler
        reader.entityResolver = handler
        // Not every parser has it: the text is watched for a declaration in any case ([Guarded]).
        runCatching { reader.setProperty("http://xml.org/sax/properties/lexical-handler", handler) }
        try {
            reader.parse(InputSource(text))
        } catch (_: Passed) {
            return TripGpxRead(untimed = false, lacking = false, passed = true)
        }
        check(sawGpx)
        return TripGpxRead(untimed, lacking, loose = loose, pins = pins)
    }

    /** The text of the file, in one of the encodings that are read ([READ]); a byte that is none of its characters ends the reading, and no name comes in spoilt. */
    private fun decoded(from: BufferedInputStream): Reader {
        from.mark(HEAD_BYTES)
        val head = ByteArray(HEAD_BYTES)
        var had = 0
        while (had < head.size) had += from.read(head, had, head.size - had).takeIf { it > 0 } ?: break
        from.reset()
        // UTF-16 says which it is by its first two bytes, which the decoder takes away.
        if (had >= 2 && (head[0].toInt() and 0xFF) + (head[1].toInt() and 0xFF) == UTF16_MARKS && (head[0].toInt() and 0xFE) == 0xFE) {
            return InputStreamReader(from, Charsets.UTF_16.newDecoder())
        }
        val named = DECLARED.find(String(head, 0, had, Charsets.ISO_8859_1))?.groupValues?.get(1)
        val charset = if (named == null) Charsets.UTF_8 else READ.firstOrNull { it.name().equals(named, ignoreCase = true) } ?: throw SAXException()
        return InputStreamReader(from, charset.newDecoder())
    }

    /** The text of a file as long as it may be a GPX file. */
    private class Guarded(from: Reader, private val most: Most) : FilterReader(from) {
        private var left = most.chars
        private var total = most.all
        private var tail = ""
        private var run = 0

        /** What ends the comment or the instruction that the text is in, where a "<" opens nothing; null outside them. */
        private var until: String? = null

        /** The last four characters: a text made of them at each one took most of the time of a large file. */
        private var last = 0L

        private fun ends(with: String): Boolean {
            for (i in with.indices) if (((last ushr (i * Char.SIZE_BITS)) and CHAR) != with[with.length - 1 - i].code.toLong()) return false
            return true
        }

        override fun read(into: CharArray, at: Int, size: Int): Int {
            // A little at a time: the parser sees the end of a track before the next one is counted.
            val had = super.read(into, at, minOf(size, CHUNK))
            if (had <= 0) return had
            left -= had
            total -= had
            if (left < 0 || total < 0) throw TripsTooMuch()
            for (i in at until at + had) count(into[i])
            val seen = tail + String(into, at, had)
            check(seen.indexOf('\u0000') < 0 && !refused(seen))
            tail = seen.takeLast(LONGEST_REFUSED)
            return had
        }

        /** Looked for in any case, but only where a declaration may begin: to look for both at each character took a good part of the time of a large file. */
        private fun refused(text: String): Boolean {
            var at = text.indexOf(DECLARES)
            while (at >= 0) {
                if (REFUSED.any { text.startsWith(it, at, ignoreCase = true) }) return true
                at = text.indexOf(DECLARES, at + 1)
            }
            return false
        }

        /** A track began, or ended: what comes is counted from nothing. */
        fun renew() {
            left = most.chars
        }

        /** How long the piece of text is since the last thing that the parser may let go of. */
        private fun count(one: Char) {
            if (++run > most.run) throw TripsTooMuch()
            last = (last shl Char.SIZE_BITS) or one.code.toLong()
            val end = until
            when {
                end != null -> if (ends(end)) {
                    until = null
                    run = 0
                }
                ends("<!--") -> until = "-->"
                ends("<?") -> until = "?>"
                one == '<' -> run = 0
            }
        }

        override fun read(): Int {
            val one = CharArray(1)
            return if (read(one, 0, 1) < 0) -1 else one[0].code
        }

        private companion object {
            val REFUSED = listOf("<!DOCTYPE", "<!ENTITY")
            const val LONGEST_REFUSED = 8
            const val DECLARES = "<!"
            const val CHAR = 0xFFFFL
            const val CHUNK = 1024
        }
    }

    private inner class Handler(private val guarded: Guarded, private val passTogether: Boolean) : DefaultHandler2() {
        private val path = ArrayList<String>()
        private var track: Track? = null
        private var tracks = 0
        private val words = StringBuilder()
        private var lat: Double? = null
        private var lon: Double? = null
        private var height: Double? = null
        private var time: Long? = null
        private var speed: Float? = null

        /** The `wpt` that is being read. */
        private var pin: ReadingPin? = null

        override fun startDTD(name: String?, publicId: String?, systemId: String?) = throw SAXException()

        override fun resolveEntity(publicId: String?, systemId: String?): InputSource = InputSource(StringReader(""))

        override fun resolveEntity(name: String?, publicId: String?, baseURI: String?, systemId: String?): InputSource = resolveEntity(publicId, systemId)

        override fun startElement(uri: String?, localName: String, qName: String?, attributes: Attributes) {
            check(path.size < MOST_DEPTH)
            if (path.isEmpty()) {
                // Refused at the first element: what else it has is of no matter, and a large one is not read through.
                if (localName != "gpx") throw SAXException()
                sawGpx = true
            }
            path += localName
            words.setLength(0)
            when (localName) {
                "trk" -> begin()
                "trkseg" -> track?.broke()
                "trkpt" -> place(attributes)
                "rte" -> if (takeUntimed) begin()
                "rtept" -> if (takeUntimed) place(attributes)
                // Garmin keeps the line that a route follows from its point to the next in these: the point they are under comes first.
                "rpt" -> if (takeUntimed && "rte" in path) {
                    point()
                    place(attributes)
                }
                "wpt" -> {
                    loose = true
                    // Its own, right under the root: one written within a track or a route is of no form.
                    fun said(name: String) = number(attributes.getValue(name))
                    pin = if (takeUntimed && path.size == TRACK_DEPTH) ReadingPin(said("lat"), said("lon")) else null
                }
            }
        }

        private fun begin() {
            if (++tracks > most.tracks) throw TripsTooMuch()
            if (path.size == TRACK_DEPTH) guarded.renew()
            track = Track()
        }

        private fun place(attributes: Attributes) {
            lat = number(attributes.getValue("lat"))?.takeIf { abs(it) <= MOST_LAT }
            lon = number(attributes.getValue("lon"))?.takeIf { abs(it) <= MOST_LON }
            height = null
            time = null
            speed = null
        }

        override fun characters(text: CharArray, start: Int, length: Int) {
            words.append(text, start, minOf(length, MOST_WORDS - words.length))
        }

        override fun endElement(uri: String?, localName: String, qName: String?) {
            path.removeAt(path.lastIndex)
            val under = path.lastOrNull()
            val text = words.toString().trim()
            words.setLength(0)
            when {
                localName == "keywords" && under == "metadata" -> if (passTogether && text == TripGpx.TOGETHER) throw Passed()
                localName == "name" && (under == "trk" || under == "rte") -> track?.name = text
                under == "rtept" || "trkpt" in path -> told(localName, text, under)
                under == "wpt" -> pin?.told(localName, text)
                localName == "wpt" -> pin = pin?.let { pinned(it.made()) }.let { null }
                localName == "trkpt" || localName == "rtept" || localName == "rpt" -> point()
                localName == "trk" || localName == "rte" -> {
                    track?.end()
                    track = null
                    if (path.size == TRACK_DEPTH - 1) guarded.renew()
                }
            }
        }

        /** What a point says of itself, or, when that is not right [under] it, what some program adds to it: GPX 1.0 has the speed in the point, and 1.1 only there. */
        private fun told(name: String, text: String, under: String?) {
            if (name == "speed") speed = number(text)?.toFloat()?.takeIf { it in 0f..TripRules.MOST_MPS }
            if (under != "trkpt" && under != "rtept") return
            if (name == "ele") height = number(text)
            // A clock that was never set, or a year with five figures: no copy would bring such a trip back, so its place is one with no time.
            if (name == "time") time = timeOf(text)?.takeIf { !takeUntimed || it in TripCopy.STARTS }
        }

        private fun point() {
            val of = track ?: return
            val north = lat ?: return
            val east = lon ?: return
            // Given once: a route's point is given before the line under it, and not again at its end.
            lat = null
            of.take(time, north, east, height, speed)
        }
    }

    /** A `wpt` while it is read: it says the same as a point of a way, and is none. */
    private class ReadingPin(private val lat: Double?, private val lon: Double?) {
        private var name = ""
        private var time: Long? = null

        fun told(what: String, text: String) {
            if (what == "name") name = text
            if (what == "time") time = timeOf(text)
        }

        fun made(): TripPin? = TripPin.of(lat, lon, time, name)
    }

    private inner class Track {
        var name = ""
        private var broken = false
        private var untimed = 0
        private var timed = 0

        /** All the places as they come, kept only where a track with no times may be given. */
        private val bare = if (takeUntimed) TripBarePath(minOf(MOST_RECORDS, most.records), ::spend) else null
        private var startMs = 0L
        private var last: TripPoint? = null
        private val speeds = TripSaidSpeed()
        private val records = ByteArrayOutputStream()
        private var count = 0

        /** A new segment: nobody saw the way to its first place. */
        fun broke() {
            broken = true
            bare?.broke()
        }

        fun take(atMs: Long?, lat: Double, lon: Double, height: Double?, speed: Float?) {
            if (bare?.add(lat, lon, height?.let { it + geoid.undulation(lat, lon) }?.takeIf { it in ALTITUDES }) == false) lacking = true
            if (atMs == null) {
                untimed++
            } else {
                timed++
                add(atMs, lat, lon, height, speed)
            }
        }

        private fun add(atMs: Long, lat: Double, lon: Double, height: Double?, speed: Float?) {
            val before = last
            if (before == null) {
                startMs = atMs
                write(TripOffset(0, offsetMin(atMs)))
            }
            val since = atMs - startMs
            if (since > TripRules.LONGEST_MS) lacking = true
            // A time that goes back is of no ride.
            if (since !in (before?.tMs?.toLong() ?: 0)..TripRules.LONGEST_MS) return
            val over = height?.let { it + geoid.undulation(lat, lon) }?.takeIf { it in ALTITUDES }
            val point = TripPoint(
                if (broken && before != null) TripKind.JUMP else TripKind.MOVE, since.toInt(), (lat * E7).roundToInt(), (lon * E7).roundToInt(),
                speedCms = speed?.let { (it * CMS_PER_MPS).roundToInt() }, altitudeHalfM = over?.let { (it * 2).roundToInt() },
            )
            before?.let { speeds.add(it, point) }
            if (before != null && !broken) between(before, point)
            broken = false
            write(point)
            last = point
        }

        /** An app that writes a place every so often, and not every second, has a way drawn straight between two of them: so it is taken, or all of it would be a stretch with no GPS. */
        private fun between(from: TripPoint, to: TripPoint) {
            val ms = to.tMs - from.tMs
            if (ms <= TripRules.LOST_MS || ms > MOST_BETWEEN_MS || TripGeo.meters(from, to) < ms / 1_000.0 * TripRules.STOP_MPS) return
            val steps = ((ms + TripRules.LOST_MS - 1) / TripRules.LOST_MS).toInt()
            for (i in 1 until steps) {
                fun part(a: Int, b: Int) = (a + (b - a).toLong() * i / steps).toInt()
                val heightThere = from.altitudeHalfM?.let { a -> to.altitudeHalfM?.let { b -> part(a, b) } }
                speeds.made(count)
                write(TripPoint(TripKind.MOVE, part(from.tMs, to.tMs), part(from.latE7, to.latE7), part(from.lonE7, to.lonE7), altitudeHalfM = heightThere))
            }
        }

        private fun write(record: TripRecord) {
            if (count >= MOST_RECORDS) {
                lacking = true
                return
            }
            spend()
            count++
            records.write(TripFormat.record(record))
        }

        fun end() {
            // A file with some of its times is taken for one with them when most of its places have one.
            if (bare != null && untimed > timed) {
                val made = bare.records()
                if (made.lacking) lacking = true
                made.records?.let { onTrack(TripGpxTrack(0, if (DATE_OR_HOUR.matches(name)) "" else name, it, untimed = true)) }
                return
            }
            if (last == null) {
                if (untimed > 0) this@TripGpxReader.untimed = true
                return
            }
            onTrack(TripGpxTrack(startMs, if (DATE_ALONE.matches(name)) "" else name, speeds.settled(records.toByteArray())))
        }
    }

    /** One waypoint more, [made] of what the file said, as far as there is room for it. */
    private fun pinned(made: TripPin?) {
        if (made == null || pins.size >= TripPins.MOST_OF_FILE) {
            lacking = true
        } else {
            spend()
            pins += made
        }
    }

    /** One record more that is held; it is refused as soon as they are too many, and not once they are all made. */
    private fun spend() {
        if (++written > most.records) throw TripsTooMuch()
    }

    private companion object {
        const val MOST_RECORDS = 700_000
        const val TRACK_DEPTH = 2
        const val HEAD_BYTES = 256
        val DECLARED = Regex("""^<\?xml[^>]*?\sencoding\s*=\s*["']([^"']*)["']""")
        val READ = listOf(Charsets.UTF_8, Charsets.US_ASCII, Charsets.ISO_8859_1, Charset.forName("windows-1252"))
        const val MOST_DEPTH = 32
        const val MOST_WORDS = 2_000
        const val MOST_BETWEEN_MS = 60_000
        const val MOST_LAT = 90.0
        const val MOST_LON = 180.0
        const val E7 = 1e7
        const val CMS_PER_MPS = 100
        const val BYTE_ORDER_MARK = 0xFEFF
        val ALTITUDES = -1_000.0..10_000.0

        /** What REau itself calls a trip with no name: it is not to become its name. */
        val DATE_ALONE = Regex("""\d{4}-\d\d-\d\d \d\d[:h]\d\d( \(\d+\))?""")

        /** And one with no times, which has no hour in its name. */
        val DATE_OR_HOUR = Regex("""\d{4}-\d\d-\d\d( \d\d[:h]\d\d)?( \(\d+\))?""")
        const val UTF16_MARKS = 0xFF + 0xFE

        /** Some programs write a comma where GPX has a point. */
        fun number(text: String?): Double? = text?.trim()?.replace(',', '.')?.toDoubleOrNull()

        fun timeOf(text: String): Long? = runCatching { OffsetDateTime.parse(text).toInstant().toEpochMilli() }
            .recoverCatching { LocalDateTime.parse(text).toInstant(ZoneOffset.UTC).toEpochMilli() }.getOrNull()
    }
}
