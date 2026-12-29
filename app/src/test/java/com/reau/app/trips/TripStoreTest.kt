package com.reau.app.trips

import com.reau.app.fuzz.Seeded
import java.io.File
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Reading the trips back: whole, cut short, damaged and from a later version; and erasing them. */
class TripStoreTest {
    @get:Rule val folder = TemporaryFolder()
    private lateinit var files: TripFiles
    private val store get() = files.store

    @Before
    fun setUp() {
        files = TripFiles(File(folder.root, "trips"))
    }

    /** What REau reads when it has just been opened, with nothing of before in the memory. */
    private fun opened() = TripStore(files.dir) { files.clock.offset }.entries()

    /** One trip of a minute, over; its file. */
    private fun oneTrip(): File {
        files.ride(60).turnOff()
        return store.fileOf(store.ids().single())
    }

    @Test
    fun `with no folder there are no trips`() {
        assertEquals(emptyList<Any>(), store.entries())
        assertNull(store.read(5))
        assertNull(store.entry(5))
        assertEquals(0L, store.bytes())
        store.eraseAll()
        assertTrue("what is not there is gone", store.erase(5))
    }

    @Test
    fun `a trip is read back as it was recorded`() {
        val file = oneTrip()
        val entry = store.entries().single()
        assertEquals("it began at its first reading", FakeClock.NOON + 1_000, entry.id)
        assertEquals("${entry.id}.trip", file.name)
        assertEquals(-180, entry.startOffsetMin)
        assertEquals(59_000, entry.totals.totalMs)
        assertEquals(FakeClock.NOON + 60_000, entry.endMs)
        assertEquals(59 * 15.0, entry.totals.meters.toDouble(), 2.0)
        val reading = store.read(entry.id)!!
        assertEquals(60, reading.points.size)
        assertFalse(reading.damaged)
        assertEquals("what was added up while it was recorded is what its points give", entry, reading.entry { 0 })
        assertEquals("the header, the offset and sixty points", 64L + 61 * 20, file.length())
        assertEquals(file.length(), store.bytes())
        assertTrue(store.read(entry.id, keepPoints = false)!!.points.isEmpty())
    }

    @Test
    fun `a file is opened again only when its length is another, or it was written since`() {
        val file = oneTrip()
        val written = file.lastModified()
        val first = store.entries().single()
        val whole = file.readBytes()
        file.writeBytes(ByteArray(whole.size) { -1 })
        file.setLastModified(written)
        assertEquals("the same length and time: what it said before, and it was not opened", listOf(first), store.entries())
        file.setLastModified(written + 5_000)
        assertEquals("cut and joined it may have the length it had, and say something else", emptyList<TripEntry>(), store.entries())
        file.writeBytes(whole.copyOf(whole.size - 20))
        file.setLastModified(written)
        assertEquals(first.totals.totalMs - 1_000, store.entries().single().totals.totalMs)
        files.turnOn().ride(120)
        files.writer.flush(toDisk = false)
        val growing = store.entries().single().totals.meters
        files.ride(60)
        files.writer.flush(toDisk = false)
        assertTrue("the trip under way grows from one look to the next", store.entries().single().totals.meters > growing + 800)
        file.delete()
        assertEquals("and one that is gone is out", emptyList<TripEntry>(), store.entries())
    }

    @Test
    fun `the last record cut at any byte loses itself and nothing else`() {
        val file = oneTrip()
        val whole = file.readBytes()
        for (left in 0..19) {
            file.writeBytes(whole.copyOf(whole.size - 20 + left))
            val reading = store.read(store.ids().single())!!
            assertEquals("$left bytes left", 59, reading.points.size)
            assertFalse(reading.damaged)
            assertEquals("the totals at the top are of a longer file", 58_000, store.entries().single().totals.totalMs)
        }
    }

    @Test
    fun `zeros at the end are no points`() {
        val file = oneTrip()
        file.appendBytes(ByteArray(4_096))
        val reading = store.read(store.ids().single())!!
        assertEquals(60, reading.points.size)
        assertTrue(reading.damaged)
        assertEquals(59_000, store.entries().single().totals.totalMs)
    }

    @Test
    fun `one damaged record is skipped and said`() {
        val file = oneTrip()
        val whole = file.readBytes()
        file.writeBytes(whole.copyOf().also { it[64 + 30 * 20 + 5] = 99 })
        val reading = store.read(store.ids().single())!!
        assertEquals(59, reading.points.size)
        assertTrue(reading.damaged)
        assertEquals(59_000, reading.entry { 0 }.totals.totalMs)
        assertTrue(reading.points.zipWithNext().all { (a, b) -> a.tMs < b.tMs })
    }

    @Test
    fun `a damaged header is said again by the points`() {
        val file = oneTrip()
        val wanted = store.entries().single()
        file.writeBytes(file.readBytes().also { it[20] = 99 })
        assertEquals(wanted, opened().single())
        assertFalse(store.isSettled(wanted.id))
        file.writeBytes(ByteArray(64) + file.readBytes().drop(64))
        assertEquals(wanted, opened().single())
    }

    @Test
    fun `the totals of other rules are not believed`() {
        val file = oneTrip()
        val wanted = store.entries().single()
        val old = TripFormat.header(TripHeader(-180, -180, TripTotals(meters = 999_999), covered = 61 * 20, rules = 0))
        file.writeBytes(old + file.readBytes().drop(64))
        assertEquals(wanted, opened().single())
        val now = TripFormat.header(TripHeader(-180, -180, TripTotals(meters = 999_999), covered = 61 * 20))
        file.writeBytes(now + file.readBytes().drop(64))
        assertEquals("the list opens no more than the top of a file", 999_999, opened().single().totals.meters)
    }

    @Test
    fun `a file of a later version is there, unread, and is not touched`() {
        val file = oneTrip()
        val bytes = file.readBytes()
        bytes[4] = 2
        java.nio.ByteBuffer.wrap(bytes).putInt(60, java.util.zip.CRC32().apply { update(bytes, 0, 60) }.value.toInt())
        file.writeBytes(bytes)
        val entry = store.entries().single()
        assertFalse(entry.readable)
        assertEquals(TripTotals(), entry.totals)
        assertNull(store.read(entry.id))
        files.clock.pass(60_000)
        files.turnOn().ride(60).turnOff().turnOn()
        assertArrayEquals(bytes, file.readBytes())
        assertEquals("and the ride goes to another", 2, store.entries().size)
    }

    @Test
    fun `any bytes in a file stop nothing`() {
        val random = Seeded.random(3)
        files.dir.mkdirs()
        repeat(300) { round ->
            val bytes = ByteArray(random.nextInt(400)).also(random::nextBytes)
            if (round % 3 == 0 && bytes.size > 64) TripFormat.header(TripHeader(0)).copyInto(bytes)
            store.fileOf(1L + round).writeBytes(bytes)
        }
        store.entries()
        store.ids().forEach { store.read(it) }
        files.turnOn().ride(60).turnOff()
        assertTrue(store.entries().any { it.totals.totalMs == 59_000 })
    }

    @Test
    fun `only the files named as trips are trips`() {
        oneTrip()
        for (name in listOf("notes.txt", "abc.trip", ".trip", "-5.trip", "0.trip", "99999999999999999999.trip")) File(files.dir, name).writeText("x")
        File(files.dir, "7.trip").mkdirs()
        assertEquals(1, store.entries().size)
        store.eraseAll()
        assertTrue(File(files.dir, "notes.txt").isFile)
    }

    @Test
    fun `the newest comes first, and the too short are left out`() {
        val first = oneTrip()
        files.clock.pass(TripRules.PAUSE_MS + 1_000)
        files.turnOn().ride(60).turnOff()
        files.clock.pass(TripRules.PAUSE_MS + 1_000)
        files.turnOn().ride(8)
        files.writer.flush()
        assertEquals("a file is there", 3, store.ids().size)
        val shown = store.entries().map { it.id }
        assertEquals(2, shown.size)
        assertTrue(shown[0] > shown[1])
        assertEquals("${shown[1]}.trip", first.name)
    }

    @Test
    fun `one is erased, and then all`() {
        repeat(3) {
            files.turnOn().ride(60).turnOff()
            files.clock.pass(TripRules.PAUSE_MS + 1_000)
        }
        val ids = store.ids()
        assertTrue(store.erase(ids[1]))
        assertEquals(listOf(ids[0], ids[2]), store.entries().map { it.id })
        assertTrue(store.eraseAll())
        assertEquals(0, files.dir.list()!!.size)
    }

    @Test
    fun `one that cannot be erased is told of, and holds back none of the others`() {
        repeat(2) {
            files.turnOn().ride(60).turnOff()
            files.clock.pass(TripRules.PAUSE_MS + 1_000)
        }
        // The newest of all, so the first to be tried: a folder with something in it is not deleted.
        val stuck = File(files.dir, "${files.clock.wallMs()}.trip").apply { mkdirs() }
        File(stuck, "inside").writeText("x")
        assertFalse(store.eraseAll())
        assertFalse("and alone", store.erase(files.clock.wallMs()))
        assertEquals(listOf(stuck.name), files.dir.list()!!.toList())
    }

    @Test
    fun `an hour takes seventy two kilobytes`() {
        files.ride(3_600).turnOff()
        assertEquals(72_000.0, store.bytes().toDouble(), 100.0)
    }

    @Test
    fun `no text of it says when a trip was`() {
        val id = store.ids().firstOrNull() ?: oneTrip().let { store.ids().single() }
        assertEquals("TripEntry", store.entry(id).toString())
        assertFalse(store.read(id).toString().contains(id.toString()))
        assertNotEquals(id.toString(), TripFormat.header(store.fileOf(id).readBytes().copyOf(64)).toString())
    }
}
