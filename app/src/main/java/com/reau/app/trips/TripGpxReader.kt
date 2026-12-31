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

/** A track of a GPX file as a trip: when it began, what it is called there (empty when it says nothing, or only its day and hour) and its records, as a trip's file has them after its header. */
internal class TripGpxTrack(val startMs: Long, val name: String, val records: ByteArray) {
    override fun toString(): String = "TripGpxTrack"
}

/** What a file had besides the tracks given: points with no time, which a trip cannot do without, or a part too long or too big to be a trip. */
internal class TripGpxRead(val untimed: Boolean, val lacking: Boolean)

/**
 * Reads a GPX file, which may be anybody's: each of its tracks that has places with their times is given to [onTrack], one at a time, and no more than one is in memory. A segment after the first begins where nobody saw
 * the way to. A file that declares a document type or an entity is refused whole (what one says may take all the memory, or read other files), as is one that is not text in the encoding that it names (UTF-8 when
 * it names none), is larger than [mostChars], or has more than [mostRun] characters of one element, comment or text, which the parser would hold at once.
 * [offsetMin] is the phone's offset from UTC at a time, since a GPX file says only UTC. Nothing of it is ever written in a message.
 */
internal class TripGpxReader(
    private val offsetMin: (Long) -> Int,
    private val geoid: TripGeoid = TripGeoid.phone,
    private val mostChars: Long = MOST_CHARS,
    private val mostRun: Int = MOST_RUN,
    private val onTrack: (TripGpxTrack) -> Unit,
) {
    private var untimed = false
    private var lacking = false

    /** Throws when [from] is not a file that can be read. */
    fun read(from: InputStream): TripGpxRead {
        val text = PushbackReader(Guarded(decoded(from.buffered()), mostChars, mostRun))
        val first = text.read()
        if (first >= 0 && first != BYTE_ORDER_MARK) text.unread(first)
        val factory = SAXParserFactory.newInstance().apply { isNamespaceAware = true }
        val reader = factory.newSAXParser().xmlReader
        val handler = Handler()
        reader.contentHandler = handler
        reader.entityResolver = handler
        // Not every parser has it: the text is watched for a declaration in any case ([Guarded]).
        runCatching { reader.setProperty("http://xml.org/sax/properties/lexical-handler", handler) }
        reader.parse(InputSource(text))
        check(handler.isGpx)
        return TripGpxRead(untimed, lacking)
    }

    /** The text of the file, in one of the encodings that are read ([READ]); a byte that is none of its characters ends the reading, and no name comes in spoilt. */
    private fun decoded(from: BufferedInputStream): Reader {
        from.mark(HEAD_BYTES)
        val head = ByteArray(HEAD_BYTES)
        var had = 0
        while (had < head.size) had += from.read(head, had, head.size - had).takeIf { it > 0 } ?: break
        from.reset()
        val named = DECLARED.find(String(head, 0, had, Charsets.ISO_8859_1))?.groupValues?.get(1)
        val charset = if (named == null) Charsets.UTF_8 else READ.firstOrNull { it.name().equals(named, ignoreCase = true) } ?: throw SAXException()
        return InputStreamReader(from, charset.newDecoder())
    }

    /** The text of a file as long as it may be a GPX file. */
    private class Guarded(from: Reader, private var left: Long, private val mostRun: Int) : FilterReader(from) {
        private var tail = ""
        private var run = 0

        /** What ends the comment or the instruction that the text is in, where a "<" opens nothing; null outside them. */
        private var until: String? = null
        private var last = ""

        override fun read(into: CharArray, at: Int, size: Int): Int {
            val had = super.read(into, at, size)
            if (had <= 0) return had
            left -= had
            if (left < 0) throw TripsTooMuch()
            for (i in at until at + had) count(into[i])
            val seen = tail + String(into, at, had)
            check(seen.indexOf('\u0000') < 0 && REFUSED.none { seen.contains(it, ignoreCase = true) })
            tail = seen.takeLast(LONGEST_REFUSED)
            return had
        }

        /** How long the piece of text is since the last thing that the parser may let go of. */
        private fun count(one: Char) {
            if (++run > mostRun) throw TripsTooMuch()
            last = if (last.length < OPENS) last + one else last.substring(1) + one
            val end = until
            when {
                end != null -> if (last.endsWith(end)) {
                    until = null
                    run = 0
                }
                last.endsWith("<!--") -> until = "-->"
                last.endsWith("<?") -> until = "?>"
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
            const val OPENS = 4
        }
    }

    private inner class Handler : DefaultHandler2() {
        var isGpx = false
            private set
        private val path = ArrayList<String>()
        private var track: Track? = null
        private val words = StringBuilder()
        private var lat: Double? = null
        private var lon: Double? = null
        private var height: Double? = null
        private var time: Long? = null

        override fun startDTD(name: String?, publicId: String?, systemId: String?) = throw SAXException()

        override fun resolveEntity(publicId: String?, systemId: String?): InputSource = InputSource(StringReader(""))

        override fun resolveEntity(name: String?, publicId: String?, baseURI: String?, systemId: String?): InputSource = resolveEntity(publicId, systemId)

        override fun startElement(uri: String?, localName: String, qName: String?, attributes: Attributes) {
            check(path.size < MOST_DEPTH)
            if (path.isEmpty()) isGpx = localName == "gpx"
            path += localName
            words.setLength(0)
            when (localName) {
                "trk" -> track = Track()
                "trkseg" -> track?.broken = true
                "trkpt" -> {
                    lat = attributes.getValue("lat")?.toDoubleOrNull()?.takeIf { abs(it) <= MOST_LAT }
                    lon = attributes.getValue("lon")?.toDoubleOrNull()?.takeIf { abs(it) <= MOST_LON }
                    height = null
                    time = null
                }
            }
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
                localName == "name" && under == "trk" -> track?.name = text
                localName == "ele" && under == "trkpt" -> height = text.toDoubleOrNull()
                localName == "time" && under == "trkpt" -> time = timeOf(text)
                localName == "trkpt" -> point()
                localName == "trk" -> {
                    track?.end()
                    track = null
                }
            }
        }

        private fun point() {
            val of = track ?: return
            val north = lat ?: return
            val east = lon ?: return
            val at = time
            if (at == null) of.untimed++ else of.add(at, north, east, height)
        }
    }

    private inner class Track {
        var name = ""
        var broken = false
        var untimed = 0
        private var startMs = 0L
        private var last: TripPoint? = null
        private val records = ByteArrayOutputStream()
        private var count = 0

        fun add(atMs: Long, lat: Double, lon: Double, height: Double?) {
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
                altitudeHalfM = over?.let { (it * 2).roundToInt() },
            )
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
                write(TripPoint(TripKind.MOVE, part(from.tMs, to.tMs), part(from.latE7, to.latE7), part(from.lonE7, to.lonE7), altitudeHalfM = heightThere))
            }
        }

        private fun write(record: TripRecord) {
            if (count >= MOST_RECORDS) {
                lacking = true
                return
            }
            count++
            records.write(TripFormat.record(record))
        }

        fun end() {
            if (last == null) {
                if (untimed > 0) this@TripGpxReader.untimed = true
                return
            }
            onTrack(TripGpxTrack(startMs, if (DATE_ALONE.matches(name)) "" else name, records.toByteArray()))
        }
    }

    private companion object {
        /** A day of a ride a second is under 20 million characters. */
        const val MOST_CHARS = 64L shl 20
        const val MOST_RECORDS = 700_000
        const val MOST_RUN = 256 * 1024
        const val HEAD_BYTES = 256
        val DECLARED = Regex("""^<\?xml[^>]*?\sencoding\s*=\s*["']([^"']*)["']""")
        val READ = listOf(Charsets.UTF_8, Charsets.US_ASCII, Charsets.ISO_8859_1, Charset.forName("windows-1252"))
        const val MOST_DEPTH = 32
        const val MOST_WORDS = 2_000
        const val MOST_BETWEEN_MS = 60_000
        const val MOST_LAT = 90.0
        const val MOST_LON = 180.0
        const val E7 = 1e7
        const val BYTE_ORDER_MARK = 0xFEFF
        val ALTITUDES = -1_000.0..10_000.0

        /** What REau itself calls a trip with no name: it is not to become its name. */
        val DATE_ALONE = Regex("""\d{4}-\d\d-\d\d \d\d[:h]\d\d( \(\d+\))?""")

        fun timeOf(text: String): Long? = runCatching { OffsetDateTime.parse(text).toInstant().toEpochMilli() }
            .recoverCatching { LocalDateTime.parse(text).toInstant(ZoneOffset.UTC).toEpochMilli() }.getOrNull()
    }
}
