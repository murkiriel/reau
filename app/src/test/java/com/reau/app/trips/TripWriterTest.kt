package com.reau.app.trips

import java.io.File
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Writing the trips: a pause that goes on in the same file, the app ended in the middle, the clocks that change, and nothing left of what was no trip. */
class TripWriterTest {
    @get:Rule val folder = TemporaryFolder()
    private lateinit var files: TripFiles
    private val clock get() = files.clock
    private val store get() = files.store

    @Before
    fun setUp() {
        files = TripFiles(File(folder.root, "trips"))
    }

    /** The one trip there is, as REau reads it when it has just been opened. */
    private fun only() = TripStore(files.dir) { files.clock.offset }.entries().single()

    @Test
    fun `turned off and on again within the pause it is one trip`() {
        files.turnOn().ride(60).turnOff()
        assertTrue(store.isSettled(only().id))
        clock.pass(TripRules.PAUSE_MS - 1_000)
        files.turnOn().ride(60)
        files.writer.flush()
        assertFalse("being written again, the totals at the top are not of all of it", store.isSettled(only().id))
        files.turnOff()
        assertEquals(60_000 + 1_200_000 + 59_000 - 1_000, only().totals.totalMs)
        assertEquals("the pause was at the same place", 1_200_000, only().totals.standingMs)
        assertEquals(120, store.read(only().id)!!.points.size)
        assertEquals(only(), store.read(only().id)!!.entry { 0 })
    }

    /** A trip of a minute, reduced to nothing by a change that stopped in the middle, with its way back in the journal until there is [room]. Returns the trip as it was. */
    private fun leftHalfDone(room: () -> Boolean): Pair<Long, ByteArray> {
        var writes = 0
        files = TripFiles(File(folder.root, "full"), put = { file, bytes -> (room() || writes++ == 0) && file.writeWhole { it.write(bytes) } })
        files.turnOn().ride(60).turnOff()
        val id = store.ids().single()
        val was = store.fileOf(id).readBytes()
        assertFalse(store.journal.apply(linkedMapOf("$id.trip" to was.copyOf(TripFormat.HEADER_BYTES), "7.note" to byteArrayOf(1))))
        assertTrue(File(files.dir, TripJournal.NAME).isFile)
        return id to was
    }

    @Test
    fun `a trip that a change left half done waits for is not gone on with, and nothing ridden meanwhile is lost`() {
        var room = false
        val (id, was) = leftHalfDone { room }
        clock.pass(60_000)
        files.turnOn().ride(60).turnOff()
        assertEquals("a trip of its own", 2, store.ids().size)
        room = true
        assertTrue(store.journal.finish())
        assertArrayEquals("as it was", was, store.fileOf(id).readBytes())
        assertEquals(60, store.read(store.ids().first { it != id })!!.points.size)
    }

    @Test
    fun `with room again the change is done first, and the trip goes on`() {
        var room = false
        val (id, _) = leftHalfDone { room }
        room = true
        clock.pass(60_000)
        files.turnOn().ride(60).turnOff()
        assertEquals(listOf(id), store.ids())
        assertEquals("the minute of before and the one of after", 120, store.read(id)!!.points.size)
    }

    @Test
    fun `a longer pause, or none with the bike moving, makes the trips there are`() {
        files.turnOn().ride(60).turnOff()
        clock.pass(TripRules.PAUSE_MS)
        files.turnOn().ride(60).turnOff()
        assertEquals("the first reading comes a second after the limit", 2, store.entries().size)
        clock.pass(5 * TripRules.PAUSE_MS)
        files.ride(60).turnOff()
        assertEquals("REau left on over a long stop too", 3, store.entries().size)
    }

    @Test
    fun `the app ended in the middle loses what was not written, and goes on`() {
        files.turnOn().ride(60)
        files.writer.flush()
        files.ride(7)
        // Ended here: no turnOff.
        clock.pass(30_000)
        assertEquals(59_000, only().totals.totalMs)
        files.turnOn().ride(60).turnOff()
        val totals = only().totals
        assertEquals("the seconds not seen are with no GPS", 38_000, totals.lostMs)
        assertEquals(59_000 + 38_000 + 59_000, totals.totalMs)
        assertEquals("and their way counts in a straight line", (59 + 8 + 59) * 15.0, totals.meters.toDouble(), 3.0)
    }

    @Test
    fun `a record cut short goes before the next ones, which are found`() {
        files.turnOn().ride(60)
        files.writer.flush()
        val file = store.fileOf(only().id)
        file.appendBytes(ByteArray(13) { 7 })
        files.turnOn().ride(60).turnOff()
        val reading = store.read(only().id)!!
        assertEquals(120, reading.points.size)
        assertFalse(reading.damaged)
        assertEquals(0, (file.length() - 64) % 20)
    }

    @Test
    fun `the phone turned off and on measures the pause by the time of day`() {
        files.turnOn().ride(60).turnOff()
        clock.restart(600_000)
        files.turnOn().ride(60).turnOff()
        assertEquals(601_000, only().totals.standingMs)
        clock.restart(1_300_000)
        files.turnOn().ride(60).turnOff()
        assertEquals(2, store.entries().size)
    }

    @Test
    fun `the time of day set back a little changes nothing, and set to another day begins another trip`() {
        files.turnOn().ride(60).turnOff()
        clock.pass(10_000)
        clock.set(-40_000)
        files.turnOn().ride(60).turnOff()
        val points = store.read(only().id)!!.points
        assertEquals(120, points.size)
        assertTrue("the points never go back", points.zipWithNext().all { (a, b) -> a.tMs <= b.tMs })
        clock.set(-86_400_000)
        files.turnOn().ride(60).turnOff()
        assertEquals(2, store.entries().size)
    }

    @Test
    fun `a trip from ahead, of a day when the clock was wrong, does not keep the ones after it from going on`() {
        clock.set(86_400_000)
        files.turnOn().ride(60).turnOff()
        clock.set(-86_400_000)
        repeat(3) {
            clock.pass(60_000)
            files.turnOn().ride(60).turnOff()
        }
        assertEquals("the one from ahead, and one with two pauses", 2, store.entries().size)
        assertEquals(3 * 59_000 + 2 * 61_000, store.entries().last().totals.totalMs)
    }

    @Test
    fun `a trip that has just begun goes on with the time of day set back to before it`() {
        files.turnOn().ride(20).turnOff()
        clock.pass(5_000)
        clock.set(-50_000)
        files.turnOn().ride(20).turnOff()
        assertEquals(1, store.entries().size)
    }

    @Test
    fun `two trips that start at the same time of day are two files`() {
        files.turnOn().ride(90).turnOff()
        val first = store.fileOf(only().id)
        val before = first.readBytes()
        clock.pass(TripRules.PAUSE_MS * 2)
        // Back to where the clock was before the first ride, as in a phone whose time was wrong.
        clock.set(-(TripRules.PAUSE_MS * 2 + 90_000))
        files.turnOn().ride(60).turnOff()
        assertEquals(2, store.entries().size)
        assertArrayEquals(before, first.readBytes())
    }

    @Test
    fun `a border crossed, or the clocks changed at night, is in the hour of arrival alone`() {
        files.turnOn().ride(60)
        clock.offset = -120
        files.ride(60).turnOff()
        assertEquals(-180 to -120, only().startOffsetMin to only().endOffsetMin)
        assertEquals("the time does not change", 119_000, only().totals.totalMs)
        files.turnOn().ride(60).turnOff()
        assertEquals("said once", 64L + (2 + 180) * 20, store.fileOf(only().id).length())
        clock.offset = 60
        files.turnOn().ride(60).turnOff()
        assertEquals(-180 to 60, only().startOffsetMin to only().endOffsetMin)
    }

    @Test
    fun `a trip belongs to the time it began, over midnight too`() {
        clock.pass(9 * 3_600_000L - 30_000)
        files.turnOn().ride(120).turnOff()
        val start = java.time.Instant.ofEpochMilli(only().id).atOffset(java.time.ZoneOffset.UTC)
        val end = java.time.Instant.ofEpochMilli(only().endMs).atOffset(java.time.ZoneOffset.UTC)
        assertEquals(21 to 22, start.dayOfMonth to end.dayOfMonth)
    }

    @Test
    fun `too short to be a trip, it leaves no file`() {
        files.turnOn().ride(8).turnOff()
        assertEquals(0, files.dir.list()!!.size)
        files.turnOn().ride(8)
        files.writer.flush()
        assertEquals("only once it is over", 1, files.dir.list()!!.size)
        files.turnOn().ride(8).turnOff()
        assertEquals("and it goes on like any other", 1, store.entries().size)
    }

    @Test
    fun `what the phone ended in the middle gets its totals when REau is turned on again`() {
        files.turnOn().ride(60)
        files.writer.flush()
        val long = store.ids().first()
        clock.pass(TripRules.PAUSE_MS * 2)
        files.turnOn()
        assertTrue(store.isSettled(long))
        assertEquals(59_000, only().totals.totalMs)
        files.ride(8)
        files.writer.flush()
        files.turnOn()
        assertEquals("one that may still go on is left as it is", 2, store.ids().size)
        assertFalse(store.isSettled(store.ids().first()))
        clock.pass(TripRules.PAUSE_MS * 2)
        files.turnOn()
        assertEquals("and one too short goes when it is over", listOf(long), store.ids())
    }

    @Test
    fun `a file that cannot be put in order holds nothing back`() {
        files.turnOn().ride(60)
        files.writer.flush()
        clock.pass(TripRules.PAUSE_MS * 2)
        assumeTrue(store.fileOf(store.ids().single()).run { setWritable(false) && !canWrite() })
        files.turnOn().ride(60).turnOff()
        assertEquals("both are in the list, the first by its points", 2, store.entries().size)
    }

    @Test
    fun `a damaged file is not touched, short as it may look`() {
        files.dir.mkdirs()
        val bytes = TripFormat.header(TripHeader(0)) + ByteArray(2_000) { 7 }
        store.fileOf(5).writeBytes(bytes)
        files.turnOn().turnOff()
        assertArrayEquals(bytes, store.fileOf(5).readBytes())
    }

    @Test
    fun `an erased trip does not come back`() {
        files.turnOn().ride(60)
        val id = files.writer.current!!
        files.writer.forget()
        files.boundary.forget()
        store.erase(id)
        assertNull(files.writer.current)
        files.ride(60).turnOff()
        assertTrue(only().id > id)
        assertEquals(59_000, only().totals.totalMs)
    }

    @Test
    fun `an erased trip does not grow again even if its file is still there`() {
        files.turnOn().ride(60)
        files.writer.flush()
        files.writer.forget()
        files.ride(60).turnOff()
        assertEquals(2, store.entries().size)
    }

    @Test
    fun `a trip erased under it begins again as another`() {
        files.turnOn().ride(60).turnOff()
        files.turnOn()
        store.eraseAll()
        files.ride(60).turnOff()
        assertEquals(59_000, only().totals.totalMs)
    }

    @Test
    fun `after a failed write it goes on in the same file`() {
        files.turnOn().ride(60)
        files.writer.flush()
        files.ride(5)
        files.writer.abandon()
        assertNull(files.writer.current)
        files.ride(60).turnOff()
        assertEquals(120, store.read(only().id)!!.points.size)
        assertEquals("the five not written are a hole", 124_000, only().totals.totalMs)
    }

    @Test
    fun `a folder that cannot be made fails, and leaves nothing half open`() {
        files.dir.writeText("a file where the folder should be")
        files.turnOn()
        assertTrue(runCatching { files.ride(60) }.exceptionOrNull() is java.io.IOException)
        files.writer.abandon()
        assertNull(files.writer.current)
        files.dir.delete()
        files.ride(60).turnOff()
        assertEquals(1, store.entries().size)
    }

    @Test
    fun `nothing is written before it has to be, nor twice`() {
        files.turnOn().ride(60)
        val file = store.fileOf(files.writer.current!!)
        assertEquals("only the header", 64L, file.length())
        files.writer.flush()
        val written = file.length()
        files.writer.flush()
        files.writer.flush(toDisk = true)
        assertEquals(written, file.length())
        assertEquals(64L + 61 * 20, written)
        files.turnOff()
        files.turnOff()
        assertEquals(written, file.length())
    }
}
