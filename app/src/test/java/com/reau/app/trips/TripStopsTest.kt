package com.reau.app.trips

import java.io.ByteArrayOutputStream
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** The places of a trip as its page lists them, and what the rider does with them there: their order, how far each is, their names, and taking one away and back. */
class TripStopsTest {
    @get:Rule val folder = TemporaryFolder()
    private lateinit var rig: TripRig
    private val store get() = rig.store

    @Before
    fun setUp() {
        rig = TripRig(File(folder.root, "trips"))
        rig.dir.mkdirs()
    }

    /** A ride of [seconds] with a mark at each of the [at] seconds; the id of the trip. */
    private fun rode(seconds: Int = 120, vararg at: Int = intArrayOf(40, 80)): Long {
        rig.turnOn(TripRig.DASH)
        var had = 0
        for (moment in at) {
            rig.ride(moment - had)
            had = moment
            assertEquals(TripMarked.MARKED, rig.recorder.mark().how)
        }
        rig.ride(seconds - had).turnOff()
        rig.clock.pass(2 * TripRules.PAUSE_MS)
        return store.ids().first()
    }

    private fun stops(id: Long): TripStops = tripStops(store.entry(id)!!, store.read(id)!!.points, store.marksOf(id), store.pins.of(id))

    private fun points(id: Long) = store.read(id)!!.points

    private fun pin(point: TripPoint, name: String = "", atMs: Long? = null) = TripPin(point.latE7, point.lonE7, atMs, name)

    private fun farFrom(point: TripPoint) = TripPin(point.latE7, point.lonE7 + 20_000_000, null, "Far")

    @Test
    fun `places go in the order of the way, each with how far the trip had gone there`() {
        val id = rode()
        val way = points(id)
        // The last is written first: the way, not the file, says the order.
        store.pins.write(id, listOf(pin(way[way.size - 2], "Near the end"), pin(way[2], "Near the start")))
        val stops = stops(id)
        assertEquals(listOf("Near the start", "", "", "Near the end"), stops.onWay.map { it.name })
        val far = stops.onWay.map { it.meters!! }
        assertEquals(far.sorted(), far)
        assertTrue(far.first() < far.last() && far.last() <= store.entry(id)!!.totals.meters)
        // The same rules as the totals: the sum up to a moment.
        val moment = (stops.onWay[1].atMs!! - id).toInt()
        val sum = TripSum()
        way.filter { it.tMs <= moment }.forEach(sum::add)
        assertEquals(sum.totals.meters, stops.onWay[1].meters)
        assertEquals(stops.onWay.map { it.onPath }, stops.flags)
        // Each at its moment, which is what gives it its height on the drawing in three dimensions.
        assertEquals((stops.onWay[1].atMs!! - id).toInt(), stops.onWay[1].onPath!!.tMs)
        assertTrue(stops.off.isEmpty())
    }

    @Test
    fun `a waypoint too far from the path is listed apart, with no number, distance or place on the drawing`() {
        val id = rode()
        store.pins.write(id, listOf(farFrom(points(id).first())))
        val stops = stops(id)
        assertEquals(2, stops.onWay.size)
        assertEquals(listOf("Far"), stops.off.map { it.name })
        assertNull(stops.off.single().meters)
        assertNull(stops.off.single().onPath)
        assertEquals(2, stops.flags.size)
    }

    @Test
    fun `the hour of a waypoint is said only when it is of the ride, and never of a trip with no times`() {
        val id = rode(at = intArrayOf())
        val at = points(id)[10]
        store.pins.write(id, listOf(pin(at, "of the ride", id + 20_000), pin(at, "of another day", id - 86_400_000)))
        val stops = stops(id)
        assertEquals(id + 20_000, stops.onWay.first { it.name == "of the ride" }.atMs)
        assertNull(stops.onWay.first { it.name == "of another day" }.atMs)
        val untimed = store.entry(id)!!.copy(untimed = true)
        assertTrue(tripStops(untimed, points(id), emptyList(), store.pins.of(id)).onWay.all { it.atMs == null })
    }

    @Test
    fun `with no path the places are listed all the same, with no distance`() {
        val id = rode()
        val stops = tripStops(store.entry(id)!!, emptyList(), store.marksOf(id), listOf(TripPin(1, 2, null, "A")))
        assertEquals(3, stops.onWay.size)
        assertTrue(stops.onWay.all { it.meters == null })
        assertTrue(stops.off.isEmpty())
    }

    @Test
    fun `only the one mark of a short trip keeps it in the list`() {
        val short = rode(seconds = 5, at = intArrayOf(3))
        assertTrue(stops(short).keepsTrip)
        val long = rode(at = intArrayOf(40))
        assertFalse(stops(long).keepsTrip)
    }

    @Test
    fun `a mark is named and unnamed, cut to the most of a name, and what cannot be read stays`() {
        val id = rode()
        val file = File(rig.dir, TripMarksFile.NAME)
        val later = "2 something a later REau wrote"
        file.appendText("$later\n")
        val first = stops(id).onWay.first()
        assertTrue(store.nameStop(id, first, "  Lookout\n" + "x".repeat(90)))
        val name = store.marksOf(id).first().name
        assertTrue(name.startsWith("Lookout x"))
        assertEquals(TripNote.NAME_MOST, name.length)
        assertTrue(later in file.readText())
        assertTrue(store.nameStop(id, stops(id).onWay.first(), ""))
        assertEquals("", store.marksOf(id).first().name)
        assertFalse("none of that moment", store.marks.rename(1L, "x"))
        assertTrue(later in file.readText())
    }

    @Test
    fun `a mark taken away comes back as it was, and the trip stays`() {
        val id = rode()
        assertTrue(store.nameStop(id, stops(id).onWay.first(), "Lookout"))
        val named = stops(id).onWay.first()
        assertTrue(store.dropStop(id, named))
        assertEquals(1, store.marksOf(id).size)
        assertTrue(store.fileOf(id).isFile)
        assertTrue(store.restoreStop(id, named))
        assertEquals(listOf("Lookout", ""), store.marksOf(id).map { it.name })
        store.erase(id)
        assertFalse("its trip is gone", store.restoreStop(id, named))
    }

    @Test
    fun `a waypoint is named, taken away and brought back, and lines of another version stay`() {
        val id = rode(at = intArrayOf())
        val way = points(id)
        store.pins.write(id, listOf(pin(way[2], "One"), pin(way[20], "Two")))
        val file = File(rig.dir, "$id${TripPins.EXTENSION}")
        val later = "2 something a later REau wrote"
        file.appendText("$later\n")
        assertTrue(store.nameStop(id, stops(id).onWay.first(), "Bridge\u200E\tcafe"))
        assertEquals(listOf("Bridge cafe", "Two"), store.pins.of(id).map { it.name })
        assertTrue(later in file.readText())
        // Longer than a line takes: cut, and not a line that nothing reads.
        assertTrue(store.nameStop(id, stops(id).onWay.first(), "y".repeat(300)))
        assertEquals(TripNote.NAME_MOST, store.pins.of(id).first().name.length)
        assertTrue(store.nameStop(id, stops(id).onWay.first(), "Bridge cafe"))
        val named = stops(id).onWay.first()
        assertTrue(store.dropStop(id, named))
        assertEquals(listOf("Two"), store.pins.of(id).map { it.name })
        assertFalse("already gone", store.dropStop(id, named))
        assertTrue(store.restoreStop(id, named))
        assertEquals(setOf("Bridge cafe", "Two"), store.pins.of(id).map { it.name }.toSet())
        assertTrue(later in file.readText())
    }

    @Test
    fun `the last waypoint takes the file with it, and comes back`() {
        val id = rode(at = intArrayOf())
        store.pins.write(id, listOf(pin(points(id)[2], "One")))
        val only = stops(id).onWay.single()
        assertTrue(store.dropStop(id, only))
        assertFalse(File(rig.dir, "$id${TripPins.EXTENSION}").exists())
        assertTrue(store.restoreStop(id, only))
        assertEquals("One", store.pins.of(id).single().name)
    }

    @Test
    fun `the names given go in the GPX file that is shared, and nothing of a hidden place`() {
        val id = rode(seconds = 300, at = intArrayOf(20, 150))
        val way = points(id)
        store.pins.write(id, listOf(pin(way[3], "hidden pin"), pin(way[way.size / 2], "seen pin")))
        for (stop in stops(id).onWay) assertTrue(store.nameStop(id, stop, if (stop.meters!! < 500) "hidden ${stop.mark != null}" else "seen ${stop.mark != null}"))
        val out = ByteArrayOutputStream()
        TripExport(store, meters = 500, placeName = { "Marked place $it" }).write(store.entry(id)!!, out)
        val gpx = out.toString()
        assertTrue("seen true" in gpx && "seen false" in gpx)
        assertFalse("hidden" in gpx)
    }

    @Test
    fun `the names go along when trips are joined and separated, and in a copy and back`() {
        val first = rode(at = intArrayOf(40))
        rig.clock.pass(TripRules.PAUSE_MS)
        val second = rode(at = intArrayOf(40))
        for ((id, name) in listOf(first to "One", second to "Two")) assertTrue(store.nameStop(id, stops(id).onWay.single(), name))
        assertTrue(TripEditor(store, null).edit(TripEdit.Join(first, second)))
        assertEquals(listOf("One", "Two"), stops(first).onWay.map { it.name })
        assertTrue(TripEditor(store, null).edit(TripEdit.Separate(first, fromStart = true)))
        assertEquals(listOf("One"), stops(first).onWay.map { it.name })
        assertEquals(listOf("Two"), stops(second).onWay.map { it.name })
        val copy = ByteArrayOutputStream()
        TripCopy(store).write(copy)
        val other = TripStore(File(folder.root, "other"), offsetMin = { -180 })
        TripCopy(other).read({ copy.toByteArray().inputStream() })
        assertEquals(listOf("One", "Two"), other.marks.all().map { it.name })
    }

    @Test
    fun `nothing of a place is in a text`() {
        val id = rode()
        val stops = stops(id)
        assertEquals("TripStops", stops.toString())
        assertEquals("TripStop", stops.onWay.first().toString())
    }
}
