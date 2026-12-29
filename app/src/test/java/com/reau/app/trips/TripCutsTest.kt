package com.reau.app.trips

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * What somebody with several files of one trip can work out: each test sends some of them, cut or joined between, and looks for a second square around the place that is hidden, or for a point too near it.
 */
class TripCutsTest {
    @get:Rule val folder = TemporaryFolder()
    private lateinit var store: TripStore
    private var next = 0L

    @Before
    fun setUp() {
        store = TripStore(folder.newFolder("trips")) { 0 }
    }

    /** A point a second at 15 m/s in straight lines through [through], in metres east and north of a made-up place. */
    private fun ride(vararg through: Pair<Int, Int>, fromS: Int = 0): List<TripPoint> {
        val places = arrayListOf(through.first().let { it.first.toDouble() to it.second.toDouble() })
        for ((a, b) in through.toList().zipWithNext()) {
            val steps = maxOf(1, (hypot(b.first - a.first.toDouble(), b.second - a.second.toDouble()) / 15).toInt())
            for (i in 1..steps) places += a.first + (b.first - a.first) * i.toDouble() / steps to a.second + (b.second - a.second) * i.toDouble() / steps
        }
        return places.mapIndexed { i, (east, north) -> point((fromS + i) * 1_000, east, north) }
    }

    private fun point(tMs: Int, east: Double, north: Double): TripPoint {
        val lon = 20.0 + east / (TripGeo.DEGREE_M * cos(Math.toRadians(LAT)))
        return TripPoint(TripKind.MOVE, tMs, Math.round((LAT + north / TripGeo.DEGREE_M) * 1e7).toInt(), Math.round(lon * 1e7).toInt(), 1_500)
    }

    private fun records(points: List<TripPoint>): ByteArray {
        val bytes = ByteArrayOutputStream()
        for (record in listOf<TripRecord>(TripOffset(0, 0)) + points) bytes.write(TripFormat.record(record))
        return bytes.toByteArray()
    }

    private fun file(points: List<TripPoint>, id: Long = ++next * DAY + FakeClock.NOON): Long {
        store.fileOf(id).writeBytes(TripFormat.header(TripHeader(0)) + records(points))
        return id
    }

    private fun points(id: Long) = store.read(id)!!.points

    /** What the share page does, and what a tap on a picture or a video adds: the points that left. */
    private fun send(id: Long, meters: Int): List<TripPoint> {
        val plan = store.cuts.plan(mapOf(id to TripHiding.endsOf(points(id))), meters)
        val seen = plan.hiding.of(points(id))
        assertTrue(plan.keep())
        return seen?.parts?.flatten().orEmpty()
    }

    private fun gpx(meters: Int, vararg ids: Long): List<Pair<Double, Double>> {
        val out = ByteArrayOutputStream()
        TripExport(store, meters).write(ids.map { store.entry(it)!! }, out)
        return Regex("""lat="(.*?)" lon="(.*?)"""").findAll(out.toString("UTF-8")).map { it.groupValues[1].toDouble() to it.groupValues[2].toDouble() }.toList()
    }

    /** The squares that an observer may learn: each has its own side, and two around one place narrow it down. */
    private fun sides(id: Long) = store.cuts.of(id).filter { it.side > 0 }.map { it.side }

    private fun near(points: List<TripPoint>, place: TripPoint) = points.minOfOrNull { TripGeo.meters(it, place) } ?: Double.MAX_VALUE

    private val line get() = ride(0 to 0, 0 to 12_000)

    @Test
    fun `a picture, a video and a GPX of one trip are cut at the same points`() {
        val id = file(line)
        val picture = send(id, 500)
        assertEquals(picture, send(id, 500))
        assertEquals(picture.map { it.lat to it.lon }, gpx(500, id))
        assertEquals(listOf(500, 500), sides(id))
    }

    @Test
    fun `every distance after the first is a circle around the same middle, whatever the order`() {
        for (first in listOf(161, 500, 2_000, 3_219)) {
            // Each on its own, or the square that the one before gave to the very same points would be this one's.
            store.eraseAll()
            val id = file(line)
            send(id, first)
            val kept = store.cuts.of(id)
            for (meters in listOf(2_000, 161, 1_000, 3_219, 200, 500)) {
                val seen = send(id, meters)
                for (end in listOf(line.first(), line.last())) assertTrue("$first then $meters", near(seen, end) >= meters)
                // Each cut is at one radius from the middle of the first square: the side of that one plus the distance picked now.
                for ((cut, from) in kept.zip(listOf(seen.first(), seen.last()))) {
                    val middle = TripHiding.awayFromSquare(cut, TripCut.at(from))
                    val radius = (first * sqrt(0.5) + meters) * 1.01
                    assertTrue("$first then $meters: $middle for $radius", abs(middle - radius) <= 16)
                }
            }
            assertEquals("no other square came of it", kept, store.cuts.of(id))
        }
    }

    @Test
    fun `without what is kept two distances would give two squares, which is what it is for`() {
        val id = file(line)
        val coarse = TripHiding(listOf(line.first()), 1_000).of(line)!!.first
        send(id, 500)
        assertNotEquals(coarse, send(id, 1_000).first())
    }

    @Test
    fun `an end that the recorder took further after it left stays hidden`() {
        val id = file(ride(0 to 0, 0 to 3_000))
        send(id, 500)
        val was = points(id).last()
        // The stop was short, and the ride goes on in the same file, past what was its end.
        file(ride(0 to 0, 0 to 3_000) + ride(0 to 3_000, 0 to 9_000, fromS = 900).drop(1), id)
        assertTrue(near(send(id, 500), was) >= 500)
        assertTrue(near(send(id, 200), was) >= 200)
    }

    @Test
    fun `both parts of a cut trip hide where the whole one started and ended, shared before the cut or not`() {
        for (sentBefore in listOf(true, false)) {
            // From home to the north, back past home, and away to the south.
            val whole = ride(0 to 0, 0 to 4_000, 2_000 to 4_000, 2_000 to 200, -100 to 200, -100 to -6_000)
            val id = file(whole)
            if (sentBefore) send(id, 500)
            assertTrue(TripEditor(store, null).edit(TripEdit.Cut(id, 300_000)))
            val (second, first) = store.ids().filter { it >= id }.take(2)
            val seen = send(second, 500)
            assertTrue("$sentBefore", seen.isNotEmpty() && near(seen, whole.first()) >= 500)
            assertTrue(near(send(first, 500), whole.first()) >= 500)
            assertTrue("one square for one place", (sides(first) + sides(second)).distinct() == listOf(500))
            store.eraseAll()
        }
    }

    @Test
    fun `the two parts fix one square for the place that both have, even with two distances`() {
        val id = file(line)
        assertTrue(TripEditor(store, null).edit(TripEdit.Cut(id, 400_000)))
        val (second, first) = store.ids()
        send(first, 200)
        send(second, 1_000)
        val home = TripCut.at(line.first())
        assertEquals(listOf(200), store.cuts.of(second).filter { it.side > 0 && it.isAt(home) }.map { it.side })
    }

    @Test
    fun `a part that ends by where the whole one started takes the square of that place, not one more`() {
        // Out to the north, home again, and away to the east: cut as the bike is at home.
        val whole = ride(0 to 0, 0 to 4_000, 0 to 30, 9_000 to 30)
        val id = file(whole)
        assertTrue(TripEditor(store, null).edit(TripEdit.Cut(id, whole.indexOfLast { it.lon == whole.first().lon } * 1_000)))
        val (second, first) = store.ids()
        send(first, 200)
        send(second, 1_000)
        val home = TripCut.at(whole.first())
        assertEquals(listOf(200), store.cuts.of(second).filter { it.side > 0 && it.covers(home) }.map { it.side })
    }

    @Test
    fun `what was hidden in a file stays hidden in the trip that two become, and in no other case is the middle hidden`() {
        for (sentBefore in listOf(true, false)) {
            val out = ride(0 to 0, 0 to 4_000)
            val on = ride(0 to 4_000, 5_000 to 4_000)
            val first = file(out, FakeClock.NOON)
            val second = file(on, FakeClock.NOON + 3_600_000)
            if (sentBefore) {
                send(first, 500)
                send(second, 500)
            }
            val ofSecond = store.cuts.of(second)
            assertTrue(TripEditor(store, null).edit(TripEdit.Join(first, second)))
            assertTrue("$sentBefore", store.cuts.of(first).containsAll(ofSecond))
            val meeting = out.last()
            val seen = send(first, 500)
            // Never shared: the owner's decision is to say so before joining, and to hide nothing by itself.
            assertEquals("$sentBefore", sentBefore, near(seen, meeting) >= 500)
            assertTrue(near(seen, out.first()) >= 500 && near(seen, on.last()) >= 500)
            assertFalse(store.fileOf(second).exists())
            assertTrue(store.cuts.of(second).isEmpty())
            store.eraseAll()
        }
    }

    @Test
    fun `cut, shared and joined again, the cut stays hidden`() {
        val id = file(line)
        assertTrue(TripEditor(store, null).edit(TripEdit.Cut(id, 400_000)))
        val (second, first) = store.ids()
        val at = points(second).first()
        send(first, 500)
        send(second, 500)
        assertTrue(TripEditor(store, null).edit(TripEdit.Join(first, second)))
        assertTrue(near(send(first, 500), at) >= 500)
    }

    @Test
    fun `homes on both sides of a square's edge, one with each trip, get one square`() {
        // The edge of the grid of 500 m that is just north of the made-up place.
        val edge = (floor(LAT * TripGeo.DEGREE_M / 500) + 1) * 500 - LAT * TripGeo.DEGREE_M
        val squares = HashSet<TripCut>()
        for (i in 0 until 20) {
            val off = edge + if (i % 2 == 0) -8.0 else 8.0
            val id = file(ride(0 to off.toInt(), 9_000 to off.toInt()))
            send(id, 500)
            squares += store.cuts.of(id).first()
        }
        assertEquals(1, squares.size)
    }

    @Test
    fun `a place takes no square of another distance from another trip, which would hide more than was asked for`() {
        send(file(ride(0 to 0, 9_000 to 0)), 3_219)
        val id = file(ride(0 to 100, -9_000 to 100))
        send(id, 200)
        assertEquals(listOf(200, 200), sides(id))
    }

    @Test
    fun `a place farther than a square covers gets one of its own, or what is near it would show`() {
        send(file(line), 500)
        val other = file(ride(1_000 to 0, 1_000 to 12_000))
        assertTrue(near(send(other, 500), points(other).first()) >= 500)
    }

    @Test
    fun `what is kept of a trip is added to, never put in the place of what was`() {
        val id = file(line)
        val one = TripCut(1, 2, 500)
        val two = TripCut(3, 4, 200)
        assertTrue(store.cuts.add(id, listOf(one)) && store.cuts.add(id, listOf(two)))
        assertEquals(listOf(one, two), store.cuts.of(id))
    }

    @Test
    fun `trips that leave in one file keep the same square for the same place`() {
        val first = file(line)
        val second = file(ride(20 to 0, 9_000 to 0))
        gpx(500, first, second)
        assertEquals(store.cuts.of(first).first(), store.cuts.of(second).first())
        assertTrue("with a distance of nothing there is nothing to fix", TripCut.fix(listOf(TripCut(1, 2)), emptyList(), emptyList(), 0).isEmpty())
    }

    @Test
    fun `not hiding keeps nothing, and a trip shared for the first time is cut as with no file of its own`() {
        val id = file(line)
        assertEquals(points(id), send(id, 0))
        assertEquals(points(id).map { it.lat to it.lon }, gpx(0, id))
        assertFalse(File(store.fileOf(id).parentFile, "$id.cut").exists())
        assertEquals(TripHiding(TripHiding.endsOf(line), 500).of(line)!!.parts.flatten(), send(id, 500))
    }

    @Test
    fun `no file leaves when what it hides cannot be written down`() {
        val id = file(line)
        // A folder with something in it, which is not deleted, in the way of the file.
        File(store.fileOf(id).parentFile, "$id.cut.new/in").mkdirs()
        assertFalse(store.cuts.plan(mapOf(id to TripHiding.endsOf(line)), 500).keep())
        assertThrows(IllegalStateException::class.java) { gpx(500, id) }
        assertEquals("with nothing to hide there is nothing to write", points(id).size, gpx(0, id).size)
    }

    @Test
    fun `it goes with its trip, and counts in what the trips take`() {
        val id = file(line)
        val other = file(line)
        val bare = store.bytes()
        send(id, 500)
        send(other, 500)
        assertTrue(store.bytes() > bare)
        store.notes.of(id)
        assertTrue(store.erase(id))
        assertTrue(store.cuts.of(id).isEmpty() && store.cuts.of(other).isNotEmpty())
        assertTrue("nothing is kept of a trip that is not here", store.cuts.add(id, store.cuts.of(other)) && store.cuts.of(id).isEmpty())
        File(store.fileOf(id).parentFile, "$id.cut.new").writeText("left in the middle")
        assertTrue(store.eraseAll())
        assertEquals(emptyList<String>(), store.fileOf(id).parentFile!!.list()!!.filter { ".cut" in it })
    }

    @Test
    fun `a copy takes it along, and a new phone cuts where the old one did`() {
        val id = file(line)
        send(id, 2_000)
        val copy = ByteArrayOutputStream().also { TripCopy(store).write(it) }.toByteArray()
        val old = send(id, 500)
        store = TripStore(folder.newFolder("another")) { 0 }
        assertEquals(1, TripCopy(store).read(ByteArrayInputStream(copy)).added)
        assertEquals(old, send(id, 500))
        assertEquals(listOf(2_000, 2_000), sides(id))
    }

    @Test
    fun `what is read back is only what was written, and nothing of it is in a text`() {
        val cuts = listOf(TripCut(100_000_000, -200_000_000, 500), TripCut(-900_000_000, 1_800_000_000, 0))
        assertEquals(cuts, TripCut.read(cuts.joinToString("\n") { it.line() }))
        assertTrue(TripCut.read("1 2\n1 2 -3\n900000001 0 500\n0 1800000001 5\n0 0 100001\na b c\n\n1 2 3 4").isEmpty())
        assertEquals("TripCut", cuts.first().toString())
    }

    private companion object {
        const val LAT = 10.0
        const val DAY = 86_400_000L
    }
}
