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

/** Two trips made one and separated again, with the real files: no point is lost, moved or made up, what was two comes back to the last byte, and whatever goes wrong leaves the trips as they were. */
class TripEditorTest {
    @get:Rule val folder = TemporaryFolder()
    private lateinit var files: TripFiles
    private val store get() = files.store
    private val note = TripNote("Volta da serra", "Chuva na descida")

    @Before
    fun setUp() {
        files = TripFiles(File(folder.root, "trips"))
    }

    private fun join(first: Long, second: Long, held: Long? = null) = TripEditor(store, held).edit(TripEdit.Join(first, second))

    private fun separate(id: Long, fromStart: Boolean = true, held: Long? = null) = TripEditor(store, held).edit(TripEdit.Separate(id, fromStart))

    /** What REau reads when it has just been opened, the oldest first. */
    private fun opened() = TripStore(files.dir) { files.clock.offset }

    private fun trips() = opened().entries().reversed()

    /** The trips, their notes and what they were made of, by name, with all that each file has; what is kept of the hiding ([TripCutsTest]) is not of them. */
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

    /** Three rides an hour apart, the second with a note alone and the third with none. */
    private fun three(): List<Long> {
        val ids = List(3) { ride(60 + it).also { files.clock.pass(3_600_000) } }
        store.notes.write(ids[0], note)
        store.notes.write(ids[1], TripNote("", "só a observação"))
        return ids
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
        assertEquals("nothing of the second is left but in the seam", setOf("$first.trip", "$first.note", "$first.seam"), all().keys)
        assertEquals("the offset is said once", 64L + (1 + 120) * 20, store.fileOf(first).length())
    }

    @Test
    fun `separated they are the very same files, with their names, notes, days and hours`() {
        val random = Seeded.random(7)
        for (seed in 1L..8L) {
            val made = MadeUpRide(seed).ride(120, 14.0).stand(40).ride(60, 12.0).ride(30, 15.0, heard = false).ride(100, 9.0).ride(4, 9.0, offM = 900.0).stand(700).ride(90, 20.0)
            val trip = ListBook.of(made.fixes).trips.maxBy { it.points.size }
            val first = keep(FakeClock.NOON, trip.points)
            val second = keep(first + trip.points.last().tMs + 1_000 + random.nextInt(3_600_000), way(20 + random.nextInt(40), north = 900), offsetMin = -120)
            if (seed % 2 == 0L) store.notes.write(first, TripNote("Ida $seed", "um\ndois"))
            if (seed % 3 == 0L) store.notes.write(second, TripNote("", "volta"))
            val was = all()
            val entries = trips()
            assertTrue(join(first, second))
            assertEquals("the page is told what comes back", entries, TripEditor(store, null).pieces(first))
            assertTrue(separate(first))
            assertEquals("seed $seed", was, all())
            assertEquals(entries, trips())
            store.eraseAll()
        }
    }

    @Test
    fun `a file that was still being written, or whose last record was cut short, comes back as it was`() {
        val first = keep(1_000_000, way(60))
        store.fileOf(first).writeBytes(TripFormat.header(TripHeader(-180)) + store.fileOf(first).readBytes().drop(64).toByteArray() + ByteArray(7))
        val second = keep(1_100_000, way(60, north = 900))
        val was = all()
        assertTrue(join(first, second))
        assertTrue(separate(first))
        assertEquals(was, all())
    }

    @Test
    fun `of three joined in any order, the first or the last one comes out, and the rest stays one that separates again`() {
        for (firstTwo in listOf(true, false)) {
            val ids = three()
            val (a, b, c) = ids
            val was = all()
            val joinedAb = run {
                assertTrue(join(a, b))
                all().filterKeys { it.startsWith("$a") || it.startsWith("$c") }.also { assertTrue(separate(a)) }
            }
            assertEquals(was, all())
            assertTrue(if (firstTwo) join(a, b) && join(a, c) else join(b, c) && join(a, b))
            assertEquals(ids, TripEditor(store, null).pieces(a).map { it.id })
            val whole = all()
            assertTrue(separate(a, fromStart = false))
            assertEquals("$firstTwo: the last as it was, and the first two one", joinedAb, all())
            assertTrue(separate(a))
            assertEquals(was, all())
            assertTrue(join(a, b) && join(a, c))
            assertEquals(whole, all())
            assertTrue(separate(a, fromStart = true))
            assertEquals("the first as it was", was.filterKeys { it.startsWith("$a") }, all().filterKeys { it.startsWith("$a") })
            assertEquals(listOf(b, c), TripEditor(store, null).pieces(b).map { it.id })
            assertTrue(separate(b))
            assertEquals(was, all())
            store.eraseAll()
        }
    }

    @Test
    fun `what was written of the joined one stays with the first, and the others get back their own`() {
        for (fromStart in listOf(true, false)) {
            val (a, b, c) = three()
            assertTrue(join(a, b) && join(a, c))
            val written = TripNote("A serra toda", "escrito depois")
            assertTrue(store.notes.write(a, written))
            assertTrue(separate(a, fromStart))
            assertEquals("$fromStart", written, trips().first().note)
            val rest = if (fromStart) b else a
            assertTrue(separate(rest))
            assertEquals("$fromStart", listOf(written, TripNote("", "só a observação"), TripNote()), trips().map { it.note })
            store.eraseAll()
        }
    }

    @Test
    fun `what was written after a join is not lost when more is joined to it`() {
        val (a, b, c) = three()
        assertTrue(join(a, b))
        val written = TripNote("Escrito entre as duas")
        assertTrue(store.notes.write(a, written) && join(a, c))
        assertEquals(written, trips().single().note)
        assertTrue(separate(a, fromStart = false) && separate(a))
        // The note that was left empty comes back as each had it.
        assertEquals(listOf(written.copy(text = note.text), TripNote("", "só a observação"), TripNote()), trips().map { it.note })
    }

    @Test
    fun `what the recorder added after the join goes to the last one`() {
        val first = ride(60)
        files.clock.pass(3_600_000)
        val second = ride(60)
        val was = all()
        assertTrue(join(first, second))
        files.clock.pass(300_000)
        files.clock.offset = -120
        ride(60)
        val before = seen(first)
        assertEquals("it went on in the joined one", 180, before.size)
        assertTrue(separate(first))
        assertEquals(was.getValue("$first.trip"), all().getValue("$first.trip"))
        assertEquals(before, seen(first) + seen(second))
        val last = trips().last()
        assertEquals(-180 to -120, last.startOffsetMin to last.endOffsetMin)
        assertTrue(store.isSettled(second))
        assertEquals(last.totals, store.read(second)!!.sum.totals)
    }

    @Test
    fun `a trip that was not joined here, or whose seam is not of it, has nothing to separate`() {
        val first = keep(1_000_000, way(60))
        val second = keep(1_100_000, way(60, north = 900))
        assertEquals(emptyList<TripEntry>(), TripEditor(store, null).pieces(first))
        assertFalse(separate(first))
        assertTrue(join(first, second))
        val seam = store.seams.fileOf(first).readBytes()
        for (bytes in listOf(ByteArray(0), seam.copyOf(seam.size - 1), seam.copyOf().also { it[0] = 9 })) {
            store.seams.fileOf(first).writeBytes(bytes)
            assertEquals(emptyList<TripEntry>(), TripEditor(store, null).pieces(first))
            assertFalse(separate(first))
        }
        val joined = store.fileOf(first).readBytes()
        // Longer than what the two make, so that its length alone does not tell.
        keep(first, way(200, north = 40))
        store.seams.fileOf(first).writeBytes(seam)
        assertEquals("another way under the same name", emptyList<TripEntry>(), TripEditor(store, null).pieces(first))
        assertFalse(separate(first))
        // The very records that the seam makes, under the name of another trip.
        store.fileOf(second).writeBytes(joined)
        store.seams.fileOf(second).writeBytes(seam)
        assertEquals("nor the seam of another trip", emptyList<TripEntry>(), TripEditor(store, null).pieces(second))
        assertFalse(separate(second))
    }

    @Test
    fun `another trip that began at that very moment is not written over`() {
        val first = keep(1_000_000, way(60))
        val second = keep(1_100_000, way(60, north = 900))
        val brought = store.fileOf(second).readBytes()
        assertTrue(join(first, second))
        keep(second, way(20))
        val both = all()
        assertFalse(separate(first))
        assertEquals(both, all())
        store.fileOf(second).writeBytes(brought)
        assertTrue("the very same one, brought back from a copy, is not another", separate(first))
        assertEquals(listOf(first, second), store.ids().reversed())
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
        val read = store.read(first)!!
        assertEquals("each part keeps the hours of where it was ridden", -180 to -120, read.offsetAt(read.points[60].tMs.toLong()) to read.offsetAt(read.points[61].tMs.toLong()))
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
    fun `two short ones that make no trip are not offered to be joined, and one of them with a long one is`() {
        val first = keep(1_000_000, way(4))
        val second = keep(3_000_000, way(4, north = 60))
        val long = keep(6_000_000, way(30, north = 120))
        val trips = listOf(long, second, first).map { store.entry(it)!! }
        fun beside(i: Int, held: Long? = null) = TripEditor.beside(trips[i], trips, held, store::joinMakesTrip)
        assertNull(beside(2).after)
        assertNull(beside(1).before)
        assertFalse(join(first, second))
        assertEquals("one held may still grow", true, beside(1, held = first).waits)
        assertEquals(long, beside(1).after?.id)
        assertTrue(join(second, long))
        assertTrue(separate(second))
        assertEquals(listOf(first, second, long), store.ids().reversed())
    }

    @Test
    fun `of three, the one whose separation would leave two short ones together is not offered`() {
        val first = keep(1_000_000, way(4))
        val second = keep(3_000_000, way(4, north = 60))
        val long = keep(6_000_000, way(30, north = 120))
        assertTrue(join(second, long))
        assertTrue(join(first, second))
        val parts = TripEditor(store, null).pieces(first)
        assertEquals(3, parts.size)
        assertFalse(store.splitMakesTrip(first, parts, fromStart = false))
        assertTrue(store.splitMakesTrip(first, parts, fromStart = true))
        assertFalse(separate(first, fromStart = false))
        assertTrue(separate(first, fromStart = true))
    }

    @Test
    fun `of three, two short ones that make a trip together stay so`() {
        val first = keep(1_000_000, way(6))
        val second = keep(3_000_000, way(6, north = 90))
        val long = keep(6_000_000, way(30, north = 180))
        assertTrue(join(second, long))
        assertTrue(join(first, second))
        assertTrue(store.splitMakesTrip(first, TripEditor(store, null).pieces(first), fromStart = false))
        assertTrue(separate(first, fromStart = false))
    }

    @Test
    fun `one with no points, damaged or gone since the list was read is never joined, and nothing is thrown`() {
        val empty = keep(1_000_000, emptyList())
        val short = keep(3_000_000, way(4))
        val long = keep(6_000_000, way(30, north = 60))
        val trips = listOf(long, short, empty).map { store.entry(it)!! }
        fun offered(i: Int) = TripEditor.beside(trips[i], trips, null, store::joinMakesTrip)
        assertNull(offered(1).before)
        assertNull(offered(2).after)
        assertFalse(store.joinMakesTrip(trips[2], trips[0]))
        assertFalse(join(empty, short))
        assertNull(tripContent(listOf(TripPart(store.read(empty)!!, emptyList()))))
        store.fileOf(short).appendBytes(ByteArray(TripFormat.RECORD_BYTES) { -1 })
        assertFalse(store.joinMakesTrip(trips[2], trips[1]))
        assertTrue(store.fileOf(short).delete())
        assertFalse(store.joinMakesTrip(trips[2], trips[1]))
        assertFalse(store.splitMakesTrip(short, listOf(trips[1], trips[1], trips[2]), fromStart = true))
        assertFalse(store.splitMakesTrip(long, listOf(trips[2], trips[2], trips[0]), fromStart = false))
    }

    @Test
    fun `two short ones that make a trip together are offered`() {
        val first = keep(1_000_000, way(6))
        val second = keep(3_000_000, way(6, north = 90))
        val trips = listOf(second, first).map { store.entry(it)!! }
        assertTrue(trips.all { it.totals.meters < TripRules.LEAST_TRIP_M })
        assertEquals(first, TripEditor.beside(trips[0], trips, null, store::joinMakesTrip).before?.id)
        assertTrue(join(first, second))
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
        assertFalse(join(first, second, held = first))
        assertFalse(join(first, second, held = second))
        assertFalse(join(second, broken))
        assertFalse(join(broken, first))
        assertFalse(join(first, 5))
        assertFalse(join(5, first))
        assertFalse("nor with itself", join(first, first))
        assertFalse("nor the wrong way around", join(second, first))
        assertFalse("one that is not there", separate(5))
        assertEquals(was, all())
        val newer = store.fileOf(second).readBytes()
        newer[4] = 2
        java.nio.ByteBuffer.wrap(newer).putInt(60, java.util.zip.CRC32().apply { update(newer, 0, 60) }.value.toInt())
        store.fileOf(second).writeBytes(newer)
        assertFalse(join(first, second))
        assertArrayEquals(newer, store.fileOf(second).readBytes())
    }

    @Test
    fun `a joined one that the recorder may still write to, or that is damaged, is not separated`() {
        val first = keep(1_000_000, way(60))
        assertTrue(join(first, keep(1_100_000, way(60, north = 900))))
        val was = all()
        assertFalse(separate(first, held = first))
        assertEquals(was, all())
        assertEquals("the page still knows, to say that it has to wait", 2, TripEditor(store, first).pieces(first).size)
        store.fileOf(first).appendBytes(ByteArray(TripFormat.RECORD_BYTES))
        assertFalse(separate(first))
    }

    /** A folder with something in it, where a file is to be written: neither can be done to it. */
    private fun block(name: String) = File(files.dir, name).apply { mkdirs() }.also { File(it, "inside").writeText("x") }

    /** Every name that is written whole in a join or a separation of [first] and [second], by way of which it can be made to fail. */
    private fun written(vararg ids: Long) = ids.flatMap { id -> listOf("trip", "note", "seam").map { "$id.$it.new" } } + "edit.journal.new"

    @Test
    fun `a join or a separation that fails in the middle leaves the trips as they were`() {
        val first = keep(1_000_000, way(60))
        val second = keep(1_100_000, way(60, north = 900))
        store.notes.write(first, TripNote("Ida"))
        store.notes.write(second, TripNote("Volta"))
        val was = all()
        for (name in written(first)) {
            val stuck = block(name)
            assertFalse(name, join(first, second))
            stuck.deleteRecursively()
            assertEquals(name, was, all())
        }
        assertEquals(listOf("Ida", "Volta"), trips().map { it.note.name })
        assertTrue(join(first, second))
        val one = all()
        for (name in written(first, second) - "$first.seam.new" - "$second.seam.new") {
            val stuck = block(name)
            assertFalse(name, separate(first))
            stuck.deleteRecursively()
            assertEquals(name, one, all())
        }
        assertEquals(listOf("Ida + Volta"), trips().map { it.note.name })
        assertTrue(separate(first))
        assertEquals(was, all())
    }

    @Test
    fun `a second one that would not go leaves the two there were, and a name that stays behind does not matter`() {
        val first = keep(1_000_000, way(60))
        val second = keep(1_100_000, way(60, north = 900))
        store.notes.write(second, TripNote("Volta"))
        val was = all()
        fun joinWith(wipe: (File) -> Boolean) = TripEditor(TripStore(files.dir, wipe) { files.clock.offset }, null).edit(TripEdit.Join(first, second))
        assertFalse(joinWith { it.name != "$second.trip" && it.vanish() })
        assertEquals("or its way would be there twice", was, all())
        assertTrue(joinWith { it.name != "$second.note" && it.vanish() })
        assertEquals(listOf(first), trips().map { it.id })
    }

    /** What the files are after [change] is done, whatever it was before. */
    private fun after(change: () -> Boolean): Map<String, List<Byte>> {
        assertTrue(change())
        return all()
    }

    private fun restore(files: Map<String, List<Byte>>) {
        this.files.dir.listFiles()!!.forEach { it.delete() }
        for ((name, bytes) in files) File(this.files.dir, name).writeBytes(bytes.toByteArray())
    }

    /** REau is ended when the journal is written and only [done] of the files are as it says: opened again, the rest is done, and no way is lost or there twice. */
    @Test
    fun `ended in the middle of a join or a separation, REau finishes it when it looks at the trips again`() {
        val first = keep(1_000_000, way(60))
        val second = keep(1_100_000, way(60, north = 900))
        store.notes.write(second, TripNote("Volta"))
        // They came as files: what marks them as such is in the journal too.
        for (id in listOf(first, second)) store.partials.mark(id, TripNote())
        val apart = all()
        val one = after { join(first, second) }
        for ((from, to) in listOf(apart to one, one to apart)) {
            val change = (from.keys + to.keys).associateWith { to[it]?.toByteArray() }
            val order = change.entries.sortedBy { it.value == null }
            for (done in 0..order.size) {
                restore(from)
                for ((name, bytes) in order.take(done)) if (bytes == null) File(files.dir, name).delete() else File(files.dir, name).writeBytes(bytes)
                File(files.dir, TripJournal.NAME).writeBytes(journal(change))
                assertEquals("$done of ${order.size}", to.keys.count { it.endsWith(".trip") }, opened().ids().size)
                assertEquals("$done of ${order.size}", to, all())
            }
        }
    }

    private fun journal(change: Map<String, ByteArray?>): ByteArray = ByteArrayOutputStream().also { out ->
        java.io.DataOutputStream(out).run {
            writeInt(change.size)
            for ((name, bytes) in change) {
                writeUTF(name)
                writeInt(bytes?.size ?: -1)
                bytes?.let(::write)
            }
        }
    }.toByteArray()

    @Test
    fun `the journal that the editor writes is the one that is finished`() {
        val first = keep(1_000_000, way(60))
        val second = keep(1_100_000, way(60, north = 900))
        var written: ByteArray? = null
        val log = File(files.dir, TripJournal.NAME)
        val spied = TripStore(files.dir, { file -> written = log.readBytes(); file.vanish() }) { -180 }
        assertTrue(TripEditor(spied, null).edit(TripEdit.Join(first, second)))
        assertFalse("and it goes when all is done", log.exists())
        val one = all()
        store.fileOf(first).delete()
        log.writeBytes(written!!)
        assertEquals(listOf(first), opened().ids())
        assertEquals(one, all())
    }

    @Test
    fun `what is no journal is thrown away, and one that names another file does nothing`() {
        val first = keep(1_000_000, way(60))
        val was = all()
        val outside = File(folder.root, "outside").apply { writeText("x") }
        for (bytes in listOf(ByteArray(3), journal(mapOf("$first.trip" to null, "../outside" to null)))) {
            File(files.dir, TripJournal.NAME).writeBytes(bytes)
            opened().ids()
            assertEquals(was, all())
            assertTrue(outside.exists())
        }
    }

    @Test
    fun `a trip that a copy has brought back keeps its hidden places and its name when the joined one is separated`() {
        val first = keep(1_000_000, way(60))
        val second = keep(1_100_000, way(60, north = 900))
        store.notes.write(second, TripNote("", "como era"))
        val brought = store.fileOf(second).readBytes()
        assertTrue(join(first, second))
        store.fileOf(second).writeBytes(brought)
        // What the one brought back was made of, as a copy brings it.
        val made = TripSeam(TripNote(), listOf(TripPiece(second, brought, TripNote()), TripPiece(second + 90_000, brought, TripNote()))).bytes()
        assertTrue(store.seams.write(second, made))
        val hidden = TripCut(100_000_000, 200_000_000, side = 250, order = 1)
        assertTrue(store.notes.write(second, TripNote("Da cópia")))
        assertTrue(store.cuts.add(second, listOf(hidden)))
        assertTrue(separate(first))
        assertArrayEquals("what it was made of stays", made, store.seams.fileOf(second).readBytes())
        assertEquals("or a hidden place would show", listOf(hidden), store.cuts.of(second))
        assertEquals("what is there stays, and what the seam had is with it", TripNote("Da cópia", "como era"), opened().entries().first().note)
    }

    @Test
    fun `of the name and the note each goes back as it was, unless something new was written there`() {
        val written = listOf(
            TripNote("Serra", "sol\nchuva") to TripNote("Serra", "sol"),
            TripNote("Ida + Volta", "outra coisa") to TripNote("Ida", "outra coisa"),
            TripNote("", "sol\nchuva") to TripNote("Ida", "sol"),
            TripNote("Serra", "") to TripNote("Serra", "sol"),
        )
        for ((typed, expected) in written) {
            val first = keep(1_000_000, way(60))
            val second = keep(1_100_000, way(60, north = 900))
            store.notes.write(first, TripNote("Ida", "sol"))
            store.notes.write(second, TripNote("Volta", "chuva"))
            assertTrue(join(first, second))
            assertTrue(store.notes.write(first, typed))
            assertTrue(separate(first))
            assertEquals("$typed", listOf(expected, TripNote("Volta", "chuva")), trips().map { it.note })
            store.eraseAll()
        }
    }

    /**
     * Joins [first] and [second] with the second one refusing to go, and then nothing can be written over the first: neither the join nor the way back is done, and what is left to be done waits in the journal.
     * The store is one that has been opened while there is still no room.
     */
    private fun stuck(first: Long, second: Long): Pair<TripStore, File> {
        lateinit var no: File
        val full = TripStore(files.dir, { file ->
            if (file.name != "$second.trip") return@TripStore file.vanish()
            no = block("$first.trip.new")
            false
        }) { -180 }
        assertFalse(TripEditor(full, null).edit(TripEdit.Join(first, second)))
        assertTrue(File(files.dir, TripJournal.NAME).isFile)
        return opened() to no
    }

    /**
     * A store on which nothing more fits from the second trip on: neither that one is written, nor the way back into the journal, nor the [first] as it was. [no] is what is in the way, to be taken away.
     */
    private fun full(first: Long, second: Long, no: MutableList<File>, room: () -> Boolean = { false }): TripStore {
        var written = 0
        return TripStore(files.dir, put = { file, bytes ->
            when {
                !room() && file.name == "$second.trip" -> {
                    no += block("${TripJournal.NAME}.new")
                    false
                }
                !room() && file.name == "$first.trip" && written++ > 0 -> false
                else -> file.writeWhole { it.write(bytes) }
            }
        }) { -180 }
    }

    @Test
    fun `a separation that stops with no room for the way back either waits, and is finished when there is room`() {
        val first = keep(1_000_000, way(60))
        val second = keep(1_100_000, way(60, north = 900))
        store.notes.write(second, TripNote("Volta"))
        val apart = all()
        assertTrue(join(first, second))
        val third = keep(90_000_000, way(60))
        val no = ArrayList<File>()
        val later = full(first, second, no)
        assertFalse(TripEditor(later, null).edit(TripEdit.Separate(first, fromStart = true)))
        assertTrue("what is left to be done is kept", File(files.dir, TripJournal.NAME).isFile)
        assertFalse("the first is itself again already, and the second is nowhere yet", store.fileOf(second).exists())
        val reduced = store.fileOf(first).readBytes()
        assertFalse("erased now, the first would take the second with it", later.erase(first))
        assertArrayEquals(reduced, store.fileOf(first).readBytes())
        assertTrue("another goes, and may make the room", later.erase(third))
        assertTrue(File(files.dir, TripJournal.NAME).isFile)
        no.forEach { it.deleteRecursively() }
        assertEquals(listOf(first, second), opened().ids().reversed())
        assertEquals("to the last byte", apart, all())
    }

    @Test
    fun `while a join waits with the second still in the list neither of the two is erased`() {
        val first = keep(1_000_000, way(60))
        val second = keep(1_100_000, way(60, north = 900))
        val third = keep(90_000_000, way(60))
        store.parked.keep(TripParked(second + 60_000, -180, 1, 2))
        val (later, no) = stuck(first, second)
        assertTrue(second in later.ids())
        assertFalse(later.erase(second))
        assertFalse(later.erase(first))
        assertFalse(later.eraseAsked(second))
        assertTrue("the place where the bike was left stays with its trip", later.parked.read() != null)
        assertTrue(later.erase(third))
        no.deleteRecursively()
        assertEquals("as they were", listOf(first, second), opened().ids().reversed())
        assertTrue("and then it goes", opened().erase(second))
    }

    @Test
    fun `erasing another trip finishes what was waiting, once that makes the room`() {
        val first = keep(1_000_000, way(60))
        val second = keep(1_100_000, way(60, north = 900))
        assertTrue(join(first, second))
        val third = keep(90_000_000, way(60))
        val no = ArrayList<File>()
        val later = full(first, second, no) { !store.fileOf(third).exists() }
        assertFalse(TripEditor(later, null).edit(TripEdit.Separate(first, fromStart = true)))
        no.forEach { it.deleteRecursively() }
        assertTrue(later.erase(third))
        assertTrue(store.fileOf(second).exists())
        assertFalse(File(files.dir, TripJournal.NAME).exists())
    }

    @Test
    fun `all erased while something is left to be done, the journal goes too`() {
        val first = keep(1_000_000, way(60))
        val (later, no) = stuck(first, keep(1_100_000, way(60, north = 900)))
        no.deleteRecursively()
        // Room or not, all of it goes, and nothing is finished after.
        assertTrue(later.eraseAll())
        assertEquals(emptySet<String>(), all().keys)
        assertFalse(File(files.dir, TripJournal.NAME).exists())
    }

    @Test
    fun `while something is left to be done no name is taken and nothing else is joined, or it would be undone`() {
        val first = keep(1_000_000, way(60))
        val second = keep(1_100_000, way(60, north = 900))
        val third = keep(90_000_000, way(60))
        val fourth = keep(90_100_000, way(60, north = 900))
        val (later, no) = stuck(first, second)
        assertFalse(later.notes.write(second, TripNote("Novo")))
        assertFalse(TripEditor(later, null).edit(TripEdit.Join(third, fourth)))
        no.deleteRecursively()
        assertTrue("with room again it is finished first", later.notes.write(second, TripNote("Novo")))
        assertEquals(listOf("", "", "Novo", ""), opened().entries().map { it.note.name })
    }

    @Test
    fun `what is hidden while something is left to be done is still hidden when it is done`() {
        val first = keep(1_000_000, way(60))
        val (later, no) = stuck(first, keep(1_100_000, way(60, north = 900)))
        val hidden = TripCut(100_000_000, 200_000_000, side = 250, order = 1)
        assertTrue(later.cuts.add(first, listOf(hidden)))
        no.deleteRecursively()
        assertEquals(listOf(hidden), opened().apply { ids() }.cuts.of(first))
    }

    @Test
    fun `what was half written of the journal, which has the ways, goes the next time`() {
        keep(1_000_000, way(60))
        val half = File(files.dir, "${TripJournal.NAME}.new").apply { writeText("half") }
        opened().ids()
        assertFalse(half.exists())
    }

    @Test
    fun `with no room to write the way back, the way there is kept until the files are as they were`() {
        val first = keep(1_000_000, way(60))
        val second = keep(1_100_000, way(60, north = 900))
        val was = all()
        val log = File(files.dir, TripJournal.NAME)
        var refused = false
        val during = ArrayList<Boolean>()
        val full = TripStore(files.dir, { file ->
            when {
                file.name == "$second.trip" -> {
                    block("${TripJournal.NAME}.new")
                    refused = true
                    false
                }
                else -> {
                    // A deletion on the way back: REau ended here has to find the journal.
                    if (refused) during += log.isFile
                    file.vanish()
                }
            }
        }) { -180 }
        assertFalse(TripEditor(full, null).edit(TripEdit.Join(first, second)))
        assertTrue(during.isNotEmpty() && during.all { it })
        assertFalse("done, it goes", log.exists())
        File(files.dir, "${TripJournal.NAME}.new").deleteRecursively()
        assertEquals(was, all())
    }

    @Test
    fun `erased, a joined trip leaves nothing of what it was made of, and all erased nothing is left to be done`() {
        val first = keep(1_000_000, way(60))
        assertTrue(join(first, keep(1_100_000, way(60, north = 900))))
        assertTrue("what it was made of takes room too", store.bytes() > store.fileOf(first).length() * 2)
        File(files.dir, "$first.seam.new").writeText("half")
        assertTrue(store.erase(first))
        assertEquals(emptyList<String>(), files.dir.list()!!.toList())
        assertTrue(join(keep(1_000_000, way(60)), keep(1_100_000, way(60, north = 900))))
        File(files.dir, TripJournal.NAME).writeBytes(journal(mapOf("$first.trip" to store.fileOf(first).readBytes())))
        assertTrue(store.eraseAll())
        assertEquals(emptyList<String>(), files.dir.list()!!.toList())
    }

    @Test
    fun `all erased while two are being joined, the erasing waits for the join and nothing is left`() {
        val first = keep(1_000_000, way(60))
        val second = keep(1_100_000, way(60, north = 900))
        lateinit var all: CompletableFuture<Boolean>
        lateinit var slow: TripStore
        slow = TripStore(files.dir, { file ->
            if (file.name == "$second.trip") {
                all = CompletableFuture.supplyAsync { slow.eraseAll() }
                Thread.sleep(200)
                assertFalse("not in the middle of it", all.isDone)
            }
            file.vanish()
        }) { -180 }
        // Listed already, as one in use is: the erasing has to wait for itself, and not for the first look at the trips.
        slow.ids()
        assertTrue(TripEditor(slow, null).edit(TripEdit.Join(first, second)))
        assertTrue(all.get(20, TimeUnit.SECONDS))
        assertEquals(emptySet<String>(), all().keys)
    }

    @Test
    fun `turned on again in time, the ride goes on in the last trip there is`() {
        val first = ride(60)
        files.clock.pass(3_600_000)
        val second = ride(60)
        assertTrue(join(first, second) && separate(first))
        files.clock.pass(300_000)
        ride(60)
        assertEquals("after a separation, in the second", listOf(first, second), trips().map { it.id })
        assertEquals(59_000 + 301_000 + 59_000, trips()[1].totals.totalMs)
        assertTrue(join(first, second))
        files.clock.pass(300_000)
        ride(60)
        assertEquals("after a join, in the one", listOf(first), trips().map { it.id })
        assertEquals(240, store.read(first)!!.points.size)
    }

    @Test
    fun `the list says at once what was done`() {
        val id = keep(1_000_000, way(100))
        store.fileOf(id).setLastModified(FakeClock.NOON)
        assertEquals(listOf(100_000), store.entries().map { it.totals.totalMs })
        assertTrue(join(id, keep(1_200_000, way(39, north = 5_000))))
        assertEquals(listOf(239_000), store.entries().map { it.totals.totalMs })
        assertTrue(separate(id))
        assertEquals(listOf(100_000, 39_000), store.entries().reversed().map { it.totals.totalMs })
    }

    @Test(timeout = 30_000)
    fun `a whole day is joined and separated`() {
        val id = keep(1_000_000, way(80_000))
        val was = store.fileOf(id).readBytes()
        val next = keep(1_000_000 + 81_000_000, way(3_000, north = 1_200_000))
        assertTrue(join(id, next))
        assertTrue(separate(id))
        assertArrayEquals(was, store.fileOf(id).readBytes())
    }

    @Test
    fun `no text of it says which trip it is`() {
        val id = FakeClock.NOON
        val piece = TripPiece(id, ByteArray(0), note)
        for (said in listOf(TripEdit.Join(id, id), TripEdit.Separate(id, true), TripEditor(store, id), piece, TripSeam(note, listOf(piece)), TripSeams(files.dir), TripJournal(files.dir) {})) {
            assertFalse(said.toString(), "$id" in said.toString() || "serra" in said.toString())
        }
        assertNull(TripStatus(held = id).toString().find { it.isDigit() })
    }
}
