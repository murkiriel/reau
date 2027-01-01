package com.reau.app.trips

import com.reau.app.bikes.BikeBook
import com.reau.app.bikes.connectedDash
import com.reau.app.data.KeystoreBackedPrefsTest.FakePrefs
import java.io.File
import org.junit.Assert.assertEquals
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
}
