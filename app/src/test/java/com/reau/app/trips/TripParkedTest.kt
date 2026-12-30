package com.reau.app.trips

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** "Onde estacionei": which trip's end is offered, which of its points, and when none is. */
class TripParkedTest {
    @get:Rule val folder = TemporaryFolder()
    private lateinit var files: TripFiles
    private val store get() = files.store

    @Before
    fun setUp() {
        files = TripFiles(File(folder.root, "trips"))
    }

    private fun parked() = TripParked.of(store.entries(), store, files.clock.wallMs())

    /** One trip of [seconds], and time enough after it for the next to be another. */
    private fun trip(seconds: Int = 60): TripEntry {
        files.turnOn().ride(seconds).turnOff()
        files.clock.pass(2 * TripRules.PAUSE_MS)
        return store.entries().first()
    }

    /** What the file of the trip [id] has as its last point, read whole, as a map app is to get it. */
    private fun lastOf(id: Long) = store.read(id)!!.points.last().let { "%.7f,%.7f".format(Locale.ROOT, it.lat, it.lon) }.let { "geo:$it?q=$it" }

    @Test
    fun `with no trip ever recorded there is nothing to offer`() {
        assertNull(parked())
    }

    @Test
    fun `it is the end of the last trip, whatever the language of the phone`() {
        trip()
        val last = trip(90)
        val had = Locale.getDefault()
        try {
            // Commas for the point of the decimals, and digits of its own.
            Locale.setDefault(Locale.forLanguageTag("ar-EG-u-nu-arab"))
            val place = parked()!!.place
            assertTrue(place, Regex("""geo:-?\d+\.\d{7},-?\d+\.\d{7}\?q=-?\d+\.\d{7},-?\d+\.\d{7}""").matches(place))
        } finally {
            Locale.setDefault(had)
        }
        assertEquals(lastOf(last.id), parked()!!.place)
        assertEquals(last.endMs, parked()!!.endMs)
        assertEquals(last.endOffsetMin, parked()!!.offsetMin)
        assertEquals("TripParked", parked().toString())
    }

    @Test
    fun `the last is the one that ended last, in whatever order they come and whatever they are called`() {
        val first = trip()
        val last = trip(90)
        assertTrue(store.notes.write(first.id, TripNote("Zulu")))
        assertTrue(store.notes.write(last.id, TripNote("Alfa")))
        for (order in listOf(store.entries(), store.entries().reversed())) {
            assertEquals(last.endMs, TripParked.of(order, store, files.clock.wallMs())!!.endMs)
        }
        // One that began before and ended after, as two phones' clocks make of a trip brought back.
        val long = first.copy(totals = first.totals.copy(movingMs = (last.endMs - first.id).toInt() + 1_000))
        assertEquals(long.endMs, TripParked.of(listOf(last, long), store, files.clock.wallMs())!!.endMs)
    }

    @Test
    fun `a trip dated ahead of now was written with the time wrong, and is not the last one`() {
        val last = trip()
        val ahead = last.copy(id = files.clock.wallMs() + 3_600_000)
        assertEquals(last.endMs, TripParked.of(listOf(ahead, last), store, files.clock.wallMs())!!.endMs)
        assertNull(TripParked.of(listOf(ahead), store, files.clock.wallMs()))
        // Some seconds are the network setting the clock.
        assertTrue(TripParked.of(listOf(last), store, last.id - 30_000) != null)
    }

    @Test
    fun `an erased trip takes its point with it`() {
        val first = trip()
        val last = trip(90)
        assertNotEquals(lastOf(first.id), lastOf(last.id))
        assertTrue(store.erase(last.id))
        assertEquals(lastOf(first.id), parked()!!.place)
        assertTrue(store.erase(first.id))
        assertNull(parked())
    }

    @Test
    fun `a last trip of a later version offers nothing, and no older one stands in`() {
        trip()
        val last = trip()
        val file = store.fileOf(last.id)
        val bytes = file.readBytes()
        bytes[4] = (TripFormat.VERSION + 1).toByte()
        val sum = java.util.zip.CRC32().apply { update(bytes, 0, TripFormat.HEADER_BYTES - 4) }.value.toInt()
        java.nio.ByteBuffer.wrap(bytes).putInt(TripFormat.HEADER_BYTES - 4, sum)
        val written = file.lastModified()
        file.writeBytes(bytes)
        // The list keeps what a file of the same length and time said.
        assertTrue(file.setLastModified(written + 2_000))
        assertFalse(store.entries().first().readable)
        assertNull(parked())
    }

    @Test
    fun `a last trip with no point left offers nothing, and no older one stands in`() {
        trip()
        val last = trip()
        val file = store.fileOf(last.id)
        // The top still has its numbers, and none of what came after it is whole.
        RandomAccessFile(file, "rw").use {
            it.seek(TripFormat.HEADER_BYTES.toLong())
            it.write(ByteArray(file.length().toInt() - TripFormat.HEADER_BYTES) { 7 })
        }
        assertEquals("still in the list", last.id, store.entries().first().id)
        assertNull(parked())
    }

    @Test
    fun `a record cut short or damaged at the end is passed over for the one before it`() {
        val last = trip()
        val place = lastOf(last.id)
        store.fileOf(last.id).appendBytes(ByteArray(TripFormat.RECORD_BYTES) { 7 } + ByteArray(5))
        assertEquals(place, parked()!!.place)
    }

    @Test
    fun `a trip cut in two ends where it ended, and two made one end where the second did`() {
        val whole = trip(120)
        val end = lastOf(whole.id)
        assertTrue(TripEditor(store, held = null).edit(TripEdit.Cut(whole.id, 60_000)))
        val (second, first) = store.entries()
        assertEquals(end, parked()!!.place)
        assertEquals(second.endMs, parked()!!.endMs)
        assertTrue(TripEditor(store, held = null).edit(TripEdit.Join(first.id, second.id)))
        assertEquals(end, parked()!!.place)
        assertEquals(whole.endMs, parked()!!.endMs)
    }

    @Test
    fun `a trip brought back from a copy has its end too`() {
        val last = trip()
        val place = lastOf(last.id)
        val copy = ByteArrayOutputStream().also { TripCopy(store).write(it) }.toByteArray()
        assertTrue(store.eraseAll())
        assertNull(parked())
        assertEquals(1, TripCopy(store).read(ByteArrayInputStream(copy)).added)
        assertEquals(place, parked()!!.place)
    }

    @Test
    fun `a reading that is not sure of the place is not where the bike was left`() {
        val rig = TripRig(File(folder.root, "rig"))
        rig.turnOn(TripRig.DASH).ride(120).turnOff()
        val good = rig.store.read(rig.store.ids().single())!!.points.last()
        rig.turnOn(TripRig.DASH).ride(60, errorM = 60f).turnOff()
        val after = TripParked.of(rig.trips, rig.store, rig.clock.wallMs())!!
        assertEquals("%.7f,%.7f".format(Locale.ROOT, good.lat, good.lon), after.place.substringAfter("?q="))
    }

    @Test
    fun `while a trip is under way there is no end to offer, and one that only waits out its pause has one`() {
        val rig = TripRig(File(folder.root, "rig"))
        rig.turnOn(TripRig.DASH).ride(60)
        assertEquals(TripMoment.MOVING, rig.moment)
        assertTrue(rig.status.value.onTheWay)
        rig.stand(60)
        assertEquals(TripMoment.STANDING, rig.moment)
        assertTrue("a red light is no end", rig.status.value.onTheWay)
        rig.now(TripRig.SEARCHING).stand((TripRules.ALONE_MS / 1_000).toInt() + 30)
        assertEquals("the bike was switched off", TripMoment.WAITING, rig.moment)
        assertTrue("the trip may still go on", rig.status.value.held != null)
        assertFalse(rig.status.value.onTheWay)
        rig.turnOff()
        assertFalse(rig.status.value.onTheWay)
    }

    @Test
    fun `after a failure to write, the bike may be on its way`() {
        assertTrue(TripStatus(TripMoment.FAILED, held = 5).onTheWay)
        assertFalse(TripStatus(TripMoment.FAILED).onTheWay)
        assertFalse(TripStatus(TripMoment.WAITING, held = 5).onTheWay)
        assertTrue(TripStatus(TripMoment.SEARCHING, current = 5).onTheWay)
    }
}
