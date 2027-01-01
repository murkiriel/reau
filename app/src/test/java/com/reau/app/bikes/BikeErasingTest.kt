package com.reau.app.bikes

import com.reau.app.dash.DashPairing
import com.reau.app.data.KeystoreBackedPrefsTest.FakePrefs
import com.reau.app.pod.testAddress
import com.reau.app.settings.PanelType
import com.reau.app.trips.TripJournal
import com.reau.app.trips.TripLabel
import com.reau.app.trips.TripNote
import com.reau.app.trips.TripOrigins
import com.reau.app.trips.TripParked
import com.reau.app.trips.TripRig
import com.reau.app.trips.TripRules
import com.reau.app.trips.TripStore
import com.reau.app.trips.anyLoose
import com.reau.app.trips.entriesByBike
import com.reau.app.trips.hasTripsOf
import com.reau.app.trips.letGoOf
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

/** A motorcycle that the rider deletes, with the app's own book, pairings and trips, and the process ended at each moment of it. */
class BikeErasingTest {
    @get:Rule val folder = TemporaryFolder()
    private val garage = BikeGarage()
    private val book get() = garage.book
    private lateinit var rig: TripRig
    private val store: TripStore get() = rig.store.also { it.book = book }
    private val readings = HashMap<Int, String>()
    private var panel = PanelType.DASH
    private var free = true
    private val home = "RE_ZZ99_000111"
    private val road = "RE_ZZ99_000222"

    private class Ended : RuntimeException()

    /** How many more steps the process lives. */
    private var steps = Int.MAX_VALUE
    private fun <T> step(what: () -> T): T = if (steps-- > 0) what() else throw Ended()

    private val things = object : BikeThings {
        override val free get() = this@BikeErasingTest.free

        override fun hasTrips(bike: Bike) = store.hasTripsOf(bike.number)

        override fun letTripsGo(bike: Bike, last: Boolean) = step { store.letGoOf(bike, last) }

        override fun unpair(bike: Bike, last: Boolean) = step {
            garage.idle = false
            val slot = garage.places.slots.getValue(bike.type)
            (slot.read()?.id != bike.panelId || slot.write(null)) && garage.kept.drop(bike.number) && garage.dash.unjoin(bike.key.name)
        }

        override fun forgetReadings(bike: Bike, last: Boolean) = step { true.also { readings.remove(bike.number) } }

        override fun become(next: Bike) = step {
            panel = next.type
            garage.swap.choose(next.number) { book.current = next.number }
        }

        override fun released(number: Int?) {
            garage.idle = true
            number?.let(garage.kept::forget)
            if (steps > 0) garage.swap.settle(on = true)
        }
    }

    private fun erasing() = BikeErasing(book, things)

    @Before
    fun setUp() {
        rig = TripRig(File(folder.root, "trips"))
    }

    private fun ride(bike: Int?) {
        rig.phone.bike = bike
        rig.turnOn(TripRig.DASH).ride(60).turnOff()
        rig.clock.pass(2 * TripRules.PAUSE_MS)
    }

    /** Two dashes and a Pod, each with a trip, a place and what it said; the last one is current. */
    private fun fill() {
        garage.now = 1_000
        garage.rideDash(home, password = "home's own")
        garage.now = 2_000
        garage.ridePod(testAddress(), "ZQ7K4XW9P")
        garage.now = 3_000
        garage.choose(book.of(1)!!)
        garage.swap.add(PanelType.DASH)
        garage.rideDash(road, password = "road's own")
        store
        for (bike in 1..3) {
            ride(bike)
            readings[bike] = "said"
            book.rename(bike, "Nick $bike")
        }
    }

    private fun whole(trip: Long) = listOf(store.fileOf(trip).readBytes().toList(), store.notes.of(trip), store.marks.all().map { it.line() })

    @Test
    fun `its nickname, readings, place and pairing go, its trips stay whole and of none, and the others are as they were`() {
        fill()
        val trip = store.ids().single { store.bikes.label(it).bike == 3 }
        store.notes.write(trip, TripNote("Serra", "A note"))
        val before = store.ids().associateWith(::whole)
        val others = listOf(1, 2).map { Triple(book.of(it), garage.kept.of(it), store.bikeSpots.of(it).read()?.line()) }
        assertTrue(erasing().erase(3))
        assertEquals(listOf(1, 2), book.all().map { it.number })
        assertEquals(before, store.ids().associateWith(::whole))
        assertEquals(listOf(null, 2, 1), store.ids().map { store.bikes.label(it).bike })
        assertNull(store.bikeSpots.of(3).read())
        assertEquals(setOf(1, 2), readings.keys)
        assertFalse(garage.kept.has(3))
        assertEquals(others, listOf(1, 2).map { Triple(book.of(it), garage.kept.of(it), store.bikeSpots.of(it).read()?.line()) })
        assertNull(book.leaving)
        assertFalse("nothing in the files has its name", garage.files.any { file -> file.map.values.any { road in "$it" } })
    }

    @Test
    fun `the current one gives place to the one seen last, with its panel and its pairing, and another that goes changes nothing of it`() {
        fill()
        assertEquals(3, book.current)
        assertTrue(erasing().erase(3))
        assertEquals("the Pod was ridden after the other dash", 2, book.current)
        assertEquals(PanelType.POD, panel)
        assertEquals("no dash is in use", null, garage.inUse[0]?.id)
        assertEquals(testAddress(), garage.inUse[1]?.id)
        assertTrue(erasing().erase(1))
        assertEquals(2, book.current)
        assertEquals(PanelType.POD, panel)
        assertEquals(listOf(2), store.entriesByBike().mine.map { it.bike })
        assertEquals("apart from the one left alone", 2, store.entriesByBike().loose.size)
        assertTrue(store.anyLoose())
    }

    @Test
    fun `another one that goes changes nothing of the current one, also when that is not the one seen last`() {
        fill()
        garage.choose(book.of(1)!!)
        assertTrue(erasing().erase(2))
        assertEquals(1, book.current)
        assertEquals(PanelType.DASH, panel)
        assertEquals(home, garage.inUse[0]?.id)
    }

    @Test
    fun `a change of the trips left in the middle is done first, or it would give the trip back to one that there is not`() {
        fill()
        val trip = store.ids().single { store.bikes.label(it).bike == 1 }
        runCatching { TripJournal(rig.dir, put = { _, _ -> throw Ended() }) {}.apply(mapOf("$trip.bike" to "3".toByteArray())) }
        assertEquals("it did not get to be done", 1, store.bikes.label(trip).bike)
        assertTrue(erasing().erase(3))
        assertTrue(store.journal.finish())
        assertNull(store.bikes.label(trip).bike)
    }

    @Test
    fun `a trip that was received is not one of no motorcycle`() {
        fill()
        assertFalse(store.anyLoose())
        val trip = store.ids().first()
        store.bikes.write(trip, TripLabel(null))
        assertTrue(store.anyLoose())
        store.origins.mark(trip, TripOrigins.RECEIVED)
        assertFalse(store.anyLoose())
    }

    @Test
    fun `the dash in use that goes leaves its place to the other dash, with its own password`() {
        fill()
        garage.now = 9_000
        book.put(book.of(1)!!.copy(seenAtMs = 9_000))
        assertTrue(erasing().erase(3))
        assertEquals(1, book.current)
        assertEquals(home to "home's own", garage.inUse[0]?.let { it.id to it.password })
    }

    @Test
    fun `the only one goes and the install is as new, with the trips in the list`() {
        garage.rideDash(home)
        ride(1)
        store.parked.keep(TripParked(5, -180, 10_000_000, 20_000_000))
        assertTrue(erasing().erase(1))
        assertTrue(book.all().isEmpty())
        assertNull(book.current)
        assertNull(book.shownNow())
        assertEquals(listOf(null, null), garage.inUse)
        assertEquals(DashPairing.DEFAULT_PASSWORD, garage.dash.password)
        assertTrue(garage.dash.joinedSsids.isEmpty())
        assertEquals(1, store.entriesByBike().mine.size)
        assertNull("nor the place of none", store.parkedPod.read() ?: store.parked.read())
        garage.restart()
        assertTrue("it does not come back", book.all().isEmpty())
        val again = garage.rideDash(home)
        assertEquals("the same panel is a new motorcycle", 2, again.number)
        assertEquals("", again.nickname)
        assertEquals("the trips of before are not its", 1, store.entriesByBike().loose.size)
    }

    @Test
    fun `one that was forgotten, and one that only a copy brought, go too`() {
        garage.rideDash(home)
        garage.dash.forget()
        book.forget(1)
        val copied = book.add(Bike(0, PanelType.POD, print = BikePrint("0".repeat(32), "2".repeat(32))))!!.number
        ride(copied)
        assertTrue(erasing().erase(copied))
        assertTrue(erasing().erase(1))
        assertTrue(book.all().isEmpty())
        assertFalse(store.hasTripsOf(copied))
    }

    @Test
    fun `the process ended at any step is gone on with at the next start, and no trip is of a motorcycle that there is not`() {
        for (end in 0..8) {
            val test = BikeErasingTest()
            test.rig = TripRig(File(folder.root, "end$end"))
            test.endedAt(end)
        }
    }

    private fun endedAt(end: Int) {
        fill()
        steps = end
        val done = runCatching { erasing().erase(3) }
        assertEquals("$end", end >= 5, done.isSuccess)
        steps = Int.MAX_VALUE
        panel = PanelType.POD.takeIf { end >= 4 } ?: panel
        garage.restart(first = { erasing().finish() })
        assertEquals("$end", listOf(1, 2), book.all().map { it.number })
        assertEquals("$end", 2, book.current)
        assertEquals("$end", PanelType.POD, panel)
        assertEquals("$end", 3, store.ids().size)
        assertTrue("$end", store.ids().all { id -> store.bikes.label(id).bike.let { it == null || book.has(it) } })
        assertNull("$end", store.bikeSpots.of(3).read())
        assertFalse("$end", garage.kept.has(3))
        assertNull("$end", garage.inUse[0])
        assertEquals("$end", setOf(1, 2), readings.keys)
        assertTrue("$end", book.apart)
        assertNull("$end", book.leaving)
    }

    @Test
    fun `writings that stop reaching the disk leave it to be done again, never done by half`() {
        for (left in 0..14) {
            val test = BikeErasingTest()
            test.rig = TripRig(File(folder.root, "disk$left"))
            test.diskFullAfter(left)
        }
    }

    private fun diskFullAfter(left: Int) {
        fill()
        garage.writes.left = left
        val done = erasing().erase(3)
        garage.restart(first = { erasing().finish() })
        val stays = book.has(3)
        assertFalse("$left: said to be done, and there again", done && stays)
        if (!stays) {
            assertFalse("$left", garage.kept.has(3))
            assertEquals("$left", listOf(1, 2), book.all().map { it.number })
            assertTrue("$left", book.current in listOf(1, 2))
        }
        assertTrue("$left", store.ids().all { id -> store.bikes.label(id).bike.let { it == null || book.has(it) } })
        assertTrue("$left: asked again, it goes", !stays || erasing().erase(3))
        assertFalse("$left", book.has(3))
    }

    @Test
    fun `nothing is begun with something on, with the book still to be read or moved, nor of one that there is not`() {
        garage.rideDash(home)
        free = false
        assertFalse(erasing().erase(1))
        free = true
        assertFalse(erasing().erase(7))
        book.migrated = false
        assertFalse(erasing().erase(1))
        book.migrated = true
        book.heedStart(broken = true)
        assertFalse(erasing().erase(1))
        assertNull(book.leaving)
        assertFalse(book.apart)
        assertEquals(home, garage.inUse[0]?.id)
        book.heedStart(broken = false)
        assertTrue(erasing().erase(1))
        assertFalse("it had no trip", book.apart)
    }

    @Test
    fun `a trip that cannot be written keeps the motorcycle, with its pairing, until it can`() {
        fill()
        val trip = store.ids().first()
        File(rig.dir, "$trip.bike").delete()
        File(rig.dir, "$trip.bike").mkdirs()
        File(rig.dir, "$trip.bike/in the way").writeText("x")
        assertFalse(erasing().erase(3))
        assertTrue(book.has(3))
        assertEquals(road, garage.inUse[0]?.id)
        assertEquals(3, book.current)
        File(rig.dir, "$trip.bike").deleteRecursively()
        assertTrue(erasing().erase(3))
    }

    @Test
    fun `one that connects before its deleting is gone on with is the rider's again`() {
        fill()
        book.leaving = 3
        val shelf = object : BikeShelf {
            override fun adopt(bike: Bike) = true
            override fun move(from: Int, into: Int) = true
            override fun useReadings(number: Int?, connected: Boolean) = Unit
            override fun forgetReadings(number: Int?) = Unit
        }
        BikeSteps(book, shelf).found(book.of(1)!!)
        assertEquals("another one does not stop it", 3, book.leaving)
        BikeSteps(book, shelf).found(book.of(3)!!)
        assertNull(book.leaving)
        assertTrue(erasing().finish())
        assertTrue(book.has(3))
    }

    @Test
    fun `the pieces of a joined trip that were of it are of none, each of the others as it was`() {
        fill()
        val trip = store.ids().first()
        store.bikes.write(trip, TripLabel(1, mapOf(trip to 1, trip + 5 to 3)))
        assertTrue(store.hasTripsOf(3))
        assertTrue(erasing().erase(3))
        assertEquals(TripLabel(1, mapOf(trip to 1, trip + 5 to null)), store.bikes.label(trip))
    }

    @Test
    fun `a trip that a copy gives to it while it goes is of none too`() {
        fill()
        val trip = store.ids().first()
        val late = object : BikeThings by things {
            override fun forgetReadings(bike: Bike, last: Boolean) = things.forgetReadings(bike, last).also { store.bikes.write(trip, TripLabel(3)) }
        }
        assertTrue(BikeErasing(book, late).erase(3))
        assertNull(store.bikes.label(trip).bike)
    }

    @Test
    fun `the place of none goes with the last of its panel, and stays while there is another`() {
        fill()
        val spot = TripParked(5, -180, 10_000_000, 20_000_000)
        store.parked.keep(spot)
        store.parkedPod.keep(spot)
        assertTrue(erasing().erase(3))
        assertNotNull(store.parked.read())
        assertNotNull(store.parkedPod.read())
        assertTrue(erasing().erase(2))
        assertNotNull(store.parked.read())
        assertNull(store.parkedPod.read())
    }

    @Test
    fun `a dash that goes is not among the ones joined, and the others stay there`() {
        val pairing = DashPairing(FakePrefs())
        pairing.joinedSsid = home
        pairing.joinedSsid = road
        pairing.joinedPoints = listOf(7)
        assertTrue(pairing.unjoin("RE_ZZ99_000999"))
        assertTrue(pairing.unjoin(home))
        assertEquals(listOf(road), pairing.joinedSsids)
        assertEquals(listOf(7), pairing.joinedPoints)
        assertTrue(pairing.unjoin(road))
        assertTrue(pairing.joinedSsids.isEmpty() && pairing.joinedSsid.isEmpty() && pairing.joinedPoints.isEmpty())
    }
}
