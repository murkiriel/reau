package com.reau.app.trips

import com.reau.app.bikes.BikeBook
import com.reau.app.bikes.connectedDash
import com.reau.app.data.KeystoreBackedPrefsTest.FakePrefs
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** What the screens do with the trips of each motorcycle. */
class TripBikeScreensTest {
    @get:Rule val folder = TemporaryFolder()
    private lateinit var rig: TripRig
    private val book = BikeBook(FakePrefs())
    private val store get() = rig.store

    @Before
    fun setUp() {
        rig = TripRig(File(folder.root, "trips"))
        store.book = book
        book.connectedDash("RE_ZZ99_000111", 1)
        book.connectedDash("RE_ZZ99_000222", 2)
    }

    private fun ride(bike: Int?) {
        rig.phone.bike = bike
        rig.turnOn(TripRig.DASH).ride(60).turnOff()
        rig.clock.pass(2 * TripRules.PAUSE_MS)
    }

    private fun entry(id: Long, bike: Int?, received: Boolean = false) = TripEntry(id, 0, 0, TripTotals(), received = received, bike = bike)

    private fun ids(trips: List<TripEntry>) = trips.map { it.id }

    @Test
    fun `with one motorcycle nothing is apart`() {
        val all = listOf(entry(1, 1), entry(2, null), entry(3, 9))
        val lists = TripsOfBike.of(all, shown = 1, known = setOf(1))
        assertEquals(listOf(1L, 2L, 3L), ids(lists.mine))
        assertTrue(lists.loose.isEmpty())
        assertEquals(3, TripsOfBike.of(all, shown = null, known = emptySet()).mine.size)
    }

    @Test
    fun `with one left after another was deleted, what has none is apart, and with none on show the list is of all`() {
        val all = listOf(entry(1, 1), entry(2, null), entry(4, null, received = true))
        val left = TripsOfBike.of(all, shown = 1, known = setOf(1), apart = true)
        assertEquals(listOf(1L, 4L), ids(left.mine))
        assertEquals(listOf(2L), ids(left.loose))
        assertEquals("none is left", 3, TripsOfBike.of(all, shown = null, known = emptySet(), apart = true).mine.size)
        val none = TripsOfBike.of(all, shown = null, known = setOf(1, 2))
        assertEquals(listOf(1L, 2L, 4L), ids(none.mine))
        assertEquals(listOf(2L), ids(none.loose))
    }

    @Test
    fun `with two, each has its own, the ones of none are apart, and a received one is in the list of each`() {
        val all = listOf(entry(1, 1), entry(2, null), entry(3, 9), entry(4, null, received = true), entry(5, 2))
        val first = TripsOfBike.of(all, shown = 1, known = setOf(1, 2))
        assertEquals(listOf(1L, 4L), ids(first.mine))
        assertEquals("a number that the book has no more is of none", listOf(2L, 3L), ids(first.loose))
        assertEquals(listOf(4L, 5L), ids(TripsOfBike.of(all, shown = 2, known = setOf(1, 2)).mine))
        assertEquals(5, first.every.size)
    }

    @Test
    fun `a saying is taken back with each trip as it was`() {
        ride(null)
        ride(null)
        val ids = store.ids()
        val before = store.labelsOf(ids)
        assertTrue(store.assign(ids, 2))
        assertEquals(listOf(2, 2), store.entries().map { it.bike })
        assertTrue(store.relabel(before))
        assertEquals(listOf(null, null), store.entries().map { it.bike })
        assertEquals(before, store.labelsOf(ids))
    }

    @Test
    fun `what is erased of one motorcycle is its trips and its place, and nothing of another`() {
        ride(1)
        ride(2)
        ride(null)
        val mine = store.idsOf(2)
        assertEquals(1, mine.size)
        mine.forEach { assertTrue(store.eraseAsked(it)) }
        assertTrue(store.forgetParkedOf(2))
        assertEquals(listOf(null, 1), store.entries().map { it.bike })
        assertNull(store.bikeSpots.of(2).read())
        assertNotNull(store.bikeSpots.of(1).read())
    }

    @Test
    fun `the last trip of all gone takes no other motorcycle's place`() {
        ride(1)
        ride(2)
        assertTrue(store.erase(store.idsOf(1).single()))
        assertTrue(store.eraseAsked(store.idsOf(2).single()))
        assertTrue(store.ids().isEmpty())
        assertNotNull("the first one's stays", store.bikeSpots.of(1).read())
        assertNull(store.bikeSpots.of(2).read())
    }

    @Test
    fun `the place kept for none goes with the motorcycle that shows it as its own`() {
        ride(null)
        assertNotNull(store.parked.read())
        // Two dashes paired here: it is of neither.
        assertTrue(store.forgetParkedOf(1))
        assertNotNull(store.parked.read())
        book.remove(2)
        assertTrue(store.forgetParkedOf(1))
        assertNull(store.parked.read())
    }

    @Test
    fun `erasing a trip of one motorcycle leaves the place of the other, also one of the time of the trip`() {
        ride(1)
        val id = store.ids().single()
        val place = TripParked.of(TripFix(0, 10.0, 20.0, 5f), id + 60_000, 0)
        store.bikeSpots.of(2).keep(place)
        store.bikeSpots.of(1).keep(place)
        assertTrue(store.eraseAsked(id))
        assertNotNull(store.bikeSpots.of(2).read())
        assertNull(store.bikeSpots.of(1).read())
    }

    @Test
    fun `a trip that changes motorcycle takes the place where it ended, which goes with it when it is erased`() {
        ride(1)
        val id = store.ids().single()
        val left = store.bikeSpots.of(1).read()!!.line()
        assertTrue(store.changeBike(id, 2))
        assertEquals(2, store.entries().single().bike)
        assertNull(store.bikeSpots.of(1).read())
        assertEquals(left, store.bikeSpots.of(2).read()!!.line())
        assertTrue(store.eraseAsked(id))
        assertNull(store.bikeSpots.of(2).read())
    }

    @Test
    fun `a place that cannot be moved leaves the trip as it was, to be changed again`() {
        ride(1)
        val id = store.ids().single()
        val blocked = File(rig.dir, "parked-2.spot")
        assertTrue(File(blocked, "full").mkdirs())
        assertFalse(store.changeBike(id, 2))
        assertEquals(1, store.entries().single().bike)
        assertNotNull(store.bikeSpots.of(1).read())
        assertTrue(blocked.deleteRecursively())
        assertTrue(store.changeBike(id, 2))
        assertEquals(2, store.entries().single().bike)
        assertNull(store.bikeSpots.of(1).read())
    }

    @Test
    fun `the newer place of the motorcycle that gets the trip stays`() {
        ride(1)
        val id = store.ids().single()
        val newer = TripParked.of(TripFix(0, 11.0, 21.0, 5f), store.bikeSpots.of(1).read()!!.atMs + 60_000, 0)
        store.bikeSpots.of(2).keep(newer)
        assertTrue(store.changeBike(id, 2))
        assertEquals(newer.line(), store.bikeSpots.of(2).read()!!.line())
    }

    @Test
    fun `a place of a later trip, or marked by hand, stays with its motorcycle when a trip changes`() {
        ride(1)
        ride(1)
        val (later, first) = store.ids()
        val left = store.bikeSpots.of(1).read()!!.line()
        assertTrue(store.changeBike(first, 2))
        assertEquals(left, store.bikeSpots.of(1).read()!!.line())
        assertNull(store.bikeSpots.of(2).read())
        val hand = TripParked.of(TripFix(0, 10.0, 20.0, 5f), later + 30_000, 0, byHand = true)
        store.bikeSpots.of(1).keep(hand)
        assertTrue(store.changeBike(later, 2))
        assertEquals(hand.line(), store.bikeSpots.of(1).read()!!.line())
        assertNull(store.bikeSpots.of(2).read())
    }

    @Test
    fun `the recorder keeps the place of the motorcycle connected when a trip of another is erased`() {
        rig.phone.bike = 1
        rig.turnOn(TripRig.DASH).ride(60).now(TripRig.DASH_LOST)
        rig.clock.pass(5 * 60_000L)
        rig.phone.bike = 2
        rig.now(TripRig.DASH).stand(30)
        assertNotNull(store.bikeSpots.of(2).read())
        assertTrue(rig.recorder.erase(store.idsOf(1).single()))
        assertNotNull(store.bikeSpots.of(2).read())
        assertEquals(false, rig.status.value.placeDropped)
    }

    @Test
    fun `the trips of a motorcycle are erased as one change`() {
        ride(2)
        ride(2)
        rig.turnOn(TripRig.DASH)
        val before = rig.status.value.changes
        assertTrue(rig.recorder.erase(store.idsOf(2)) { it.forgetParkedOf(2) })
        assertTrue(store.ids().isEmpty())
        assertNull(store.bikeSpots.of(2).read())
        assertEquals(before + 1, rig.status.value.changes)
    }

    @Test
    fun `the trips of a motorcycle that cannot be read now are in every list, and not among those of none`() {
        val all = listOf(entry(1, 1), entry(2, 3), entry(3, null))
        val lists = TripsOfBike.of(all, shown = 2, known = setOf(1, 2), unread = setOf(3))
        assertEquals(listOf(2L), ids(lists.mine))
        assertEquals(listOf(3L), ids(lists.loose))
        ride(1)
        ride(2)
        val prefs = FakePrefs()
        val other = BikeBook(prefs)
        other.connectedDash("RE_ZZ99_000111", 1)
        other.connectedDash("RE_ZZ99_000222", 2)
        other.connectedDash("RE_ZZ99_000333", 3)
        prefs.edit().putString("bike.2", "not a record").commit()
        store.book = other
        val read = store.entriesByBike()
        assertTrue(read.loose.isEmpty())
        assertTrue(read.mine.any { it.bike == 2 })
        assertEquals("it still counts as one", 3, other.count)
    }

    @Test
    fun `two trips are not joined over one of another motorcycle in between`() {
        val first = TripEntry(1_000, 1_000, 0, TripTotals(), bike = 1)
        val between = TripEntry(100_000, 100_000, 0, TripTotals(), bike = 2)
        val last = TripEntry(200_000, 200_000, 0, TripTotals(), bike = 1)
        assertNotNull(TripEditor.beside(last, listOf(last, first), null).before)
        val beside = TripEditor.beside(last, listOf(last, between, first), null)
        assertNull(beside.before)
        assertNull(TripEditor.beside(first, listOf(last, between, first), null).after)
    }
}
