package com.reau.app.trips

import java.io.ByteArrayInputStream
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** A GPX file of anybody, read into trips: what is in it that cannot be one is refused or passed over, and said. */
class TripGpxReaderTest {
    private val tracks = ArrayList<TripGpxTrack>()

    private fun read(text: String, mostChars: Long = 1L shl 20): TripGpxRead = read(text.toByteArray(), mostChars)

    private fun read(bytes: ByteArray, mostChars: Long = 1L shl 20, mostRun: Int = 1 shl 18): TripGpxRead =
        TripGpxReader({ -180 }, most = TripGpxReader.Most(chars = mostChars, run = mostRun)) { tracks += it }.read(ByteArrayInputStream(bytes))

    private fun gpx(body: String) = """<?xml version="1.0" encoding="UTF-8"?><gpx version="1.1" xmlns="http://www.topografix.com/GPX/1/1">$body</gpx>"""

    /** A point every [stepS] seconds, about 15 m further north each second. */
    private fun points(count: Int, fromS: Int = 0, stepS: Int = 1) = (0 until count).joinToString("") { i ->
        val s = fromS + i * stepS
        """<trkpt lat="${10 + s * 0.000135}" lon="20"><ele>100</ele><time>${Instant.ofEpochMilli(START + s * 1_000L)}</time></trkpt>"""
    }

    private fun track(body: String, name: String = "") = "<trk>${if (name.isEmpty()) "" else "<name>$name</name>"}<trkseg>$body</trkseg></trk>"

    private fun records(track: TripGpxTrack) = (0 until track.records.size / TripFormat.RECORD_BYTES).mapNotNull { TripFormat.record(track.records, it * TripFormat.RECORD_BYTES) }

    private fun pointsOf(track: TripGpxTrack) = records(track).filterIsInstance<TripPoint>()

    @Test
    fun `each track is a trip, with its name, the phone's clock and its points`() {
        val read = read(gpx("<metadata><name>x</name></metadata>" + track(points(50), "Serra &amp; mar") + track(points(50, fromS = 1_000))))
        assertEquals(false to false, read.untimed to read.lacking)
        assertEquals(listOf("Serra & mar", ""), tracks.map { it.name })
        assertEquals(listOf(START, START + 1_000_000L), tracks.map { it.startMs })
        assertEquals(TripOffset(0, -180), records(tracks[0]).first())
        assertEquals(50, pointsOf(tracks[0]).size)
        val over = TripGeoid.phone.undulation(10.0, 20.0)
        assertEquals("kept as trips keep it, over the ellipsoid", Math.round((100 + over) * 2).toInt(), pointsOf(tracks[0]).first().altitudeHalfM)
    }

    /** A minute a second apart at 15 m/s, with what [said] adds to each point. */
    private fun speeds(said: (Int) -> String): List<TripPoint> {
        tracks.clear()
        read(gpx(track((0 until 60).joinToString("") { points(1, fromS = it).replace("</trkpt>", said(it) + "</trkpt>") })))
        return pointsOf(tracks.single())
    }

    @Test
    fun `a speed that the file says is read, of the point itself or of what a program adds to it`() {
        val garmin = """<extensions><g:TrackPointExtension xmlns:g="http://www.garmin.com/xmlschemas/TrackPointExtension/v2"><g:speed>15.5</g:speed></g:TrackPointExtension></extensions>"""
        for (said in listOf("<speed>15.5</speed>", "<speed>15,5</speed>", "<extensions><speed>15.5</speed></extensions>", garmin)) {
            assertEquals(said, setOf(1_550), speeds { said }.map { it.speedCms }.toSet())
        }
        assertEquals("only where it is said", listOf(1_500, null, 1_500), speeds { if (it == 1) "" else "<speed>15</speed>" }.take(3).map { it.speedCms })
        assertEquals("none that no bike has", listOf(1_500, null, null), speeds { if (it == 1) "<speed>-1</speed>" else if (it == 2) "<speed>71</speed>" else "<speed>15</speed>" }.take(3).map { it.speedCms })
        val told = speeds { "<extensions><ele>900</ele><time>2020-01-01T00:00:00Z</time></extensions>" }
        assertEquals("what is added is no height and no time of the point", speeds { "" }, told)
        assertEquals("with none said there is none", setOf(null), speeds { "" }.map { it.speedCms }.toSet())
    }

    @Test
    fun `speeds in another unit, or a zero in each point, are as if they were not there, and the rest is as it was`() {
        val silent = speeds { "" }
        for (said in listOf("54", "33.6", "29.2", "0")) assertEquals(said, silent, speeds { "<speed>$said</speed>" })
        assertEquals("a fifth off is of the GPS", setOf(1_800), speeds { "<speed>18</speed>" }.map { it.speedCms }.toSet())
    }

    @Test
    fun `a speed that no bike has is not taken, even where the way would have room for it`() {
        fun fast(said: Int): Set<Int?> {
            tracks.clear()
            read(gpx(track((0 until 60).joinToString("") { s ->
                """<trkpt lat="${10 + s * 0.000594}" lon="20"><time>${Instant.ofEpochMilli(START + s * 1_000L)}</time><speed>$said</speed></trkpt>"""
            })))
            return pointsOf(tracks.single()).map { it.speedCms }.toSet()
        }
        assertEquals(setOf(6_900), fast(69))
        assertEquals(setOf(null), fast(72))
    }

    @Test
    fun `a point that goes back in time is left out`() {
        read(gpx(track(points(5) + points(1, fromS = 2) + points(2, fromS = 5))))
        assertEquals(listOf(0, 1_000, 2_000, 3_000, 4_000, 5_000, 6_000), pointsOf(tracks.single()).map { it.tMs })
    }

    private fun named(encoding: String, name: String) = gpx(track(points(5), name)).replace("encoding=\"UTF-8\"", "encoding=\"$encoding\"")

    @Test
    fun `a file is read in the encoding that it names, and no name comes in spoilt`() {
        for (encoding in listOf("ISO-8859-1", "windows-1252", "iso-8859-1")) read(named(encoding, "São João").toByteArray(Charsets.ISO_8859_1))
        read(named("UTF-8", "São João").toByteArray())
        assertEquals(List(4) { "São João" }, tracks.map { it.name })
        for (bytes in listOf(
            named("UTF-8", "São João").toByteArray(Charsets.ISO_8859_1),
            gpx(track(points(5), "São")).substringAfter("?>").toByteArray(Charsets.ISO_8859_1),
            named("US-ASCII", "São").toByteArray(Charsets.ISO_8859_1),
            named("EBCDIC-CP-US", "x").toByteArray(),
        )) assertThrows(Exception::class.java) { read(bytes) }
        assertEquals(4, tracks.size)
    }

    @Test
    fun `no element, comment or text that would be held at once may be huge`() {
        val long = "x".repeat(2_000)
        for (body in listOf("<a b=\"$long\"/>", "<!--$long-->", "<!--${"<a>".repeat(700)}-->", "<?p ${"<".repeat(2_000)}?>", "<desc>$long</desc>")) {
            assertThrows(body.take(9), TripsTooMuch::class.java) { read(gpx(body).toByteArray(), mostRun = 1_000) }
        }
        read(gpx("<!-- a comment -->".repeat(500) + track(points(200))).toByteArray(), mostRun = 1_000)
        assertEquals(200, pointsOf(tracks.single()).size)
    }

    @Test
    fun `a byte order mark is passed over, and the name that REau gives one with no name is no name`() {
        read("\uFEFF" + gpx(track(points(5), "2026-12-29 07:10")))
        read(gpx(track(points(5), "2026-12-29 07h10 (2)")))
        assertEquals(listOf("", ""), tracks.map { it.name })
    }

    @Test
    fun `a segment after the first is a way that nobody saw`() {
        read(gpx("<trk><trkseg>${points(5)}</trkseg><trkseg>${points(5, fromS = 100)}</trkseg></trk>"))
        assertEquals(listOf(5), pointsOf(tracks.single()).withIndex().filter { it.value.kind == TripKind.JUMP }.map { it.index })
    }

    @Test
    fun `places far apart in time, on the way, are joined by a straight line`() {
        read(gpx(track(points(3, stepS = 40))))
        val points = pointsOf(tracks.single())
        assertEquals(80_000, points.last().tMs)
        assertTrue(points.zipWithNext().all { (a, b) -> b.tMs - a.tMs <= TripRules.LOST_MS })
    }

    @Test
    fun `points with no time, or going back in it, are passed over and the first are said`() {
        val bare = """<trkpt lat="1" lon="2"/>"""
        assertTrue(read(gpx(track(bare + bare))).untimed)
        assertEquals(0, tracks.size)
        read(gpx(track(points(5, fromS = 100) + points(1) + bare)))
        assertEquals(5, pointsOf(tracks.single()).size)
    }

    @Test
    fun `a place that is nowhere is passed over`() {
        val time = "<time>${Instant.ofEpochMilli(START)}</time>"
        read(gpx(track("""<trkpt lat="91" lon="0">$time</trkpt><trkpt lat="0" lon="181">$time</trkpt><trkpt lat="x" lon="0">$time</trkpt><trkpt lat="NaN" lon="0">$time</trkpt>""")))
        assertEquals(0, tracks.size)
    }

    @Test
    fun `a document type or an entity is refused, wherever it is and however it is written`() {
        val bomb = """<!DOCTYPE gpx [<!ENTITY a "aaaaaaaaaa"><!ENTITY b "&a;&a;&a;">]><gpx><trk><name>&b;</name></trk></gpx>"""
        val outside = """<!doctype gpx SYSTEM "file:///etc/passwd"><gpx/>"""
        val late = gpx("<!--" + "x".repeat(20_000) + "--><!ENTITY a 'b'>")
        for (text in listOf(bomb, outside, late)) assertThrows(Exception::class.java) { read(text) }
        assertThrows("nor in another alphabet", Exception::class.java) { read(bomb.toByteArray(Charsets.UTF_16)) }
        assertEquals(0, tracks.size)
    }

    /** By the watch on the text itself, which not every parser has an equal of: what the parser says is another exception. The declaration falls on each place a chunk may be cut at. */
    @Test
    fun `a declaration after a comment, wherever it falls, is refused`() {
        val sound = gpx(track(points(5)))
        val head = sound.substringBefore("<gpx")
        val rest = sound.removePrefix(head)
        for (fill in 1..1_100) {
            val comment = "<!--" + "x".repeat(fill) + "--><!--y-->"
            read(head + comment + rest)
            val whole = tracks.size
            assertThrows("$fill", IllegalStateException::class.java) { read("$head$comment<!DOCTYPE gpx>$rest") }
            assertEquals(whole, tracks.size)
        }
    }

    @Test
    fun `what is no GPX file, is cut short, is too deep or too long is refused`() {
        for (text in listOf("", "hello", "<kml/>", gpx(track(points(5))).dropLast(30), gpx("<a>".repeat(100) + "</a>".repeat(100)))) {
            assertThrows(text.take(20), Exception::class.java) { read(text) }
        }
        assertThrows(Exception::class.java) { read(gpx(track(points(500))), mostChars = 1_000) }
    }

    @Test
    fun `a point weeks after the first is no part of its trip`() {
        val late = """<trkpt lat="10" lon="20"><time>${Instant.ofEpochMilli(START + 30 * 86_400_000L)}</time></trkpt>"""
        val read = read(gpx(track(points(5) + late)))
        assertTrue(read.lacking)
        assertEquals(5, pointsOf(tracks.single()).size)
    }

    private companion object {
        const val START = 1_774_105_200_000L
    }

    @Test
    fun `the most is of each track, and of the file in all, so that a file of years of trips is read`() {
        val many = gpx((0 until 8).joinToString("") { track(points(40, fromS = it * 1_000)) })
        val one = track(points(40)).length.toLong()
        fun read(most: TripGpxReader.Most) = TripGpxReader({ 0 }, most = most) { tracks += it }.read(ByteArrayInputStream(many.toByteArray()))
        read(TripGpxReader.Most(chars = one + 1_500))
        assertEquals(8, tracks.size)
        for ((what, most) in listOf(
            "a track" to TripGpxReader.Most(chars = one - 1_500), "in all" to TripGpxReader.Most(all = many.length - 1L), "tracks" to TripGpxReader.Most(tracks = 7),
        )) assertThrows(what, TripsTooMuch::class.java) { read(most) }
    }

    @Test
    fun `a file of all the trips is left at its mark when asked, and read when not`() {
        val text = gpx("<metadata><keywords>${TripGpx.TOGETHER}</keywords></metadata>" + track(points(5)))
        fun read(pass: Boolean) = TripGpxReader({ 0 }) { tracks += it }.read(ByteArrayInputStream(text.toByteArray()), pass)
        assertTrue(read(pass = true).passed)
        assertEquals(0, tracks.size)
        assertTrue(!read(pass = false).passed)
        assertEquals(1, tracks.size)
    }
}
