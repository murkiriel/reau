package com.reau.app.bikes

import com.reau.app.pod.testAddress
import com.reau.app.settings.PanelType
import com.reau.app.trips.TripFiles
import com.reau.app.trips.TripRules
import com.reau.app.trips.adoptParked
import com.reau.app.trips.of
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class BikeMigrationTest {
    @get:Rule val folder = TemporaryFolder()
    private lateinit var files: TripFiles
    private val store get() = files.store
    private val prefs = FailingPrefs()
    private val book = BikeBook(prefs)
    private val name = "RE_ZZ99_000111"
    private val address = testAddress()
    private var adopts = true

    @Before
    fun setUp() {
        files = TripFiles(File(folder.root, "trips"))
        repeat(3) {
            files.turnOn().ride(60).turnOff()
            files.clock.pass(2 * TripRules.PAUSE_MS)
        }
    }

    private fun migrate(dash: String = name, pod: String? = null, panel: PanelType = PanelType.DASH) =
        BikeMigration(book, store) { adopts && store.adoptParked(it.number, it.type == PanelType.POD) }.run(BikeKnown(dash, pod, panel))

    private val bikes get() = store.entries().map { it.bike }

    @Test
    fun `with one motorcycle known the trips are of it, and it is the current one`() {
        migrate()
        assertEquals(listOf(1, 1, 1), bikes)
        assertEquals(1, book.current)
        assertTrue(book.migrated)
    }

    @Test
    fun `a Pod alone, with no serial yet, takes them by its address`() {
        migrate(dash = "", pod = address, panel = PanelType.POD)
        assertEquals(listOf(1, 1, 1), bikes)
        assertEquals(PanelType.POD, book.of(1)!!.type)
    }

    @Test
    fun `with two, or none, they are of none`() {
        migrate(pod = address, panel = PanelType.POD)
        assertEquals(listOf(null, null, null), bikes)
        assertEquals(2, book.all().size)
        assertEquals("the chosen panel's", PanelType.POD, book.of(book.current!!)!!.type)
    }

    @Test
    fun `with no motorcycle known nothing is made`() {
        migrate(dash = "RE_")
        assertEquals(listOf(null, null, null), bikes)
        assertTrue(book.all().isEmpty())
        assertTrue(book.migrated)
    }

    @Test
    fun `ended after any of its writings it is done again with nothing lost and nothing twice`() {
        for (writings in 0..4) {
            prefs.map.clear()
            prefs.left = Int.MAX_VALUE
            store.ids().forEach { store.bikes.erase(it) }
            prefs.left = writings
            migrate()
            prefs.restart()
            prefs.left = Int.MAX_VALUE
            migrate()
            assertEquals("after $writings writings", listOf(1, 1, 1), bikes)
            assertEquals("after $writings writings", 1, book.all().size)
            assertTrue(book.migrated)
        }
    }

    @Test
    fun `ended with the trips half marked, a second motorcycle since then does not change what was decided`() {
        adopts = false
        migrate()
        assertTrue(!book.migrated)
        store.ids().drop(1).forEach { store.bikes.erase(it) }
        adopts = true
        migrate(pod = address)
        assertEquals(listOf(1, 1, 1), bikes)
    }

    @Test
    fun `a trip recorded after it was decided is not given to it`() {
        adopts = false
        migrate()
        store.ids().forEach { store.bikes.erase(it) }
        files.turnOn().ride(60).turnOff()
        adopts = true
        migrate()
        assertEquals(listOf(null, 1, 1, 1), bikes)
    }

    @Test
    fun `a plan that did not reach the disk marks no trip, also when it reads as written`() {
        // The two writings of the Dash's motorcycle and of which is current go.
        prefs.left = 2
        migrate()
        migrate()
        assertEquals(listOf(null, null, null), bikes)
        assertTrue(!book.migrated || prefs.left > 0)
    }

    @Test
    fun `while the book waits for what it cannot read nothing is migrated, and given up it gives the trips to none`() {
        book.heedStart(broken = true)
        migrate()
        assertEquals(listOf(null, null, null), bikes)
        assertTrue(book.all().isEmpty() && !book.migrated)
        repeat(5) { book.heedStart(broken = true) }
        BikeMigration(book, store) { true }.run(BikeKnown(name, null, PanelType.DASH, unsure = true))
        assertEquals(listOf(null, null, null), bikes)
        assertEquals(1, book.all().size)
        assertTrue(book.migrated)
    }

    @Test
    fun `a trip whose motorcycle could not be written leaves the migration to be done again`() {
        val dir = File(folder.root, "trips")
        dir.setWritable(false)
        try {
            migrate()
            assertTrue(!book.migrated)
        } finally {
            dir.setWritable(true)
        }
        migrate()
        assertEquals(listOf(1, 1, 1), bikes)
        assertTrue(book.migrated)
    }

    @Test
    fun `a place that could not be renamed, or readings that could not be written, leave it to be done again`() {
        store.parked.keep(com.reau.app.trips.TripParked(5, -180, 10_000_000, 20_000_000))
        val dir = File(folder.root, "trips")
        dir.setWritable(false)
        try {
            migrate(pod = address)
            assertTrue(!book.migrated)
        } finally {
            dir.setWritable(true)
        }
        assertEquals(5L, store.parked.read()!!.atMs)
        migrate(pod = address)
        assertEquals(5L, store.bikeSpots.of(1).read()!!.atMs)
        assertTrue(book.migrated)

        val readings = FailingPrefs()
        val kept = com.reau.app.dash.DashReadingsStore(readings)
        kept.save(mapOf("0C07" to com.reau.app.dash.DashReading("14", 1, 1)))
        readings.left = 0
        assertTrue(!kept.adopt(1))
        readings.restart()
        assertEquals("14", kept.load(null).getValue("0C07").hex)
    }

    @Test
    fun `done once it is never done again`() {
        migrate()
        store.ids().forEach { store.bikes.erase(it) }
        migrate()
        assertNull(bikes.first())
    }

    @Test
    fun `the place of each panel goes to its motorcycle`() {
        store.parked.keep(com.reau.app.trips.TripParked(5, -180, 10_000_000, 20_000_000))
        store.parkedPod.keep(com.reau.app.trips.TripParked(6, -180, 10_000_000, 20_000_000))
        migrate(pod = address)
        assertNull(store.parked.read())
        assertNull(store.parkedPod.read())
        assertEquals(5L, store.bikeSpots.of(1).read()!!.atMs)
        assertEquals(6L, store.bikeSpots.of(2).read()!!.atMs)
    }
}
