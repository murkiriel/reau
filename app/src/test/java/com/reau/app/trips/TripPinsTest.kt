package com.reau.app.trips

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.Instant
import java.util.zip.ZipInputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

private val START = Instant.parse("2026-12-01T12:00:00Z").toEpochMilli()
private val NOW = START + 86_400_000L

/** The waypoints of an opened GPX file: their name, which is anybody's text, their file, whose they are, and what brings them, takes them away and sends them on. */
class TripPinsTest {
    @get:Rule val folder = TemporaryFolder()
    private lateinit var store: TripStore

    @Before
    fun setUp() {
        store = TripStore(folder.newFolder("trips")) { -180 }
    }

    private fun gpx(body: String) = """<?xml version="1.0" encoding="UTF-8"?><gpx version="1.1" xmlns="http://www.topografix.com/GPX/1/1">$body</gpx>"""

    /** A ride of a minute going north from [lat], about 900 m, on the meridian 20. */
    private fun track(lat: Double = 10.0, fromS: Int = 0, timed: Boolean = true) = "<trk><trkseg>" + (0 until 60).joinToString("") { i ->
        val time = if (timed) "<time>${Instant.ofEpochMilli(START + (fromS + i) * 1_000L)}</time>" else ""
        """<trkpt lat="${lat + i * 0.000135}" lon="20">$time</trkpt>"""
    } + "</trkseg></trk>"

    private fun wpt(lat: Double, lon: Double = 20.0, name: String = "", time: String = "") =
        """<wpt lat="$lat" lon="$lon">""" + (if (time.isEmpty()) "" else "<time>$time</time>") + (if (name.isEmpty()) "" else "<name>$name</name>") + "</wpt>"

    private fun open(text: String) = openGpx({ ByteArrayInputStream(text.toByteArray()) }, { -180 }, NOW)

    private fun taken(text: String): Long {
        assertEquals(1, store.takeIn(open(text).offers).added)
        return store.ids().first()
    }

    private val file get() = gpx(wpt(10.001, name = "Mirante", time = "2026-12-01T12:00:10Z") + wpt(10.2, name = "Casa &amp; cia") + track())

    @Test
    fun `a name keeps no character that is not seen or that turns the text around, and is cut`() {
        val bidi = "\u202Eab\u2066c\u200Bd\u0007e\u009Bf\uFEFF"
        assertEquals("abcdef", TripPin.clean(bidi))
        assertEquals("a b c", TripPin.clean("  a\n\t b\u2028\u00a0c  "))
        assertEquals("half of a pair", "x", TripPin.clean("x\uD800"))
        assertEquals(TripNote.NAME_MOST, TripPin.clean("a".repeat(500)).length)
        assertEquals("never cut in the middle of a pair", "a" + "🏍".repeat((TripNote.NAME_MOST - 1) / 2), TripPin.clean("a" + "🏍".repeat(90)))
    }

    @Test
    fun `a waypoint comes back from its line, and what is damaged or no place on the Earth does not`() {
        for (pin in listOf(TripPin(100_000_000, -200_000_000), TripPin(1, 2, START, "Serra 🏍"))) assertEquals(pin, TripPin.read(pin.line()))
        assertEquals("TripPin", TripPin(1, 2, name = "Casa").toString())
        assertNull(TripPin.read("1 910000000 0 - "))
        assertNull(TripPin.read("1 0 1810000000 - "))
        assertNull(TripPin.read("2 0 0 - "))
        assertNull(TripPin.read("lixo"))
        assertEquals("a file of a copy is anybody's too", "ab", TripPin.read("1 0 0 - " + "a\u202Eb".encodeToByteArray().joinToString("") { "%02x".format(it) })!!.name)
        assertNull(TripPin.of(91.0, 0.0, null, ""))
        assertNull(TripPin.of(0.0, 181.0, null, ""))
        assertNull(TripPin.of(Double.NaN, 0.0, null, ""))
        assertNull(TripPin.of(null, 0.0, null, ""))
        assertNull("a time that no trip may have", TripPin.of(0.0, 0.0, -5, "")!!.atMs)
    }

    @Test
    fun `the file of a trip takes no more than its most, and one with none is not there`() {
        val pins = List(TripPins.MOST_OF_TRIP + 3) { TripPin(it, 0, null, "a".repeat(60)) }
        assertTrue(store.pins.write(7, pins))
        assertEquals(TripPins.MOST_OF_TRIP, store.pins.of(7).size)
        assertTrue(File(folder.root, "trips/7.pins").length() <= TripPins.MOST_BYTES)
        assertTrue(store.pins.write(7, emptyList()))
        assertFalse(File(folder.root, "trips/7.pins").exists())
        // Lines that read as waypoints, up to past the most.
        val line = TripPin(1, 2, null, "a".repeat(60)).line() + "\n"
        File(folder.root, "trips/8.pins").writeText(line.repeat(TripPins.MOST_BYTES / line.length + 1))
        assertEquals("one past the most is not read", emptyList<TripPin>(), store.pins.of(8))
    }

    @Test
    fun `an opened file gives its waypoints with its trip, with name and with or without time, and far off the way too`() {
        val opened = open(file)
        assertFalse(opened.incomplete)
        val pins = opened.offers.single().pins
        assertEquals(listOf("Mirante", "Casa & cia"), pins.map { it.name })
        assertEquals(listOf(START + 10_000, null), pins.map { it.atMs })
        assertEquals(102_000_000, pins[1].latE7)
        assertEquals("one within a track is no waypoint", 0, open(gpx("<trk><wpt lat=\"1\" lon=\"2\"/>" + track().removePrefix("<trk>"))).offers.single().pins.size)
    }

    @Test
    fun `a file cut or broken in the middle keeps the waypoints read before that`() {
        val whole = gpx(wpt(10.001, name = "Mirante") + track(10.0) + track(11.0, fromS = 3_600))
        for (text in listOf(whole.dropLast(200), gpx(wpt(10.001, name = "Mirante") + track() + "<trk></wrong>"))) {
            val opened = open(text)
            assertTrue(opened.incomplete)
            assertEquals(listOf("Mirante"), opened.offers.single().pins.map { it.name })
        }
    }

    @Test
    fun `a file of waypoints alone imports nothing and says so`() {
        val opened = open(gpx(wpt(1.0) + wpt(1.1)))
        assertEquals(TripRefusal.POINTS_ONLY, opened.refused)
        assertTrue(opened.offers.isEmpty())
    }

    @Test
    fun `with several trips in a file each waypoint goes with the nearest of them`() {
        val opened = open(gpx(wpt(10.0005, name = "south") + wpt(11.0005, name = "north") + wpt(12.0, name = "past") + track(10.0) + track(11.0, fromS = 3_600)))
        assertEquals(listOf(listOf("south"), listOf("north", "past")), opened.offers.map { offer -> offer.pins.map { it.name } })
    }

    @Test
    fun `past the most of a file or of a trip the rest is left, and it is said`() {
        val many = (0..TripPins.MOST_OF_FILE).joinToString("") { wpt(10.0 + it * 1e-6) }
        val opened = open(gpx(many + track()))
        assertTrue(opened.incomplete)
        assertEquals(TripPins.MOST_OF_TRIP, opened.offers.single().pins.size)
        assertTrue("one that is no place", open(gpx(wpt(99.0) + track())).incomplete)
    }

    @Test
    fun `a copy reads no waypoint from a GPX file`() {
        val read = TripGpxReader({ -180 }) {}.read(ByteArrayInputStream(file.toByteArray()))
        assertTrue(read.loose)
        assertTrue(read.pins.isEmpty())
    }

    @Test
    fun `they are kept on import, once, and go with the trip that is erased`() {
        val id = taken(file)
        assertEquals(2, store.pins.of(id).size)
        assertTrue(store.bytes() > File(folder.root, "trips/$id.trip").length())
        File(folder.root, "trips/$id.pins").delete()
        assertEquals(1, store.takeIn(open(file).offers).had)
        assertEquals("taken in before they were kept, it gets them", 2, store.pins.of(id).size)
        assertTrue(store.erase(id))
        assertEquals(emptyList<String>(), File(folder.root, "trips").list().orEmpty().filter { ".pins" in it })
        taken(file)
        assertTrue(store.eraseAll())
        assertEquals(emptyList<String>(), File(folder.root, "trips").list().orEmpty().filter { ".pins" in it })
    }

    @Test
    fun `what the end of the app left with no trip goes at the first tidying, and never what comes ahead of its trip`() {
        val id = taken(file)
        val dir = File(folder.root, "trips")
        File(dir, "5.pins").writeText(TripPin(1, 2).line())
        File(dir, "6.pins.new").writeText("half")
        File(dir, "lixo.pins").writeText("")
        val again = TripStore(dir) { -180 }
        again.entries()
        assertEquals(listOf("$id.pins"), dir.list().orEmpty().filter { ".pins" in it })
        // One that is coming in has them before its file, whether or not the list was read before.
        val other = TripStore(dir) { -180 }
        assertTrue(other.pins.write(9, listOf(TripPin(1, 2))))
        other.entries()
        assertTrue(File(dir, "9.pins").isFile)
    }

    private fun entries(zip: ByteArray): Map<String, String> = ZipInputStream(ByteArrayInputStream(zip)).use { from ->
        generateSequence { from.nextEntry }.associate { it.name to from.readBytes().decodeToString() }
    }

    @Test
    fun `a copy takes them and brings them back`() {
        val id = taken(file)
        val copy = ByteArrayOutputStream().also { TripCopy(store).write(it) }.toByteArray()
        assertTrue("reau/$id.pins" in entries(copy))
        val other = TripStore(folder.newFolder("other")) { -180 }
        val back = TripCopy(other).read({ ByteArrayInputStream(copy) })
        assertEquals(1, back.added)
        assertFalse(back.lacking)
        assertEquals(store.pins.of(id), other.pins.of(id))
    }

    @Test
    fun `a shared GPX has them before the track, escaped, with a time and a name only when they had one, and never one in a hidden area`() {
        val id = taken(gpx(wpt(10.001, name = "a &lt;b&gt; &amp;", time = "2026-12-01T12:00:10Z") + wpt(10.2) + wpt(10.0, name = "home") + track()))
        fun sent(meters: Int) = ByteArrayOutputStream().also { TripExport(store, meters).write(store.entry(id)!!, it) }.toString()
        val all = sent(0)
        assertTrue(all, " <wpt lat=\"10.0010000\" lon=\"20.0000000\"><time>2026-12-01T12:00:10Z</time><name>a &lt;b&gt; &amp;</name></wpt>\n" in all)
        assertTrue(all, " <wpt lat=\"10.2000000\" lon=\"20.0000000\"></wpt>\n" in all)
        assertTrue(all.lastIndexOf("</wpt>") < all.indexOf("<trk>"))
        val hidden = sent(100)
        assertFalse(hidden, "home" in hidden)
        assertTrue(hidden, "10.2000000" in hidden)
    }

    @Test
    fun `the copy's GPX files have them, each and all together, and bringing it back doubles none`() {
        val south = taken(gpx(wpt(10.001, name = "south") + track(10.0)))
        taken(gpx(wpt(11.001, name = "north") + track(11.0, fromS = 3_600)))
        val copy = ByteArrayOutputStream().also { TripCopy(store).write(it) }.toByteArray()
        val files = entries(copy).filterKeys { it.endsWith(".gpx") }
        val all = files.getValue("$ALL_TRIPS.gpx")
        assertTrue(all, "south" in all && "north" in all && all.lastIndexOf("</wpt>") < all.indexOf("<trk>"))
        assertEquals(2, files.filterKeys { it != "$ALL_TRIPS.gpx" }.values.count { Regex("<wpt ").findAll(it).count() == 1 })
        val other = TripStore(folder.newFolder("other")) { -180 }
        assertEquals(2, TripCopy(other).read({ ByteArrayInputStream(copy) }).added)
        assertEquals(store.pins.of(south), other.pins.of(south))
        assertEquals(0, TripCopy(other).read({ ByteArrayInputStream(copy) }).added)
        assertEquals(1, other.pins.of(south).size)
    }

    @Test
    fun `a waypoint of a moment that is not seen goes with no time only when something of the way is hidden`() {
        val id = taken(gpx(wpt(10.004, name = "in", time = "2026-12-01T12:00:30Z") + wpt(10.2, name = "out", time = "2026-12-01T15:00:00Z") + track()))
        fun sent(meters: Int) = ByteArrayOutputStream().also { TripExport(store, meters).write(store.entry(id)!!, it) }.toString()
        val all = sent(0)
        assertTrue("nothing hidden: as the file had it", "<time>2026-12-01T15:00:00Z</time><name>out</name>" in all)
        val hidden = sent(100)
        assertTrue(hidden, "<time>2026-12-01T12:00:30Z</time><name>in</name>" in hidden)
        assertTrue(hidden, " <wpt lat=\"10.2000000\" lon=\"20.0000000\"><name>out</name></wpt>\n" in hidden)
    }

    @Test
    fun `nor does one of a trip with no times whose time falls, by chance, within the hours it was given`() {
        val id = taken(gpx(wpt(10.001, name = "south", time = "${Instant.ofEpochMilli(NOW + 10_000)}") + track(10.0, timed = false)))
        val one = ByteArrayOutputStream().also { TripExport(store, 0).write(store.entry(id)!!, it) }.toString()
        assertTrue(one, "<name>south</name>" in one)
        assertFalse(one, "<time>" in one)
    }

    @Test
    fun `of several paths only the points looked at are held, and each waypoint goes where it did`() {
        val paths = listOf(way(100), way(100, east = 300), way(-100))
        val pins = listOf(TripPin(100_010_000, 200_000_000), TripPin(100_020_000, 200_180_000), TripPin(99_990_000, 200_000_000))
        val long = List(3) { p -> List(20_000) { i -> paths[p][i * paths[p].size / 20_000] } }
        val looked = long.map { it.lookedAmong(long.size) }
        assertTrue(looked.all { it.size == 10_000 / 3 })
        assertEquals(pinsByPath(pins, long), pinsByPath(pins, looked))
        val opening = File("src/main/java/com/reau/app/trips/TripOpening.kt").readText()
        assertTrue("offer.reading().points.lookedAmong(offers.size).also { alive() }" in opening)
    }

    @Test
    fun `a trip with no times sends its waypoints with none, alone or among others`() {
        val id = taken(gpx(wpt(10.001, name = "south", time = "2026-12-01T12:00:10Z") + track(10.0, timed = false)))
        assertTrue(store.entry(id)!!.untimed)
        assertEquals("kept as it came", START + 10_000, store.pins.of(id).single().atMs)
        taken(gpx(wpt(11.001, name = "north", time = "2026-12-01T13:00:10Z") + track(11.0, fromS = 3_600)))
        val one = ByteArrayOutputStream().also { TripExport(store, 0).write(store.entry(id)!!, it) }.toString()
        assertTrue(one, "<name>south</name>" in one)
        assertFalse(one, "<time>" in one)
        val all = entries(ByteArrayOutputStream().also { TripExport(store, 0).writeZip(store.entries(), it) }.toByteArray()).getValue("$ALL_TRIPS.gpx")
        assertTrue(all, " <wpt lat=\"10.0010000\" lon=\"20.0000000\"><name>south</name></wpt>\n" in all)
        assertTrue(all, "<time>2026-12-01T13:00:10Z</time><name>north</name>" in all)
    }

    @Test
    fun `the zip of several trips has them in each file and all in the one of all`() {
        taken(gpx(wpt(10.001, name = "south") + track(10.0)))
        taken(gpx(wpt(11.001, name = "north") + track(11.0, fromS = 3_600)))
        val zip = entries(ByteArrayOutputStream().also { TripExport(store, 0).writeZip(store.entries(), it) }.toByteArray())
        val all = zip.getValue("$ALL_TRIPS.gpx")
        assertTrue("south" in all && "north" in all && all.lastIndexOf("</wpt>") < all.indexOf("<trk>"))
        assertEquals(2, zip.filterKeys { it != "$ALL_TRIPS.gpx" }.values.count { "<wpt " in it })
    }

    /** A way from 10 N 20 E, a point a second, each [north] and [east] past the one before, in 1e-7 of a degree. */
    private fun way(north: Int, east: Int = 0) = (0..600).map { TripPoint(TripKind.MOVE, it * 1_000, 100_000_000 + it * north, 200_000_000 + it * east) }

    /** Whether a waypoint [offE7] north of the end of [points] is drawn; 10,000 of it are some 111 m. */
    private fun drawn(points: List<TripPoint>, offE7: Int) = nearPins(points, listOf(TripPin(points.last().latE7 + offE7, points.last().lonE7))).isNotEmpty()

    @Test
    fun `those within half of the larger side of the path are drawn, at the moment of it nearest to them`() {
        // About 9 km going north: half of it is 4.5 km.
        val points = way(1_350)
        val near = TripPin(points[300].latE7, 200_100_000)
        val far = TripPin(110_000_000, 200_000_000)
        val edge = TripPin(points.last().latE7 + 396_000, 200_000_000)
        val past = TripPin(points.last().latE7 + 414_000, 200_000_000)
        val found = nearPins(points, listOf(near, far, edge, past))
        assertEquals(listOf(near.latE7, edge.latE7), found.map { it.latE7 })
        assertTrue("${found[0].tMs}", found[0].tMs in 299_000..301_000)
        assertEquals(600_000, found[1].tMs)
        assertTrue(nearPins(emptyList(), listOf(near)).isEmpty())
    }

    @Test
    fun `the larger side counts, whichever way the path goes, never less than a kilometre nor more than fifty`() {
        // About 9 km going east.
        val east = way(0, 1_370)
        assertTrue(drawn(east, 396_000))
        assertFalse(drawn(east, 414_000))
        // About 100 m long: a kilometre all the same.
        val short = way(15)
        assertTrue(drawn(short, 81_000))
        assertFalse(drawn(short, 99_000))
        // About 300 km long: no more than fifty.
        val long = way(45_000)
        assertTrue(drawn(long, 4_400_000))
        assertFalse(drawn(long, 4_600_000))
    }
}
