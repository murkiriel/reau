package com.reau.app.trips

import com.reau.app.fuzz.Seeded
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** A trip cut in two and two made one, with the real files: no point is lost, moved or made up, and whatever goes wrong leaves the trips as they were. */
class TripEditorTest {
    @get:Rule val folder = TemporaryFolder()
    private lateinit var files: TripFiles
    private val store get() = files.store
    private val note = TripNote("Volta da serra", "Chuva na descida")

    @Before
    fun setUp() {
        files = TripFiles(File(folder.root, "trips"))
    }

    private fun cut(id: Long, tMs: Int, held: Long? = null) = TripEditor(store, held).edit(TripEdit.Cut(id, tMs))

    private fun join(first: Long, second: Long, held: Long? = null) = TripEditor(store, held).edit(TripEdit.Join(first, second))

    /** What REau reads when it has just been opened, the oldest first. */
    private fun trips() = TripStore(files.dir) { files.clock.offset }.entries().reversed()

    /** Every file there is, by its name, with all that it has. */
    /** The trips and their notes; what is kept of the hiding ([TripCutsTest]) is not of them. */
    private fun all(): Map<String, List<Byte>> = files.dir.listFiles().orEmpty().filter { it.isFile && !it.name.endsWith(".cut") }.associate { it.name to it.readBytes().toList() }

    /** The points of the trip [id] by the time of day, and all that each says. */
    private fun seen(id: Long) = store.read(id)!!.points.map { (id + it.tMs) to it.copy(tMs = 0) }

    /** Rides [seconds] and turns REau off. The trip's id. */
    private fun ride(seconds: Int): Long {
        files.turnOn().ride(seconds).turnOff()
        return store.ids().first()
    }

    /** The trip that began at [id] through [points], as the recorder leaves it. */
    private fun keep(id: Long, points: List<TripPoint>, offsetMin: Int = -180): Long {
        val records = ByteArrayOutputStream().apply { (listOf(TripOffset(0, offsetMin)) + points).forEach { write(TripFormat.record(it)) } }
        val sum = TripSum().apply { points.forEach(::add) }
        files.dir.mkdirs()
        store.fileOf(id).writeBytes(TripFormat.header(TripHeader(offsetMin, offsetMin, sum.totals, records.size())) + records.toByteArray())
        return id
    }

    /** So many seconds at 15 m/s to the north, from [north] metres of a made-up place on, the last one a stop if [stops]. */
    private fun way(seconds: Int, north: Int = 0, stops: Boolean = false) = List(seconds + 1) {
        val kind = if (stops && it == seconds) TripKind.STOP else TripKind.MOVE
        TripPoint(kind, it * 1_000, Math.round((10 + (north + it * 15) / TripGeo.DEGREE_M) * 1e7).toInt(), 200_000_000, 1_500, errorM = 5)
    }

    private fun assertClose(expected: Int, actual: Int, off: Int = 2) = assertTrue("$actual and not $expected", actual in expected - off..expected + off)

    @Test
    fun `a trip is cut in two, each point where and when it was`() {
        val id = ride(120)
        val before = seen(id)
        assertTrue(cut(id, 60_000))
        val (first, second) = trips()
        assertEquals("the second begins at the first reading after the cut", listOf(id, id + 61_000), listOf(first.id, second.id))
        assertEquals(before, seen(first.id) + seen(second.id))
        assertEquals(0, store.read(second.id)!!.points.first().tMs)
        assertEquals(60_000 to 58_000, first.totals.totalMs to second.totals.totalMs)
        assertClose(60 * 15, first.totals.meters)
        assertClose(58 * 15, second.totals.meters)
        assertEquals("the hour it was", FakeClock.NOON + 1_000 + 61_000, second.id)
        for (trip in listOf(first, second)) {
            assertTrue("with its numbers at the top of its file", store.isSettled(trip.id))
            assertEquals("which are those of its points", trip, store.read(trip.id)!!.entry { 0 })
            assertFalse(store.read(trip.id)!!.damaged)
        }
    }

    @Test
    fun `joined again it is the very same file, wherever it was cut`() {
        val random = Seeded.random(7)
        var cuts = 0
        for (seed in 1L..12L) {
            val made = MadeUpRide(seed).ride(120, 14.0).stand(40).ride(60, 12.0).ride(30, 15.0, heard = false).ride(100, 9.0).ride(4, 9.0, offM = 900.0).stand(700).ride(90, 20.0)
            val trip = ListBook.of(made.fixes).trips.maxBy { it.points.size }
            val id = keep(FakeClock.NOON + seed, trip.points)
            val was = all()
            assertTrue(TripEditor.canCut(trip.points))
            repeat(40) {
                val at = random.nextInt(trip.points.last().tMs + 4_000) - 2_000
                val done = cut(id, at)
                assertEquals("the page offers it where it can be done, and only there", done, TripEditor.canCut(trip.points, at))
                if (done) {
                    cuts++
                    val (first, second) = trips()
                    assertEquals(trip.points.map { (id + it.tMs) to it.copy(tMs = 0) }, seen(first.id) + seen(second.id))
                    assertTrue(minOf(first.totals.meters, second.totals.meters) >= TripRules.LEAST_TRIP_M)
                    assertTrue("it is offered back", TripEditor.beside(first, trips().reversed(), held = null).after == second)
                    assertTrue(join(first.id, second.id))
                }
                assertEquals("seed $seed, cut at $at", was, all())
            }
            store.eraseAll()
        }
        assertTrue("$cuts of 480", cuts > 200)
    }

    @Test
    fun `a file that the recorder wrote over a change of the clocks comes back the same too`() {
        files.turnOn().ride(60)
        files.clock.offset = -120
        files.ride(60).turnOff()
        val id = store.ids().single()
        store.notes.write(id, note)
        val was = all()
        for (at in listOf(30_000, 58_999, 59_000, 60_000, 90_000)) {
            assertTrue(cut(id, at))
            val (first, second) = trips()
            assertEquals("each with the hours of where it was", if (at < 60_000) -180 to -180 else -180 to -120, first.startOffsetMin to first.endOffsetMin)
            assertEquals("$at", if (at < 59_000) -180 to -120 else -120 to -120, second.startOffsetMin to second.endOffsetMin)
            assertEquals("both have the name", listOf(note, note), listOf(first.note, second.note))
            assertTrue(join(first.id, second.id))
            assertEquals("$at", was, all())
        }
    }

    @Test
    fun `a stop goes with the way to it, and its time with neither`() {
        val points = way(60, stops = true) + way(60, north = 900).map { it.copy(tMs = it.tMs + 660_000) }
        val id = keep(1_000_000, points)
        for (at in listOf(59_000, 59_999, 60_000, 400_000, 659_999)) {
            assertTrue(cut(id, at))
            val (first, second) = trips()
            assertEquals("$at", TripKind.STOP, store.read(first.id)!!.points.last().kind)
            assertEquals("it begins when the bike leaves", id + 660_000 to TripKind.MOVE, second.id to store.read(second.id)!!.points.first().kind)
            assertEquals(60_000 to 60_000, first.totals.totalMs to second.totals.totalMs)
            assertEquals(0 to 0, first.totals.standingMs to second.totals.standingMs)
            assertTrue(join(first.id, second.id))
            assertEquals(600_000, trips().single().totals.standingMs)
        }
    }

    @Test
    fun `a trip is not cut where one of the two would be too short for one`() {
        val id = ride(60)
        val was = all()
        for (at in listOf(-1_000, 0, 5_000, 9_000, 50_000, 58_000, 59_000, 60_000, Int.MAX_VALUE)) assertFalse("$at", cut(id, at))
        assertEquals("and nothing was touched", was, all())
        assertTrue(cut(id, 30_000))
    }

    @Test
    fun `what the page offers to cut leaves a trip on each side`() {
        val offered = (-1_000..101_000 step 1_000).filter { TripEditor.canCut(way(100), it) }
        assertEquals("150 m on each side", (10_000..89_000 step 1_000).toList(), offered)
        assertEquals("and the way from one reading to the next is in neither", listOf(false, true), listOf(20, 21).map { TripEditor.canCut(way(it)) })
        val tunnel = way(9) + way(9, north = 4_000).map { it.copy(tMs = it.tMs + 100_000) }
        assertClose(4_135, TripSum().apply { tunnel.forEach(::add) }.totals.meters)
        assertFalse("however long, with too little of it before or after a tunnel", TripEditor.canCut(tunnel))
        for (few in listOf(emptyList(), way(0), way(1))) assertFalse(TripEditor.canCut(few) || TripEditor.canCut(few, 0))
    }

    @Test
    fun `the two shortest trips there are, made one, are offered to be cut apart where they were joined`() {
        for ((what, stops, north) in listOf(Triple("a stop", true, 150), Triple("REau off as it moved", false, 150), Triple("elsewhere", true, 9_000), Triple("elsewhere, off", false, 9_000))) {
            val first = keep(1_000_000, way(10, stops = stops))
            val second = keep(4_000_000, way(10, north = north, stops = stops))
            assertEquals(what, listOf(150, 150), trips().map { it.totals.meters })
            val was = all()
            assertTrue(what, join(first, second))
            val points = store.read(first)!!.points
            for (at in listOf(10_000, 1_500_000, 2_999_999)) assertTrue("$what, $at", TripEditor.canCut(points, at))
            assertTrue("$what, and the page has the row that cuts", TripEditor.canCut(points))
            assertTrue(what, cut(first, 1_500_000))
            assertEquals(what, was, all())
            store.eraseAll()
        }
    }

    @Test
    fun `two trips with a long stop between them are one, and the stop is in it`() {
        val first = ride(60)
        files.clock.pass(3_600_000)
        val second = ride(60)
        store.notes.write(first, TripNote("Ida", "sol"))
        store.notes.write(second, TripNote("Volta", "chuva"))
        val points = seen(first) + seen(second)
        assertTrue(join(first, second))
        val one = trips().single()
        assertEquals("from the start of the first to the end of the second", first to 59_000 + 3_601_000 + 59_000, one.id to one.totals.totalMs)
        assertEquals(3_601_000 to 0, one.totals.standingMs to one.totals.lostMs)
        assertClose(118 * 15, one.totals.meters)
        assertEquals(points, seen(first))
        assertEquals(TripNote("Ida + Volta", "sol\nchuva"), one.note)
        assertTrue(store.isSettled(first))
        assertEquals("nothing of the second is left", setOf("$first.trip", "$first.note"), all().keys)
        assertEquals("the offset is said once", 64L + (1 + 120) * 20, store.fileOf(first).length())
    }

    @Test
    fun `joined, all that was written of the two is kept, also in a copy and when more is written`() {
        val ids = listOf(ride(60), 0L, 0L).toMutableList()
        for (i in 1..2) {
            files.clock.pass(3_600_000)
            ids[i] = ride(60)
        }
        for ((i, id) in ids.withIndex()) store.notes.write(id, TripNote("$i".repeat(60), "${i + 3}".repeat(1_000)))
        assertTrue(join(ids[0], ids[1]) && join(ids[0], ids[2]))
        val whole = TripNote((0..2).joinToString(" + ") { "$it".repeat(60) }, (3..5).joinToString("\n") { "$it".repeat(1_000) })
        assertEquals(whole, trips().single().note)
        val more = TripNote.of(whole.name, whole.text.replace("333", "6"))
        assertTrue(store.notes.write(ids[0], more))
        assertEquals("what is written later cuts nothing off either", more, trips().single().note)
        val there = TripStore(File(folder.root, "another phone")) { 0 }
        val made = ByteArrayOutputStream().also { TripCopy(store).write(it) }.toByteArray()
        TripCopy(there).read({ made.inputStream() })
        assertEquals("nor does a copy", more, there.entries().single().note)
    }

    @Test
    fun `two with more written of them than one trip may have are not made one`() {
        val first = keep(1_000_000, way(60))
        val second = keep(1_100_000, way(60, north = 900))
        store.notes.write(first, TripNote("Ida", "a".repeat(15_000)))
        store.notes.write(second, TripNote("Volta", "b".repeat(5_000)))
        val was = all()
        assertFalse(join(first, second))
        assertEquals("rather than lose any of it", was, all())
        assertEquals(listOf("Ida", "Volta"), store.entries().reversed().map { it.note.name })
    }

    @Test
    fun `found elsewhere, the way between the two is not made up`() {
        val first = keep(1_000_000, way(60, stops = true))
        val second = keep(1_000_000 + 3_600_000, way(60, north = 10_900), offsetMin = -120)
        assertTrue(join(first, second))
        val one = trips().single()
        assertEquals("the ten kilometres at 5 m/s are with no GPS, and the rest a stop", 2_000_000.0, one.totals.lostMs.toDouble(), 1_000.0)
        assertEquals(3_600_000 - 60_000, one.totals.standingMs + one.totals.lostMs)
        assertClose(120 * 15, one.totals.meters)
        assertEquals(-180 to -120, one.startOffsetMin to one.endOffsetMin)
        assertFalse("and no path is drawn there as ridden", store.read(first)!!.points.let { TripStretch.isKnown(it[60], it[61]) })
    }

    @Test
    fun `three legs are one trip, in any order they are joined`() {
        fun legs() = listOf(keep(1_000_000, way(30, stops = true)), keep(3_000_000, way(30, north = 450, stops = true)), keep(6_000_000, way(30, north = 900, stops = true)))
        val made = listOf(true, false).map { firstTwo ->
            val (a, b, c) = legs()
            assertTrue(if (firstTwo) join(a, b) && join(a, c) else join(b, c) && join(a, b))
            all().also { store.eraseAll() }
        }
        assertEquals(made[0], made[1])
    }

    @Test
    fun `only one right after the other, the same day's ride, can be made one`() {
        fun trip(id: Long, ms: Int = 60_000, readable: Boolean = true) = TripEntry(id, 0, 0, TripTotals(meters = 900, movingMeters = 900, movingMs = ms), readable)
        val hour = 3_600_000L
        val a = trip(hour)
        assertTrue("at once", TripEditor.canJoin(a, trip(a.endMs)))
        assertFalse("not over each other, as with the clock set back", TripEditor.canJoin(a, trip(a.endMs - 1)))
        assertTrue(TripEditor.canJoin(a, trip(a.endMs + 12 * hour)))
        assertFalse("not with a night between them", TripEditor.canJoin(a, trip(a.endMs + 12 * hour + 1)))
        assertFalse(TripEditor.canJoin(trip(a.endMs), a))
        val week = trip(hour, ms = (TripRules.LONGEST_MS - 2 * hour).toInt())
        assertTrue(TripEditor.canJoin(week, trip(week.endMs + hour, ms = hour.toInt())))
        assertFalse("no longer than a trip may be", TripEditor.canJoin(week, trip(week.endMs + hour, ms = hour.toInt() + 1)))
        assertFalse(TripEditor.canJoin(a, trip(a.endMs, readable = false)))
        assertFalse(TripEditor.canJoin(trip(hour, readable = false), trip(3 * hour)))
        assertFalse(TripEditor.canJoin(a, null) || TripEditor.canJoin(null, a))
    }

    @Test
    fun `the page is given the two beside it, and none across another`() {
        fun trip(id: Long, readable: Boolean = true) = TripEntry(id * 3_600_000, 0, 0, TripTotals(meters = 900, movingMeters = 900, movingMs = 60_000), readable)
        val trips = listOf(trip(40), trip(5), trip(4, readable = false), trip(3), trip(2), trip(1))
        fun beside(i: Int, held: Long? = null) = TripEditor.beside(trips[i], trips, held).run { trips.indexOf(before) to trips.indexOf(after) }
        assertEquals(5 to 3, beside(4))
        assertEquals("the first of all", -1 to 4, beside(5))
        assertEquals("the one that cannot be read is between them", 4 to -1, beside(3))
        assertEquals("nor from the other side, and the next is days later", -1 to -1, beside(1))
        assertEquals(-1 to -1, beside(0))
        assertEquals("the recorder has it", 5 to -1, beside(4, held = trips[3].id))
        assertEquals(-1 to 3, beside(4, held = trips[5].id))
        assertEquals(-1 to -1, beside(4, held = trips[4].id))
    }

    @Test
    fun `the page says to wait when the recorder is all that is in the way of a join`() {
        fun trip(id: Long, readable: Boolean = true) = TripEntry(id * 3_600_000, 0, 0, TripTotals(meters = 160, movingMeters = 160, movingMs = 11_000), readable)
        val trips = listOf(trip(43), trip(42), trip(41, readable = false), trip(5), trip(4), trip(3))
        fun waits(i: Int, held: Int?) = TripEditor.beside(trips[i], trips, held?.let { trips[it].id }).waits
        assertTrue("one that may go on, however short", waits(0, held = 0))
        assertTrue("nor can the one right before it be joined with it yet", waits(1, held = 0))
        assertFalse("one that has nothing to do with it", waits(4, held = 0))
        assertTrue("on either side", waits(4, held = 3) && waits(4, held = 5))
        assertFalse("with nobody in the way", (0..5).any { waits(it, held = null) })
        assertFalse("nor would it be joined later", waits(3, held = 2) || waits(2, held = 2))
        assertFalse("alone it has nobody to wait for", TripEditor.beside(trips[0], trips.take(1), trips[0].id).waits)
    }

    @Test
    fun `what the recorder may still write to, what is damaged and what cannot be read stay as they are`() {
        val first = keep(1_000_000, way(60))
        val second = keep(1_100_000, way(60, north = 900))
        val broken = keep(1_200_000, way(60, north = 1_800))
        store.fileOf(broken).writeBytes(store.fileOf(broken).readBytes().also { it[64 + 30 * 20 + 5] = 99 })
        val was = all()
        assertFalse(cut(first, 30_000, held = first))
        assertFalse(join(first, second, held = first))
        assertFalse(join(first, second, held = second))
        assertFalse(cut(broken, 30_000))
        assertFalse(join(second, broken))
        assertFalse(join(broken, first))
        assertFalse("one that is not there", cut(5, 30_000))
        assertFalse(join(first, 5))
        assertFalse(join(5, first))
        assertFalse("nor with itself", join(first, first))
        assertFalse("nor the wrong way around", join(second, first))
        assertEquals(was, all())
        val newer = store.fileOf(second).readBytes()
        newer[4] = 2
        java.nio.ByteBuffer.wrap(newer).putInt(60, java.util.zip.CRC32().apply { update(newer, 0, 60) }.value.toInt())
        store.fileOf(second).writeBytes(newer)
        assertFalse(cut(second, 30_000))
        assertFalse(join(first, second))
        assertArrayEquals(newer, store.fileOf(second).readBytes())
    }

    /** A folder with something in it, where a file is to be written: neither can be done to it. */
    private fun block(name: String) = File(files.dir, name).apply { mkdirs() }.also { File(it, "inside").writeText("x") }

    @Test
    fun `a cut that fails leaves the one trip there was`() {
        val id = keep(1_000_000, way(60))
        store.notes.write(id, note)
        val was = all()
        for (name in listOf("1031000.trip.new", "1031000.note.new", "$id.trip.new")) {
            val stuck = block(name)
            assertFalse(name, cut(id, 30_000))
            assertEquals(name, was, all())
            assertEquals(listOf(note), trips().map { it.note })
            stuck.deleteRecursively()
        }
        val other = keep(1_031_000, way(20))
        val both = all()
        assertFalse("another began at that very moment", cut(id, 30_000))
        assertEquals("and it is not written over, nor erased", both, all())
        store.erase(other)
        assertTrue(cut(id, 30_000))
    }

    @Test
    fun `a join that fails leaves the two there were`() {
        val first = keep(1_000_000, way(60))
        val second = keep(1_100_000, way(60, north = 900))
        store.notes.write(first, TripNote("Ida"))
        store.notes.write(second, TripNote("Volta"))
        val was = all()
        for (name in listOf("$first.trip.new", "$first.note.new")) {
            val stuck = block(name)
            assertFalse(name, join(first, second))
            assertEquals(name, was, all())
            stuck.deleteRecursively()
        }
        assertFalse("the second one would not go", TripEditor(store, null) { false }.edit(TripEdit.Join(first, second)))
        assertEquals("or its way would be there twice", was, all())
        assertEquals(listOf("Ida", "Volta"), store.entries().reversed().map { it.note.name })
        assertTrue("its name alone stayed behind", TripEditor(store, null) { !store.fileOf(it).delete() }.edit(TripEdit.Join(first, second)))
        assertEquals(listOf("Ida + Volta"), trips().map { it.note.name })
        assertClose(120 * 15, trips().single().totals.meters, off = 20)
    }

    @Test
    fun `all erased while two are being joined, the erasing waits for the join and nothing is left`() {
        val first = keep(1_000_000, way(60))
        val second = keep(1_100_000, way(60, north = 900))
        lateinit var all: CompletableFuture<Boolean>
        val editor = TripEditor(store, null) { id ->
            all = CompletableFuture.supplyAsync { store.eraseAll() }
            Thread.sleep(200)
            assertFalse("not in the middle of it", all.isDone)
            // What is put by then goes with the others.
            keep(1_200_000, way(60, north = 1_800))
            store.erase(id)
        }
        assertTrue(editor.edit(TripEdit.Join(first, second)))
        assertTrue(all.get(20, TimeUnit.SECONDS))
        assertEquals(emptySet<String>(), all().keys)
    }

    @Test
    fun `turned on again in time, the ride goes on in the last trip there is`() {
        val id = ride(120)
        assertTrue(cut(id, 60_000))
        val (first, second) = trips()
        files.clock.pass(300_000)
        ride(60)
        assertEquals("after a cut, in the second", listOf(first, second.id), listOf(trips()[0], trips()[1].id))
        assertEquals(58_000 + 301_000 + 59_000, trips()[1].totals.totalMs)
        assertTrue(join(first.id, second.id))
        files.clock.pass(300_000)
        ride(60)
        val one = trips().single()
        assertEquals("after a join, in the one", id to 119_000 + 2 * (301_000 + 59_000), one.id to one.totals.totalMs)
        assertEquals(240, store.read(id)!!.points.size)
    }

    @Test
    fun `the list says at once what was done`() {
        val id = keep(1_000_000, way(100))
        store.fileOf(id).setLastModified(FakeClock.NOON)
        assertEquals(100_000, store.entries().single().totals.totalMs)
        val length = store.fileOf(id).length()
        assertTrue(cut(id, 60_000))
        store.erase(1_061_000)
        assertTrue(join(id, keep(1_062_000, way(39, north = 5_000))))
        assertEquals(length, store.fileOf(id).length())
        assertEquals("of the same length as it was the last time it was looked at, and another", 101_000, store.entries().single().totals.totalMs)
        assertTrue(cut(id, 60_000))
        assertEquals(listOf(60_000, 39_000), store.entries().reversed().map { it.totals.totalMs })
    }

    @Test(timeout = 30_000)
    fun `a whole day is cut and joined`() {
        val id = keep(1_000_000, way(86_400))
        val was = store.fileOf(id).readBytes()
        assertTrue(cut(id, 40_000_000))
        val (first, second) = trips()
        assertTrue(join(first.id, second.id))
        assertArrayEquals(was, store.fileOf(id).readBytes())
    }

    @Test
    fun `no text of it says which trip it is`() {
        for (said in listOf(TripEdit.Cut(FakeClock.NOON, 5), TripEdit.Join(FakeClock.NOON, FakeClock.NOON), TripEditor(store, FakeClock.NOON))) assertFalse("${FakeClock.NOON}" in said.toString())
        assertNull(TripStatus(held = FakeClock.NOON).toString().find { it.isDigit() })
    }
}
