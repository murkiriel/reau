package com.reau.app.trips

import com.reau.app.bikes.Bike
import com.reau.app.bikes.BikeBook
import com.reau.app.bikes.BikePrint
import com.reau.app.bikes.connectedDash
import com.reau.app.bikes.forget
import com.reau.app.data.KeystoreBackedPrefsTest.FakePrefs
import com.reau.app.settings.PanelType
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipInputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Of which motorcycle each trip and each place is. */
class TripBikesTest {
    @get:Rule val folder = TemporaryFolder()
    private lateinit var rig: TripRig
    private val store get() = rig.store
    private val book = BikeBook(FakePrefs())

    @Before
    fun setUp() {
        rig = TripRig(File(folder.root, "trips"))
        store.book = book
        book.connectedDash("RE_ZZ99_000111", 1)
        book.connectedDash("RE_ZZ99_000222", 2)
    }

    private val bikes get() = rig.trips.map { it.bike }

    private fun later() = rig.apply { clock.pass(2 * TripRules.PAUSE_MS) }

    private fun ride(bike: Int?) {
        rig.phone.bike = bike
        rig.turnOn(TripRig.DASH).ride(60).turnOff()
        later()
    }

    @Test
    fun `each trip is of the motorcycle connected, and its file does not change for it`() {
        ride(1)
        ride(2)
        assertEquals(listOf(2, 1), bikes)
        val id = store.ids().first()
        assertEquals("2", File(rig.dir, "$id.bike").readText())
        assertNotNull(store.read(id))
    }

    @Test
    fun `a trip begun before the motorcycle is known is given it once it is`() {
        rig.phone.bike = null
        rig.turnOn(TripRig.DASH).ride(30)
        assertEquals(listOf(null), bikes)
        rig.phone.bike = 1
        rig.ride(30).turnOff()
        assertEquals(listOf(1), bikes)
    }

    @Test
    fun `another motorcycle in the same recording begins another trip`() {
        rig.phone.bike = 1
        rig.turnOn(TripRig.DASH).ride(60)
        rig.phone.bike = 2
        rig.ride(60).turnOff()
        assertEquals(listOf(2, 1), bikes)
    }

    @Test
    fun `another motorcycle within the pause of the last trip does not go on in it`() {
        rig.phone.bike = 1
        rig.turnOn(TripRig.DASH).ride(60).turnOff()
        rig.clock.pass(60_000)
        rig.phone.bike = 2
        rig.turnOn(TripRig.DASH).ride(60).turnOff()
        assertEquals(listOf(2, 1), bikes)
    }

    @Test
    fun `a new connection that is not yet known is not taken for the motorcycle before`() {
        rig.phone.bike = 1
        rig.turnOn(TripRig.DASH).ride(60).now(TripRig.DASH_LOST).ride(2 * 360)
        rig.phone.bike = null
        later()
        rig.now(TripRig.DASH).ride(60)
        assertEquals(listOf(null, 1), bikes)
    }

    @Test
    fun `after a short gap, nothing goes to the place of the motorcycle before until it is known which is connected`() {
        rig.phone.bike = 1
        rig.turnOn(TripRig.DASH).ride(60).now(TripRig.DASH_LOST).ride(2)
        val before = store.bikeSpots.of(1).read()!!.line()
        rig.phone.bike = null
        rig.now(TripRig.DASH).ride(300).turnOff()
        assertEquals(before, store.bikeSpots.of(1).read()!!.line())
    }

    @Test
    fun `a motorcycle with no place of its own shows the one of none, when it is the only one paired here`() {
        val spot = TripParked(5, -180, 10_000_000, 20_000_000)
        store.parked.keep(spot)
        assertEquals(null, store.parkedOf(false).read())
        book.forget(2)
        book.add(Bike(0, PanelType.DASH, print = BikePrint("0".repeat(32), "0".repeat(32))))
        book.current = null
        assertEquals("the forgotten and the imported are not counted, nor shown by themselves", spot.line(), store.parkedOf(false).read()!!.line())
        store.bikeSpots.of(1).keep(TripParked(9, -180, 10_000_000, 20_000_000))
        assertEquals(9L, store.parkedOf(false).read()!!.atMs)
    }

    @Test
    fun `each motorcycle has its place, and one connecting does not touch the other's`() {
        ride(1)
        val first = store.bikeSpots.of(1).read()!!
        ride(2)
        assertEquals(first.line(), store.bikeSpots.of(1).read()!!.line())
        assertNotNull(store.bikeSpots.of(2).read())
        assertNull(store.parked.read())
        assertTrue(store.anyParked())
        book.current = 1
        assertEquals(first.line(), store.parkedOf(false).read()!!.line())
        assertTrue(store.forgetParked())
        assertFalse(store.anyParked())
    }

    @Test
    fun `a motorcycle known a moment after the link does not cost the other one its place`() {
        ride(1)
        val first = store.bikeSpots.of(1).read()!!.line()
        rig.phone.bike = null
        rig.turnOn(TripRig.DASH).ride(2)
        rig.phone.bike = 2
        rig.ride(60).turnOff()
        assertEquals(first, store.bikeSpots.of(1).read()!!.line())
        assertNotNull(store.bikeSpots.of(2).read())
        assertNull("what was written before it was known is gone", store.parked.read())
    }

    @Test
    fun `erasing a trip takes its motorcycle with it, and the place of that trip alone`() {
        ride(1)
        ride(2)
        val (second, first) = store.ids()
        assertTrue(store.eraseAsked(second))
        assertFalse(File(rig.dir, "$second.bike").exists())
        assertNull(store.bikeSpots.of(2).read())
        assertNotNull(store.bikeSpots.of(1).read())
        assertTrue(store.eraseAsked(null))
        assertFalse(File(rig.dir, "$first.bike").exists())
        assertFalse(store.anyParked())
    }

    @Test
    fun `only trips of one motorcycle, or one of none with one, are made one, and separated they are as before`() {
        ride(1)
        ride(2)
        ride(null)
        val (none, two, one) = store.entries().map { it.id }
        val editor = TripEditor(store, null)
        assertFalse(editor.edit(TripEdit.Join(one, two)))
        assertFalse(TripEditor.canJoin(store.entry(one), store.entry(two)))
        assertTrue(editor.edit(TripEdit.Join(two, none)))
        assertEquals(2, store.entry(two)!!.bike)
        assertTrue(editor.edit(TripEdit.Separate(two, fromStart = true)))
        assertEquals(2, store.entry(two)!!.bike)
        assertNull(store.entry(none)!!.bike)
    }

    @Test
    fun `the lists are of one motorcycle, with the trips of none apart, and the rider says of which they are`() {
        ride(1)
        ride(2)
        ride(null)
        book.current = 1
        val lists = store.entriesByBike()
        assertEquals(listOf(1), lists.mine.map { it.bike })
        assertEquals(1, lists.loose.size)
        assertTrue(store.assign(lists.loose.map { it.id }, 1))
        assertEquals(2, store.entriesByBike().mine.size)
        assertTrue(store.entriesByBike().loose.isEmpty())
    }

    @Test
    fun `two motorcycles that are one hand over their trips, the pieces of the joined ones and the newest place`() {
        ride(1)
        ride(2)
        ride(2)
        val (newer, older, first) = store.ids()
        assertTrue(TripEditor(store, null).edit(TripEdit.Join(older, newer)))
        val left = store.bikeSpots.of(2).read()!!.line()
        assertTrue(store.joinBikes(2, 1))
        assertEquals(listOf(1, 1), bikes)
        assertEquals(left, store.bikeSpots.of(1).read()!!.line())
        assertNull(store.bikeSpots.of(2).read())
        assertTrue(store.joinBikes(2, 1))
        assertEquals(left, store.bikeSpots.of(1).read()!!.line())
        assertEquals(setOf(1), store.bikes.label(older).pieces.values.toSet())
        assertNotNull(store.entry(first))
    }

    @Test
    fun `a copy brings each trip back to its motorcycle, with no name of the dash in it`() {
        ride(1)
        ride(2)
        ride(null)
        val bytes = ByteArrayOutputStream().also { TripCopy(store).write(it) }.toByteArray()
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            generateSequence { zip.nextEntry }.forEach {
                val content = zip.readBytes().decodeToString()
                assertFalse(it.name, "RE_ZZ99" in content || "RE_ZZ99" in it.name)
            }
        }
        val other = BikeBook(FakePrefs()).apply { connectedDash("RE_ZZ99_000222", 1) }
        val phone = TripStore(File(folder.root, "other")) { 0 }.apply { book = other }
        assertEquals(3, TripCopy(phone).read({ ByteArrayInputStream(bytes) }).added)
        // The one it had already is its number 1; the other comes as number 2.
        assertEquals(listOf(null, 1, 2), phone.entries().map { it.bike })
        assertEquals(2, other.all().size)
    }

    @Test
    fun `the motorcycles of the trips that wait count to the most that may wait`() {
        ride(1)
        val bytes = ByteArrayOutputStream().also { TripCopy(store).write(it) }.toByteArray()
        val phone = TripStore(File(folder.root, "other")) { 0 }.apply { this.book = BikeBook(FakePrefs()) }
        val back = TripCopy(phone).read({ ByteArrayInputStream(bytes) }, TripCopy.Most(waiting = 10))
        assertEquals(TripsLack.LIMIT, back.why)
    }
}
