package com.reau.app.trips

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.Instant
import java.util.zip.ZipInputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Trips as they go out of REau, from their files to one GPX: what is hidden is in no part of it, not in a time, not in a name, and not in the trip beside it. */
class TripExportTest {
    @get:Rule val folder = TemporaryFolder()
    private lateinit var dir: File
    private lateinit var store: TripStore

    @Before
    fun setUp() {
        dir = folder.newFolder("trips")
        store = TripStore(dir) { BRAZIL }
    }

    /** From [from] to [to] metres to the north, and [east] metres to the east, of a made-up place, at 15 m/s, from [fromS] seconds after the start on. */
    private fun ride(from: Int, to: Int, east: Int = 0, fromS: Int = 0) = (0..(to - from) / 15).map { i ->
        TripPoint(TripKind.MOVE, (fromS + i) * 1_000, 100_000_000 + (from + i * 15) * 90, 200_000_000 + east * 91, 1_500, altitudeHalfM = 200)
    }

    /** A trip's file; the phone's clock is [clock] minutes ahead of UTC, and from each time of [turns] on, as they say. */
    private fun file(startMs: Long, points: List<TripPoint>, clock: Int = BRAZIL, turns: Map<Int, Int> = emptyMap(), note: TripNote = TripNote()): TripEntry {
        val bytes = ByteArrayOutputStream()
        bytes.write(TripFormat.header(TripHeader(clock)))
        val records = listOf(TripOffset(0, clock)) + (points + turns.map { (at, minutes) -> TripOffset(at, minutes) }).sortedBy { if (it is TripPoint) it.tMs * 2 + 1 else (it as TripOffset).tMs * 2 }
        for (record in records) bytes.write(TripFormat.record(record))
        store.fileOf(startMs).writeBytes(bytes.toByteArray())
        if (!note.isEmpty) assertTrue(store.notes.write(startMs, note))
        return store.entries().single { it.id == startMs }
    }

    /** The files of the zip of [trips], by their names, in their order. */
    private fun files(vararg trips: TripEntry, meters: Int = 0): Pair<TripExport.Written, Map<String, String>> {
        val out = ByteArrayOutputStream()
        val written = TripExport(store, meters).writeZip(trips.toList(), out)
        val files = ZipInputStream(ByteArrayInputStream(out.toByteArray())).use { zip -> generateSequence { zip.nextEntry }.associate { it.name to zip.readBytes().decodeToString() } }
        return written to files
    }

    /** The text of all of them, one after the other. */
    private fun export(vararg trips: TripEntry, meters: Int = 0): Pair<TripExport.Written, String> = files(*trips, meters = meters).let { it.first to it.second.filterKeys { name -> name != "$ALL_TRIPS.gpx" }.values.joinToString("") }

    private fun times(gpx: String) = Regex("<time>(.*?)</time>").findAll(gpx).map { Instant.parse(it.groupValues[1]).toEpochMilli() }.toList()
    private fun names(gpx: String) = Regex("<name>(.*?)</name>").findAll(gpx).map { it.groupValues[1] }.toList()
    private fun places(gpx: String) = Regex("""lat="(.*?)" lon="(.*?)"""").findAll(gpx).map { it.groupValues[1].toDouble() to it.groupValues[2].toDouble() }.toList()
    private fun sent(trip: TripEntry, meters: Int) = store.read(trip.id)!!.let { TripSent.of(trip, it, TripHiding(TripHiding.endsOf(it.points), meters)) }

    @Test
    fun `with nothing to hide the whole trip goes, called as the rider does, and its note does not`() {
        val points = ride(0, 6_000)
        val (written, gpx) = export(file(NOON, points, note = TripNote("Serra & mar é à beira", "segredo")))
        assertEquals(listOf("2026-03-21") to 0, written.days to written.left)
        assertEquals(listOf("Serra &amp; mar é à beira"), names(gpx))
        assertEquals(points.map { NOON + it.tMs }, times(gpx))
        assertFalse("segredo" in gpx)
    }

    @Test
    fun `one with no name is called by the first moment that is seen, by the clock of where it was`() {
        val trip = file(NOON, ride(0, 6_000))
        assertEquals(listOf("2026-03-21 12:00"), names(export(trip).second))
        val (_, gpx) = export(trip, meters = 1_000)
        val first = times(gpx).first()
        assertTrue("some minutes of it are hidden", first - NOON in 60_000L..200_000L)
        val minute = (first - NOON) / 60_000
        assertEquals("nothing says when it began", listOf("2026-03-21 12:0$minute"), names(gpx))
        assertFalse(gpx.contains(Instant.ofEpochMilli(NOON).toString()))
    }

    @Test
    fun `the day is that of the first moment seen, not the one before, when it began`() {
        val midnight = NOON + 12 * 3_600_000L
        val trip = file(midnight - 30_000, ride(0, 6_000))
        assertEquals("2026-03-21", sent(trip, 0)!!.day)
        assertEquals("2026-03-22", sent(trip, 1_000)!!.day)
        assertEquals("REau_2026-03-22.zip", export(trip, meters = 1_000).first.fileName)
        assertTrue(sent(trip, 1_000)!!.name.startsWith("2026-03-22 00:0"))
    }

    @Test
    fun `each end has the clock of where it was`() {
        val trip = file(NOON, ride(0, 6_000), turns = mapOf(200_000 to BRAZIL - 60))
        val whole = sent(trip, 0)!!
        assertEquals(listOf(BRAZIL, BRAZIL - 60), listOf(whole.startOffsetMin, whole.endOffsetMin))
        assertEquals(listOf(NOON, NOON + 400_000), listOf(whole.startMs, whole.endMs))
        val part = sent(trip, 500)!!
        assertTrue(part.startMs > NOON + 30_000 && part.endMs < NOON + 370_000)
        assertEquals("the end is hidden, and what is seen still goes past the change", BRAZIL - 60, part.endOffsetMin)
        val early = file(NOON + DAY_MS, ride(0, 6_000), turns = mapOf(20_000 to 60))
        assertEquals("the clock changed in what is hidden", 60, sent(early, 500)!!.startOffsetMin)
        val strange = file(NOON + 2 * DAY_MS, ride(0, 6_000), clock = 30_000)
        assertEquals("no clock of a damaged file breaks it", "2026-04-13", sent(strange, 0)!!.day)
    }

    @Test
    fun `several go in one zip, a file each, the oldest first, and what one hides the others hide too`() {
        val fromHome = file(NOON, ride(0, 9_000))
        val byHome = file(NOON - DAY_MS, ride(-9_000, 9_000, east = 100), note = TripNote("Passa perto"))
        val far = file(NOON + DAY_MS, ride(40_000, 49_000))
        val (written, gpx) = export(far, fromHome, byHome, meters = 500)
        assertEquals(listOf("2026-03-20", "2026-03-21", "2026-03-22"), written.days)
        assertEquals(3, names(gpx).size)
        assertEquals("Passa perto", names(gpx)[0])
        val home = store.read(fromHome.id)!!.points.first()
        assertTrue(places(gpx).all { (lat, lon) -> TripGeo.meters(lat, lon, home.lat, home.lon) >= 500 })
        val alone = export(byHome, meters = 500).second
        assertTrue("alone it hides its own ends and no other", places(alone).any { (lat, lon) -> TripGeo.meters(lat, lon, home.lat, home.lon) < 200 })
        assertEquals("REau_2026-03-20_2026-03-22.zip", written.fileName)
    }

    @Test
    fun `one with nothing left to be seen, or that cannot be read, is left out and counted`() {
        val good = file(NOON, ride(0, 9_000))
        val short = file(NOON + DAY_MS, ride(0, 900))
        val gone = file(NOON + 2 * DAY_MS, ride(0, 9_000)).also { store.fileOf(it.id).delete() }
        val newer = good.copy(id = 5, readable = false)
        val (written, gpx) = export(good, short, gone, newer, meters = 1_000)
        assertEquals(1 to 3, written.days.size to written.left)
        assertEquals(1, names(gpx).size)
        val (none, empty) = export(short, meters = 1_000)
        assertEquals(0 to 1, none.days.size to none.left)
        assertNull("with nothing in it there is no file to send", none.fileName)
        assertEquals("and no file at all is in the zip", "", empty)
        assertNull(sent(short, 1_000))
    }

    @Test
    fun `a point out of its time, at the end of a damaged file, does not take the place of where the trip ended`() {
        val points = ride(0, 9_000)
        val stray = points[10].copy(latE7 = 150_000_000)
        val trip = file(NOON, points)
        store.fileOf(trip.id).appendBytes(TripFormat.record(stray))
        assertEquals("the file has it at its end", stray.latE7, store.read(trip.id)!!.points.last().latE7)
        assertEquals(listOf(points.first().latE7, points.last().latE7), TripHiding.endsOf(store.read(trip.id)!!.points).map { it.latE7 })
        val last = points.last()
        val gpx = export(store.entries().single(), meters = 1_000).second
        assertTrue(places(gpx).all { (lat, lon) -> TripGeo.meters(lat, lon, last.lat, last.lon) >= 1_000 })
        assertEquals(emptyList<TripPoint>(), TripHiding.endsOf(emptyList()))
    }

    @Test
    fun `each file of the zip is called by the name of its trip and when it began, and no two the same`() {
        val named = file(NOON, ride(0, 6_000), note = TripNote("Trabalho"))
        val bare = file(NOON + DAY_MS, ride(0, 6_000))
        val twin = file(NOON + 5_000, ride(0, 6_000), note = TripNote("trabalho"))
        val names = files(bare, twin, named).second.keys.toList()
        assertEquals(listOf("All trips.gpx", "Trabalho 2026-03-21 12h00.gpx", "trabalho 2026-03-21 12h00 (2).gpx", "2026-03-22 12h00.gpx"), names)
    }

    @Test
    fun `one trip alone goes as one GPX file`() {
        val trip = file(NOON, ride(0, 6_000))
        val out = ByteArrayOutputStream()
        val written = TripExport(store, meters = 0).write(trip, out)
        assertEquals("REau_2026-03-21.gpx", written.fileName)
        val gpx = out.toString("UTF-8")
        assertEquals(1, Regex("<trk>").findAll(gpx).count())
        // All of it is in the stream when write returns: the end of the file is what a buffer left unflushed would keep.
        assertTrue(gpx.takeLast(200), gpx.endsWith("</trk>\n</gpx>\n"))
        assertEquals("every point, the last one too", ride(0, 6_000).size, times(gpx).size)
    }

    @Test
    fun `it stops before the next trip when nobody waits for it any more`() {
        val trips = (0..4).map { file(NOON + it * DAY_MS, ride(0, 3_000)) }
        for (reads in 0..9) {
            var left = reads
            val export = TripExport(store, meters = 200) { if (left-- == 0) throw InterruptedException() }
            assertThrows(InterruptedException::class.java) { export.writeZip(trips, ByteArrayOutputStream()) }
            assertEquals("asked before each read, and never after it said no", -1, left)
        }
        var asked = 0
        TripExport(store, meters = 0) { asked++ }.writeZip(trips, ByteArrayOutputStream())
        assertEquals("with nothing to hide: two to know that there are two, each for the file of all, and each for its own", 12, asked)
    }

    @Test
    fun `hundreds of trips go in no time`() {
        val ride = ride(0, 30_000)
        val trips = (0 until 150).map { i -> file(NOON + i * DAY_MS, ride.map { it.copy(latE7 = it.latE7 + i * 2_700_000, lonE7 = it.lonE7 + i * 11) }) }
        val started = System.nanoTime()
        val (written, _) = export(*trips.toTypedArray(), meters = 500)
        assertEquals(150, written.days.size)
        assertTrue("${(System.nanoTime() - started) / 1_000_000} ms", System.nanoTime() - started < 30_000_000_000)
    }

    @Test
    fun `no text of it says who or when`() {
        val sent = sent(file(NOON, ride(0, 6_000), note = TripNote("Serra")), 500)!!
        assertTrue(sent.toString().startsWith("com.reau.app.trips.TripSent@"))
        assertTrue(export(file(NOON + DAY_MS, ride(0, 6_000))).first.toString().startsWith("com.reau.app.trips.TripExport\$Written@"))
    }

    private companion object {
        /** 2026-03-21, 12:00 in the clock of [BRAZIL]. */
        const val NOON = 1_774_105_200_000L
        const val DAY_MS = 86_400_000L
        const val BRAZIL = -180
    }
}
