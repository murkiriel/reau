package com.reau.app.trips

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipInputStream
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin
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

    /** Two trips that were one, split at [atMs], each holding what was hidden of the whole and where it started and ended: as two that are separated after a join hold it. The second one comes first. */
    private fun halves(id: Long, atMs: Int): Pair<Long, Long> {
        val all = points(id)
        val hidden = store.cuts.of(id) + TripHiding.endsOf(all).map(TripCut::at)
        val at = all.indexOfFirst { it.tMs > atMs }
        val sinceMs = all[at].tMs
        assertTrue(store.erase(id))
        file(all.subList(0, at), id)
        file(all.subList(at, all.size).map { it.copy(tMs = it.tMs - sinceMs) }, id + sinceMs)
        assertTrue(store.cuts.add(id, hidden) && store.cuts.add(id + sinceMs, hidden))
        return id + sinceMs to id
    }

    /** What the share page does, and what a tap on a picture or a video adds: the points that left. */
    private fun send(id: Long, meters: Int): List<TripPoint> {
        val plan = store.cuts.plan(mapOf(id to TripHiding.endsOf(points(id))), meters)
        val seen = plan.hiding.of(points(id))
        assertTrue(plan.keep())
        return seen?.parts?.flatten().orEmpty()
    }

    private fun gpx(meters: Int, vararg ids: Long): List<Pair<Double, Double>> {
        val out = ByteArrayOutputStream()
        TripExport(store, meters).writeZip(ids.map { store.entry(it)!! }, out)
        val text = ZipInputStream(ByteArrayInputStream(out.toByteArray())).use { zip -> generateSequence { zip.nextEntry }.joinToString("") { zip.readBytes().decodeToString() } }
        return Regex("""lat="(.*?)" lon="(.*?)"""").findAll(text).map { it.groupValues[1].toDouble() to it.groupValues[2].toDouble() }.toList()
    }

    /** The squares that an observer may learn: each has its own side, and two around one place narrow it down. */
    private fun sides(id: Long) = store.cuts.of(id).filter { it.side > 0 }.map { it.side }

    private fun near(points: List<TripPoint>, place: TripPoint) = points.minOfOrNull { TripGeo.meters(it, place) } ?: Double.MAX_VALUE

    private val line get() = ride(0 to 0, 0 to 12_000)

    /** The side of the squares for a distance of [meters], as the texts say it: the first of 250, 500, 1,000 and 2,000 m that is no shorter. */
    private fun sideOf(meters: Int) = listOf(250, 500, 1_000, 2_000).first { it >= meters }

    /** The middle of the square of 500 m that the made-up place is in, in metres east and north of it. */
    private val middle: Pair<Int, Int> by lazy {
        val north = (floor(LAT * TripGeo.DEGREE_M / 500) + 0.5) * 500 - LAT * TripGeo.DEGREE_M
        (-250 until 250).minBy { east -> TripCut.at(point(0, east.toDouble(), north)).let { TripHiding.awayFromSquare(it.copy(side = 500), it) } } to north.roundToInt()
    }

    /** The edge of the squares of 500 m that is just north of the made-up place, in metres north of it. */
    private val edge = ((floor(LAT * TripGeo.DEGREE_M / 500) + 1) * 500 - LAT * TripGeo.DEGREE_M).toInt()

    /** So many [meters] to the north, in the unit of a point. */
    private fun e7(meters: Double) = Math.round(meters / TripGeo.DEGREE_M * 1e7).toInt()

    @Test
    fun `a picture, a video and a GPX of one trip are cut at the same points`() {
        val id = file(line)
        val picture = send(id, 500)
        assertEquals(picture, send(id, 500))
        assertEquals(picture.map { it.lat to it.lon }, gpx(500, id))
        assertEquals(listOf(500, 500), sides(id))
    }

    @Test
    fun `every distance after the first is around the middle of the square that the first is in, whatever the order`() {
        for (first in listOf(161, 500, 1_609, 2_000)) {
            store.eraseAll()
            val id = file(line)
            send(id, first)
            val kept = store.cuts.of(id)
            for (meters in listOf(2_000, 161, 1_000, 805, 200, 500)) {
                val seen = send(id, meters)
                for (end in listOf(line.first(), line.last())) assertTrue("$first then $meters", near(seen, end) >= meters)
                val side = maxOf(sideOf(first), sideOf(meters))
                for ((cut, from) in kept.zip(listOf(seen.first(), seen.last()))) {
                    val middle = TripHiding.awayFromSquare(cut.copy(side = side), TripCut.at(from))
                    val radius = (side * sqrt(0.5) + meters) * 1.01
                    assertTrue("$first then $meters: $middle for $radius", abs(middle - radius) <= 16)
                }
            }
            assertEquals("no other square came of it", kept, store.cuts.of(id))
        }
    }

    @Test
    fun `a file that hides more does not tell the small square of one that hid less, nor does one that hid less show more than it asks for`() {
        for ((little, much) in listOf(200 to 500, 200 to 2_000, 161 to 805, 500 to 1_000)) {
            val sent = file(line)
            send(sent, little)
            // As of a trip that nobody has any file of: whoever only gets this one learns nothing of the other.
            assertEquals("$little then $much", TripHiding(TripHiding.endsOf(line), much).of(line)!!.parts.flatten(), send(sent, much))
            // And whoever has both has in the small square all that there is to know: the large circle hides all that the small one does.
            assertTrue("$little then $much", send(sent, little).containsAll(send(sent, much)))
            store.eraseAll()
        }
    }

    @Test
    fun `a hundred trips from a home at the worst place there is say no more than the first`() {
        // The corner of four squares of every side, where the GPS alone would have the bike in another of them each day, and leave as late as it may.
        val north = (floor(LAT * TripGeo.DEGREE_M / 2_000) + 1) * 2_000 / TripGeo.DEGREE_M
        val eastM = TripGeo.DEGREE_M * cos(Math.toRadians(north + 1_000 / TripGeo.DEGREE_M))
        val east = (floor(20.0 * eastM / 2_000) + 1) * 2_000 / eastM
        val home = TripPoint(TripKind.MOVE, 0, Math.round(north * 1e7).toInt(), Math.round(east * 1e7).toInt())
        for (meters in listOf(200, 500)) {
            val middles = HashSet<TripCut>()
            for (i in 0 until 100) {
                val turn = i * 2.4
                val late = if (i % 3 == 0) i * 2.4 else i % 15.0
                val from = home.copy(latE7 = home.latE7 + e7(late * sin(turn)), lonE7 = home.lonE7 + e7(late * cos(turn) / cos(Math.toRadians(north))))
                val away = (1..400).map { from.copy(tMs = it * 1_000, latE7 = from.latE7 + e7(it * 15 * sin(turn)), lonE7 = from.lonE7 + e7(it * 15 * cos(turn) / cos(Math.toRadians(north)))) }
                val id = file(listOf(from) + away)
                val seen = send(id, meters)
                assertTrue("from where it was first seen", near(seen, from) >= meters)
                // The first of them may have been the late one: a home is then as much less far inside as that one was from it.
                assertTrue("and from home", near(seen, home) >= meters)
                middles += store.cuts.of(id).first().copy(wide = false)
            }
            assertEquals("$meters", 1, middles.size)
            store.eraseAll()
        }
    }

    @Test
    fun `a start out of the square that is known makes the circle wider, and moves it nowhere`() {
        val (east, north) = middle
        fun from(away: Int) = ride(east to north + away, east to north + away - 12_000)
        val first = file(from(0))
        send(first, 500)
        val square = store.cuts.of(first).first()
        for ((away, wide) in listOf(-340 to false, 340 to false, 370 to true, 590 to true)) {
            val id = file(from(away))
            val seen = send(id, 500)
            val cut = store.cuts.of(id).first()
            assertEquals("$away", square.copy(wide = wide), cut)
            val radius = (500 * sqrt(0.5) + (if (wide) 250 else 0) + 500) * 1.01
            assertTrue("$away", TripHiding.awayFromSquare(cut, TripCut.at(seen.first())) in radius..radius + 16)
            assertTrue("$away", near(seen, points(id).first()) >= 500)
            assertEquals("nor does the next file move it", seen, send(id, 500))
        }
        val far = file(from(620))
        send(far, 500)
        assertNotEquals("another place", square.latE7, store.cuts.of(far).first().latE7)
    }

    @Test
    fun `a home keeps the square that it was given first, whatever is given one near it later, and whenever that was ridden`() {
        val (east, north) = middle
        fun from(away: Int) = ride(east to north + away, east + 9_000 to north + away)
        val first = file(from(240))
        send(first, 500)
        val square = store.cuts.of(first).first()
        // A shop in the next square, too far for the one of the home: on a trip that was ridden before, and is sent after.
        val shop = file(from(640), FakeClock.NOON - DAY)
        send(shop, 500)
        assertNotEquals("a square of its own", square.latE7, store.cuts.of(shop).first().latE7)
        // From home, from across the street, and from where the GPS found the bike on its way to the shop, deep in the shop's square.
        for ((away, wide) in listOf(240 to false, 260 to false, 450 to true)) {
            val id = file(from(away))
            send(id, 500)
            assertEquals("$away", square.copy(wide = wide), store.cuts.of(id).first())
        }
        assertEquals("and the shop its own", store.cuts.of(shop).first(), file(from(640)).let { send(it, 500); store.cuts.of(it).first() })
    }

    @Test
    fun `a trip that starts and ends by one home has one middle, also when another trip has an older one that would do for one of the two`() {
        val (east, north) = middle
        // First seen as far from home as one place goes, and home again.
        val round = file(ride(east to north + 200, 5_000 to north + 200, 5_000 to north, east to north))
        send(round, 500)
        assertEquals(1, store.cuts.of(round).map { it.latE7 to it.lonE7 }.distinct().size)
        store.eraseAll()
        val older = file(ride(east to north + 1_000, 9_000 to north + 1_000))
        send(older, 500)
        val alone = file(ride(east to north, 9_000 to north))
        send(alone, 500)
        assertEquals("two places, a square for each", 4, listOf(older, alone).flatMap { store.cuts.of(it) }.map { it.latE7 to it.lonE7 }.distinct().size)
        // It starts by the one and ends between the two, where the wider circle of either would hide it.
        val both = file(ride(east to north, -5_000 to north, -5_000 to north + 450, east to north + 450))
        send(both, 500)
        val square = store.cuts.of(alone).first()
        assertEquals(listOf(square, square.copy(wide = true)), store.cuts.of(both))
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
    fun `both halves of a trip hide where the whole one started and ended, shared before or not`() {
        for (sentBefore in listOf(true, false)) {
            // From home to the north, back past home, and away to the south.
            val whole = ride(0 to 0, 0 to 4_000, 2_000 to 4_000, 2_000 to 200, -100 to 200, -100 to -6_000)
            val id = file(whole)
            if (sentBefore) send(id, 500)
            val (second, first) = halves(id, 300_000)
            val seen = send(second, 500)
            assertTrue("$sentBefore", seen.isNotEmpty() && near(seen, whole.first()) >= 500)
            assertTrue(near(send(first, 500), whole.first()) >= 500)
            assertTrue("one square for one place", (sides(first) + sides(second)).distinct() == listOf(500))
            store.eraseAll()
        }
    }

    @Test
    fun `the two parts hide the place that both have in one square, or in the larger one that it is in`() {
        val id = file(line)
        val (second, first) = halves(id, 400_000)
        send(first, 200)
        send(second, 1_000)
        val home = TripHiding.smallestSquare(TripCut.at(line.first()))
        fun of(part: Long) = store.cuts.of(part).filter { it.side > 0 && it.latE7 == home.latE7 && it.lonE7 == home.lonE7 }
        assertEquals(listOf(home.copy(side = 250, order = 1)), of(first))
        assertEquals(listOf(home.copy(side = 1_000, order = 1)), of(second))
    }

    @Test
    fun `a part that ends by where the whole one started takes the square of that place, not one more`() {
        // Out to the north, home again, and away to the east: cut as the bike is at home.
        val whole = ride(0 to 0, 0 to 4_000, 0 to 30, 9_000 to 30)
        val id = file(whole)
        val (second, first) = halves(id, whole.indexOfLast { it.lon == whole.first().lon } * 1_000)
        send(first, 200)
        send(second, 1_000)
        val (home, far) = listOf(whole.first(), whole.last()).map { TripHiding.smallestSquare(TripCut.at(it)) }
        assertEquals(listOf(home.latE7, far.latE7), store.cuts.of(second).filter { it.side > 0 }.map { it.latE7 })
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
    fun `what was hidden of a joined trip stays hidden in both that it is separated into`() {
        val first = file(ride(0 to 0, 0 to 4_000), FakeClock.NOON)
        val second = file(ride(0 to 4_000, 5_000 to 4_000), FakeClock.NOON + 3_600_000)
        val home = points(first).first()
        assertTrue(TripEditor(store, null).edit(TripEdit.Join(first, second)))
        send(first, 500)
        val hidden = store.cuts.of(first)
        assertTrue(hidden.isNotEmpty())
        assertTrue(TripEditor(store, null).edit(TripEdit.Separate(first, fromStart = true)))
        assertTrue(store.cuts.of(first).containsAll(hidden) && store.cuts.of(second).containsAll(hidden))
        assertTrue(near(send(first, 500), home) >= 500)
    }

    @Test
    fun `shared apart and joined, where the two met stays hidden`() {
        val (second, first) = halves(file(line), 400_000)
        val at = points(second).first()
        send(first, 500)
        send(second, 500)
        assertTrue(TripEditor(store, null).edit(TripEdit.Join(first, second)))
        assertTrue(near(send(first, 500), at) >= 500)
    }

    @Test
    fun `homes on both sides of a square's edge, one with each trip, get one square`() {
        val squares = HashSet<TripCut>()
        for (i in 0 until 20) {
            val north = edge + if (i % 2 == 0) -8 else 8
            val id = file(ride(0 to north, 9_000 to north))
            send(id, 500)
            squares += store.cuts.of(id).first()
        }
        assertEquals(1, squares.size)
    }

    @Test
    fun `of the square that another trip has only the part for this distance is taken, or more would be hidden than was asked for`() {
        val other = file(ride(0 to 0, 9_000 to 0))
        send(other, 2_000)
        assertEquals(listOf(2_000, 2_000), sides(other))
        val id = file(ride(0 to 100, -9_000 to 100))
        send(id, 200)
        assertEquals(listOf(250, 250), sides(id))
        assertEquals("the same place", store.cuts.of(other).first().latE7, store.cuts.of(id).first().latE7)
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
        val two = TripCut(3, 4, 250, wide = true)
        assertTrue(store.cuts.add(id, listOf(one)) && store.cuts.add(id, listOf(two)))
        assertEquals(listOf(one, two), store.cuts.of(id))
    }

    @Test
    fun `trips that leave in one file keep the same square for the same place`() {
        // From both sides of the edge of a square, or the two would have the same one by themselves.
        val (first, second) = listOf(edge - 8, edge + 8).map { north -> file(ride(0 to north, 9_000 to north)) }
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
    fun `what an end of REau in the middle of something left behind goes the next time, and only then`() {
        val id = file(line)
        send(id, 500)
        val kept = store.cuts.of(id)
        val dir = store.fileOf(id).parentFile!!
        // One of a trip that was erased, one of a part that never came, and one that was not written whole: each says where somebody lives.
        fun leave() = listOf("5.cut", "7.cut", "7.cut.new").forEach { File(dir, it).writeText(kept.first().line()) }
        val uses = listOf<(TripStore) -> Unit>({ it.bytes() }, { it.cuts.plan(emptyMap(), 500) }, { it.cuts.add(id, emptyList()) })
        for ((i, use) in uses.withIndex()) {
            leave()
            store = TripStore(dir) { 0 }
            use(store)
            assertEquals("$i", listOf("$id.cut"), dir.list()!!.filter { ".cut" in it })
            assertEquals("$i", kept, store.cuts.of(id))
            // What is hidden of a trip comes before it does, and must be here when it is.
            assertTrue(store.cuts.add(9, kept, ahead = true))
            use(store)
            assertEquals("$i", kept, store.cuts.of(9))
            assertTrue(store.cuts.erase(9))
        }
    }

    @Test
    fun `of a trip that was erased the others keep a square, and no point`() {
        val erased = file(line)
        send(erased, 500)
        val other = file(ride(40 to 60, 9_000 to 60))
        send(other, 500)
        val square = store.cuts.of(erased).first()
        assertEquals("they share it", square, store.cuts.of(other).first())
        assertTrue(store.erase(erased))
        val kept = store.cuts.of(other)
        assertEquals(square, kept.first())
        for (cut in kept) for (point in line + points(other)) assertTrue(point.latE7 != cut.latE7 && point.lonE7 != cut.lonE7)
    }

    /** All that any file in the folder keeps of places. */
    private fun keptPlaces() = store.fileOf(1).parentFile!!.list()!!.filter { ".cut" in it }

    private fun isKeptNear(id: Long, place: TripPoint) = store.cuts.of(id).any { TripHiding.awayFromSquare(it.copy(side = 250), TripCut.at(place)) < 600 }

    @Test
    fun `an erased trip leaves its square to one that starts there, and it goes with the last of them`() {
        val first = file(line)
        send(first, 500)
        val square = store.cuts.of(first).first()
        val second = file(ride(30 to 40, 9_000 to 40))
        val third = file(ride(-9_000 to -30, -20 to -30))
        assertTrue(store.erase(first))
        for (id in listOf(second, third)) assertEquals(listOf(square.latE7 to square.lonE7), store.cuts.of(id).map { it.latE7 to it.lonE7 })
        assertTrue(store.erase(second))
        assertEquals(listOf(square.latE7 to square.lonE7), store.cuts.of(third).map { it.latE7 to it.lonE7 })
        assertTrue(store.erase(third))
        assertEquals(emptyList<String>(), keptPlaces())
    }

    @Test
    fun `what is left to another trip hides no more than what that one would have taken from the erased one`() {
        val first = file(line)
        send(first, 1_000)
        val second = file(ride(30 to 40, 9_000 to 40))
        assertTrue(store.erase(first))
        send(second, 200)
        assertTrue(sides(second).toString(), sides(second).all { it == 250 })
    }

    @Test
    fun `no square is left to a trip that only goes by the place, or is nowhere near it`() {
        val first = file(line)
        send(first, 500)
        file(ride(-6_000 to 0, 6_000 to 0))
        file(ride(8_000 to 8_000, 12_000 to 8_000))
        assertTrue(store.erase(first))
        assertEquals(emptyList<String>(), keptPlaces())
    }

    /** The place where two joined trips met is an end of each again when they are separated: it takes the square that an erased trip leaves, as their ends do. */
    @Test
    fun `an erased trip leaves its square to a joined one that met there`() {
        val home = point(0, 0.0, 0.0)
        val alone = file(ride(-3_000 to 0, 0 to 0))
        send(alone, 500)
        val going = ride(2_000 to 2_000, 0 to 0)
        val first = file(going)
        val second = file(ride(0 to 0, 2_000 to -2_000), first + going.last().tMs + 60_000)
        assertTrue(TripEditor(store, null).edit(TripEdit.Join(first, second)))
        assertFalse(isKeptNear(first, home))
        assertTrue(store.erase(alone))
        assertTrue("or separated they would show the home", isKeptNear(first, home))
    }

    @Test
    fun `of a trip split in two, the half that is left keeps nothing of where only the other was`() {
        val id = file(line)
        val (second, first) = halves(id, 400_000)
        assertTrue(isKeptNear(second, line.first()))
        assertTrue(store.erase(first))
        assertFalse(isKeptNear(second, line.first()))
        assertTrue("its own end stays", isKeptNear(second, line.last()))
        assertTrue(store.erase(second))
        assertEquals(emptyList<String>(), keptPlaces())
    }

    @Test
    fun `what the way of a trip that is left goes through stays hidden in it`() {
        // From home to the north, back past home, and away to the south, cut before home is passed again.
        val whole = ride(0 to 0, 0 to 4_000, 2_000 to 4_000, 2_000 to 0, 0 to 0, 0 to -6_000)
        for (sentBefore in listOf(true, false)) {
            val id = file(whole)
            if (sentBefore) send(id, 500)
            val (second, first) = halves(id, 300_000)
            assertTrue(store.erase(first))
            assertTrue("$sentBefore", near(send(second, 500), whole.first()) >= 500)
            assertTrue(store.eraseAll())
        }
    }

    @Test
    fun `a trip that cannot be read keeps what it has`() {
        val first = file(line)
        send(first, 500)
        val other = file(line)
        send(other, 500)
        val kept = store.cuts.of(other)
        store.fileOf(other).appendBytes(ByteArray(TripFormat.RECORD_BYTES))
        store.fileOf(other).writeBytes(store.fileOf(other).readBytes().also { it.fill(1, TripFormat.HEADER_BYTES) })
        assertTrue(store.erase(first))
        assertEquals(kept, store.cuts.of(other))
    }

    @Test
    fun `an erasing that cannot leave the square to who needs it says so, and keeps none of the erased one`() {
        val first = file(line)
        send(first, 500)
        val other = file(line)
        File(store.fileOf(other).parentFile, "$other.cut.new/in").mkdirs()
        assertFalse(store.erase(first))
        assertFalse(store.fileOf(first).exists() || File(store.fileOf(first).parentFile, "$first.cut").exists())
    }

    @Test
    fun `what a trip leaves to the others is written before its file goes`() {
        val first = file(line)
        send(first, 500)
        val squares = store.cuts.of(first).map { it.latE7 to it.lonE7 }
        val other = file(line)
        // A file that does not go stands for a REau that is ended just before it does.
        store.fileOf(first).delete()
        File(store.fileOf(first), "in").mkdirs()
        assertFalse(store.erase(first))
        assertEquals(squares, store.cuts.of(other).map { it.latE7 to it.lonE7 })
        assertTrue("what was the erased one's stays with it", store.cuts.of(first).isNotEmpty())
    }

    @Test
    fun `erasing one takes what was half written of it, and erasing all leaves nothing at all`() {
        val id = file(line)
        send(id, 500)
        val other = file(line)
        val dir = store.fileOf(id).parentFile!!
        File(dir, "$id.cut.new").writeText(store.cuts.of(id).first().line())
        assertTrue(store.erase(id))
        assertEquals(listOf("$other.cut"), keptPlaces())
        listOf("$other.cut.new", "$other.trip.new", "$other.note.new", "7.cut").forEach { File(dir, it).writeText("left") }
        assertTrue(store.eraseAll())
        assertEquals(emptyList<String>(), dir.list()!!.filter { name -> listOf(".cut", ".trip", ".note").any { it in name } })
    }

    @Test
    fun `the small square that is kept of a place hides all that the place itself would, with every distance and anywhere on Earth`() {
        for ((lat, lon) in listOf(0.0 to 0.0, 10.0 to 20.0, -33.4 to -70.6, 60.2 to 24.9, -16.5 to 179.99999, 52.0 to -179.99999, 78.2 to 15.6)) for (i in 0 until 50) {
            val place = TripCut((lat * 1e7).toInt() + i * 7_919, ((lon * 1e7).toInt() - i * 104_729).coerceAtLeast(-1_800_000_000))
            val kept = TripHiding.smallestSquare(place)
            assertTrue("$i at $lat, $lon", TripCut.read(kept.line()) == listOf(kept))
            for (side in listOf(250, 500, 1_000, 2_000)) {
                val away = TripHiding.awayFromSquare(place.copy(side = side), place)
                assertEquals("$i at $lat, $lon", away, TripHiding.awayFromSquare(kept.copy(side = side), place), 0.001)
            }
        }
    }

    @Test
    fun `a copy takes it along, and a new phone cuts where the old one did`() {
        val id = file(line)
        send(id, 2_000)
        val copy = ByteArrayOutputStream().also { TripCopy(store).write(it) }.toByteArray()
        val old = send(id, 500)
        store = TripStore(folder.newFolder("another")) { 0 }
        assertEquals(1, TripCopy(store).read({ ByteArrayInputStream(copy) }).added)
        assertEquals(old, send(id, 500))
        assertEquals(listOf(2_000, 2_000), sides(id))
    }

    @Test
    fun `what is read back is only what was written, and nothing of it is in a text`() {
        val cuts = listOf(TripCut(100_000_000, -200_000_000, 500, order = 7), TripCut(-900_000_000, 1_800_000_000, 0), TripCut(1, 2, 2_000, wide = true, order = 1))
        assertEquals(cuts, TripCut.read(cuts.joinToString("\n") { it.line() }))
        assertTrue(TripCut.read("1 2\n1 2 500 0\n1 2 -250 0 1\n900000001 0 500 0 1\n0 1800000001 500 0 1\n0 0 300 0 1\n0 0 500 2 1\n0 0 500 0 -1\na b c d e\n\n1 2 500 0 1 0").isEmpty())
        assertEquals("TripCut", cuts.first().toString())
    }

    private companion object {
        const val LAT = 10.0
        const val DAY = 86_400_000L
    }
}
