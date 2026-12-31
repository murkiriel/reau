package com.reau.app.trips

import android.content.Intent
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A file opened from another app, which may be anything: what of it is shown, and why the rest is not. */
class TripOpeningTest {
    private fun open(bytes: ByteArray) = openGpx({ ByteArrayInputStream(bytes) }, { -180 }, NOW)

    private fun open(text: String) = open(text.toByteArray())

    private fun gpx(body: String) = """<?xml version="1.0" encoding="UTF-8"?><gpx version="1.1" xmlns="http://www.topografix.com/GPX/1/1">$body</gpx>"""

    /** [count] points a second apart, about 15 m further north each; with no time when [timed] is false for one. */
    private fun points(count: Int, fromS: Int = 0, tag: String = "trkpt", timed: (Int) -> Boolean = { true }) = (0 until count).joinToString("") { i ->
        val s = fromS + i
        val time = if (timed(i)) "<time>${Instant.ofEpochMilli(START + s * 1_000L)}</time>" else ""
        """<$tag lat="${10 + s * 0.000135}" lon="20"><ele>100</ele>$time</$tag>"""
    }

    private fun track(body: String, name: String = "") = "<trk>${if (name.isEmpty()) "" else "<name>$name</name>"}<trkseg>$body</trkseg></trk>"

    @Test
    fun `a track with times is offered as received, with its hours, its name and its numbers`() {
        val opened = open(gpx(track(points(60), "Serra")))
        assertNull(opened.refused)
        assertFalse(opened.incomplete)
        val trip = opened.offers.single().entry
        assertEquals(START, trip.id)
        assertEquals("Serra", trip.note.name)
        assertEquals(true to false, trip.received to trip.untimed)
        assertEquals(59_000, trip.totals.totalMs)
        assertEquals(TripOffset(0, -180), TripFormat.record(opened.offers.single().records, 0))
    }

    @Test
    fun `a track with no times is offered as untimed, named by when it was opened, and measured by its places`() {
        val trip = open(gpx(track(points(60) { false }, "Volta"))).offers.single().entry
        assertEquals(NOW, trip.id)
        assertEquals(true to true, trip.received to trip.untimed)
        assertTrue("${trip.totals.meters}", trip.totals.meters in 870..900)
        assertEquals("no speed was read, so none is made", 0, trip.totals.topCms)
    }

    @Test
    fun `the times of an untimed one go by the distance, and no far places make a stretch with no GPS`() {
        val far = """<rtept lat="10" lon="20"/><rtept lat="10.5" lon="20"/><rtept lat="10.5" lon="20.5"/>"""
        val offer = open(gpx("<rte><name>Rota</name>$far</rte>")).offers.single()
        val points = offer.reading().points
        assertTrue(points.size > 300)
        assertTrue(points.zipWithNext().all { (a, b) -> b.tMs - a.tMs <= TripRules.LOST_MS && TripStretch.between(a, b) == TripStretch.MOVING })
        val whole = TripGeo.meters(points.first(), points[points.size / 2]) // half the way there
        assertTrue(whole > 40_000)
        val meters = offer.entry.totals.meters
        assertTrue("$meters", meters in 109_000..111_500)
        assertEquals("at a steady pace", meters / TripBarePath.PACE_MPS, points.last().tMs / 1_000.0, 20.0)
        assertEquals("Rota", offer.entry.note.name)
    }

    @Test
    fun `the line that Garmin keeps under a route's point is followed`() {
        val line = """<rtept lat="10" lon="20"><extensions><gpxx:RoutePointExtension xmlns:gpxx="http://www.garmin.com/xmlschemas/GpxExtensions/v3">""" +
            """<gpxx:rpt lat="10" lon="20.01"/><gpxx:rpt lat="10.01" lon="20.01"/></gpxx:RoutePointExtension></extensions></rtept><rtept lat="10.01" lon="20"/>"""
        val meters = open(gpx("<rte>$line</rte>")).offers.single().entry.totals.meters
        // Three sides of a square of some 1.1 km, and not the one straight side between the two points of the route.
        assertTrue("$meters", meters in 3_100..3_400)
    }

    @Test
    fun `a new segment of an untimed track is not ridden nor counted`() {
        val two = "<trk><trkseg>${points(20) { false }}</trkseg><trkseg>${points(20, fromS = 2_000) { false }}</trkseg></trk>"
        val offer = open(gpx(two)).offers.single()
        assertTrue(offer.entry.totals.meters < 700)
        assertEquals(1, offer.reading().points.count { it.kind == TripKind.JUMP })
    }

    @Test
    fun `a file with some times is taken for one with them when most of its places have one`() {
        val mostly = open(gpx(track(points(60) { it % 3 != 0 }))).offers.single().entry
        assertFalse(mostly.untimed)
        val few = open(gpx(track(points(60) { it % 3 == 0 }))).offers.single().entry
        assertTrue(few.untimed)
        val half = open(gpx(track(points(60) { it % 2 == 0 }))).offers.single().entry
        assertFalse("half is not most of them without", half.untimed)
    }

    @Test
    fun `several tracks and routes are offered each on its own, with ids of their own`() {
        val opened = open(gpx(track(points(30)) + track(points(30) { false }) + "<rte>${points(30, tag = "rtept") { false }}</rte>"))
        assertEquals(listOf(START, NOW + 1, NOW + 2), opened.offers.map { it.entry.id })
    }

    @Test
    fun `UTF-16, a prefix on the marks, a comma for the decimals and GPX 1_0 are read`() {
        val plain = gpx(track(points(40), "São"))
        for (charset in listOf(Charsets.UTF_16, Charsets.UTF_16LE)) {
            val marked = if (charset == Charsets.UTF_16LE) byteArrayOf(-1, -2) else ByteArray(0)
            assertEquals("$charset", "São", open(marked + plain.replace("UTF-8", "UTF-16").toByteArray(charset)).offers.single().entry.note.name)
        }
        val comma = plain.replace(Regex("""(lat|lon)="(\d+)\.(\d+)"""), "$1=\"$2,$3")
        assertTrue(comma != plain)
        assertEquals(open(plain).offers.single().entry.totals, open(comma).offers.single().entry.totals)
        val old = """<gpx:gpx version="1.0" xmlns:gpx="http://www.topografix.com/GPX/1/0"><gpx:trk><gpx:trkseg>${points(40, tag = "gpx:trkpt").replace("ele>", "gpx:ele>").replace("time>", "gpx:time>")}</gpx:trkseg></gpx:trk></gpx:gpx>"""
        assertEquals(39_000, open(old).offers.single().entry.totals.totalMs)
    }

    @Test
    fun `what is no GPX file is said to be none, whatever it is called`() {
        val binary = ByteArray(5_000) { (it * 37 % 256).toByte() }
        val zip = byteArrayOf('P'.code.toByte(), 'K'.code.toByte(), 3, 4) + binary
        for (bytes in listOf(ByteArray(0), binary, zip, "hello".toByteArray(), "<kml><Document/></kml>".toByteArray(), "<html><body>x</body></html>".toByteArray())) {
            assertEquals(TripRefusal.NOT_GPX, open(bytes).refused)
        }
        assertEquals("no document type of its own", TripRefusal.NOT_GPX, open("""<!DOCTYPE gpx [<!ENTITY a "a">]><gpx/>""").refused)
    }

    /** [head], and then [filler] with no end; [read] is how much of it was asked for. */
    private class Endless(head: String, filler: String) : InputStream() {
        private val head = head.toByteArray()
        private val filler = filler.toByteArray()
        var read = 0L
            private set

        override fun read(): Int {
            val at = read++
            return (if (at < head.size) head[at.toInt()] else filler[((at - head.size) % filler.size).toInt()]).toInt() and 0xFF
        }

        override fun read(into: ByteArray, at: Int, size: Int): Int {
            for (i in at until at + size) into[i] = read().toByte()
            return size
        }
    }

    @Test
    fun `an enormous file that is no GPX is left after its first bytes`() {
        for (from in listOf(Endless("\u0000\u0001", "\u0000"), Endless("<kml>", "<a></a>"), Endless("plain text ", "and more of it "))) {
            assertEquals(TripRefusal.NOT_GPX, openGpx({ from }, { 0 }, NOW).refused)
            assertTrue("${from.read}", from.read < 100_000)
        }
    }

    @Test
    fun `the limit is of the whole file, not of each of its tracks`() {
        // Each track is far under it, and there are fewer of them than are taken.
        val from = Endless("<gpx>", "<trk>" + "<a></a>".repeat(100_000) + "</trk>")
        assertEquals(TripRefusal.TOO_LARGE, openGpx({ from }, { 0 }, NOW).refused)
        assertTrue("${from.read}", from.read <= MOST_OPENED_CHARS + 1_000_000)
    }

    @Test
    fun `an enormous GPX is larger than what is opened, and so is one with too many tracks`() {
        val from = Endless("<gpx><trk><trkseg>", "<trkpt lat=\"1\" lon=\"2\"/>")
        assertEquals(TripRefusal.TOO_LARGE, openGpx({ from }, { 0 }, NOW).refused)
        assertTrue("${from.read}", from.read <= MOST_OPENED_CHARS + 100_000)
        assertEquals(TripRefusal.TOO_LARGE, open(gpx("<trk/>".repeat(MOST_OPENED_TRACKS + 1))).refused)
        assertNull(open(gpx("<trk/>".repeat(MOST_OPENED_TRACKS - 1) + track(points(30)))).refused)
    }

    @Test
    fun `loose points, no track, a short one and a cut file each say what they are`() {
        assertEquals(TripRefusal.POINTS_ONLY, open(gpx("""<wpt lat="1" lon="2"/><wpt lat="1.1" lon="2"/>""")).refused)
        assertEquals(TripRefusal.NO_PATH, open(gpx("<metadata/>")).refused)
        assertEquals(TripRefusal.SHORT, open(gpx(track(points(5)))).refused)
        assertEquals(TripRefusal.BROKEN, open(gpx(track(points(60))).dropLast(40)).refused)
        val cut = open(gpx(track(points(60)) + track(points(60, fromS = 500))).dropLast(40))
        assertEquals(1, cut.offers.size)
        assertTrue("the whole track is shown, and that not all was read is said", cut.incomplete)
    }

    @Test
    fun `a file that cannot be had is said so, and no error leaves`() {
        assertEquals(TripRefusal.UNREADABLE, openGpx({ null }, { 0 }, NOW).refused)
        assertEquals(TripRefusal.UNREADABLE, openGpx({ throw SecurityException("content://x/secret") }, { 0 }, NOW).refused)
        assertEquals(TripRefusal.UNREADABLE, openGpx({ throw IllegalArgumentException() }, { 0 }, NOW).refused)
        val breaks = object : InputStream() {
            override fun read(): Int = throw IOException()
        }
        assertEquals(TripRefusal.UNREADABLE, openGpx({ breaks }, { 0 }, NOW).refused)
    }

    @Test
    fun `only a content address that is not REau's own is read, and not one given back by the recent apps`() {
        fun takes(scheme: String?, authority: String?, flags: Int = 0) = TripOpenIntent.takes(flags, scheme, authority, "com.reau.app")
        assertTrue(takes("content", "media"))
        assertTrue(takes("content", "com.reau.apparel.files"))
        assertFalse(takes("file", ""))
        assertFalse(takes("file", "media"))
        assertFalse(takes("http", "example.org"))
        assertFalse(takes(null, null))
        assertFalse(takes("content", "com.reau.app.fileprovider"))
        assertFalse(takes("content", "10@com.reau.app.fileprovider"))
        assertFalse(takes("content", "com.reau.app"))
        assertFalse(takes("content", "media", Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY))
    }

    private companion object {
        const val START = 1_774_105_200_000L
        const val NOW = 1_800_000_000_000L
    }
}
