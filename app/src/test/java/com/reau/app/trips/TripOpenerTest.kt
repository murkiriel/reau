package com.reau.app.trips

import com.reau.app.R
import com.reau.app.ui.TripPicking
import com.reau.app.ui.TripsCopyUi
import com.reau.app.ui.tripsToShare
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.Instant
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** The one file being looked at, what of it is chosen, how much of it is held, and what goes out again of what was taken in. */
class TripOpenerTest {
    @get:Rule
    val folder = TemporaryFolder()

    private lateinit var files: TripFiles
    private val store get() = files.store

    @Before
    fun setUp() {
        files = TripFiles(File(folder.root, "trips"))
    }

    /** Runs what it is given only when told to, so that a file can be asked while another is being read. */
    private class Later : CoroutineDispatcher() {
        private val waiting = ArrayDeque<Runnable>()

        override fun dispatch(context: CoroutineContext, block: Runnable) {
            waiting.add(block)
        }

        fun run() {
            while (waiting.isNotEmpty()) waiting.removeFirst().run()
        }
    }

    private val later = Later()
    private val opener = TripOpener(CoroutineScope(later), { 0 }, { NOW })

    private fun track(name: String, fromS: Int = 0, time: (Int) -> String = { Instant.ofEpochMilli(NOW - 86_400_000 + it * 1_000L).toString() }) =
        "<trk><name>$name</name><trkseg>" + (0 until 40).joinToString("") { i ->
            """<trkpt lat="${10 + (fromS + i) * 0.000135}" lon="20"><time>${time(fromS + i)}</time></trkpt>"""
        } + "</trkseg></trk>"

    private fun source(vararg tracks: String) = "<gpx>${tracks.joinToString("")}</gpx>".toByteArray().let { bytes -> { ByteArrayInputStream(bytes) } }

    private fun names() = (opener.state.value as TripOpening.Read).opened.offers.map { it.entry.note.name }

    @Test
    fun `a second file takes the place of one still being read, which never comes back`() {
        opener.ask(source(track("first")), leaves = true)
        opener.read()
        assertTrue(opener.state.value is TripOpening.Reading)
        opener.ask(source(track("second")), leaves = false)
        later.run()
        val asked = opener.state.value
        assertTrue(asked is TripOpening.Asked)
        assertEquals("REau was not started for this one", false, asked!!.leaves)
        opener.read()
        later.run()
        assertEquals(listOf("second"), names())
        assertEquals(false, opener.state.value!!.leaves)
    }

    @Test
    fun `whether REau was started for the file goes with it to the page`() {
        opener.ask(source(track("first")), leaves = true)
        opener.read()
        assertEquals(true, opener.state.value!!.leaves)
        later.run()
        assertEquals(true, opener.state.value!!.leaves)
    }

    @Test
    fun `a file closed before it is read is never opened`() {
        var opened = 0
        opener.ask({ opened++; null }, leaves = true)
        opener.read()
        opener.close()
        later.run()
        assertNull(opener.state.value)
        assertEquals(0, opened)
    }

    @Test
    fun `what is done with one file does not close the one that came after it`() {
        opener.ask(source(track("first")), leaves = false)
        opener.read()
        later.run()
        val shown = opener.state.value!!
        opener.ask(source(track("second")), leaves = false)
        assertEquals(false, opener.done(shown))
        assertTrue(opener.state.value is TripOpening.Asked)
        assertEquals(true, opener.done(opener.state.value!!))
        assertNull(opener.state.value)
    }

    @Test
    fun `the entry hands a file to the screen once`() {
        val handed = TripHandoff<String>()
        assertNull("an intent made up by another app finds nothing", handed.take())
        handed.hand("one")
        handed.hand("two")
        assertEquals("two", handed.take())
        assertNull("nor does a recreation", handed.take())
    }

    private fun open(text: String) = openGpx({ text.byteInputStream() }, { 0 }, NOW)

    @Test
    fun `the trips unmarked are not taken in`() {
        val offers = open("<gpx>${track("a")}${track("b", 200)}${track("c", 400)}</gpx>").offers
        val picking = TripPicking(offers)
        assertEquals("all of them, until some are unmarked", 3, picking.chosen.size)
        picking.toggle(offers[1])
        picking.toggle(offers[2])
        picking.toggle(offers[2])
        assertEquals("the number on the button", 2, picking.chosen.size)
        assertEquals(2, store.takeIn(picking.chosen).added)
        assertEquals(listOf("a", "c"), store.entries().map { it.note.name }.sorted())
    }

    /** A route of two places nearly nine thousand kilometres apart: a few bytes, and thirty thousand records. */
    private val far = """<rte><rtept lat="0" lon="0"/><rtept lat="0" lon="80"/></rte>"""

    @Test
    fun `a small file that would make too many records for a phone to hold is refused`() {
        val text = "<gpx>${far.repeat(200)}</gpx>"
        assertTrue(text.length < 20_000)
        assertEquals(TripRefusal.TOO_LARGE, open(text).refused)
        assertEquals("all of them together, not each", TripRefusal.TOO_LARGE, open("<gpx>${far.repeat(25)}</gpx>").refused)
        val fits = open("<gpx>${far.repeat(20)}</gpx>")
        assertEquals("a month of long days fits", 20, fits.offers.size)
        assertTrue(fits.offers.sumOf { it.records.size / TripFormat.RECORD_BYTES } <= MOST_OPENED_RECORDS + fits.offers.size)
    }

    @Test
    fun `the records of a track with times count too, as they are written`() {
        var trips = 0
        val reader = TripGpxReader({ 0 }, most = TripGpxReader.Most(records = 20), takeUntimed = true) { trips++ }
        val read = runCatching { reader.read("<gpx>${track("a")}</gpx>".byteInputStream()) }
        assertTrue(read.exceptionOrNull() is TripsTooMuch)
        assertEquals(0, trips)
    }

    @Test
    fun `a clock that was never set, or a year with five figures, gives a trip with no times`() {
        for (bad in listOf("1969-05-01T10:00:00Z", "1970-01-01T00:00:00Z", "+10000-01-01T00:00:00Z")) {
            val offer = open("<gpx>${track("x") { bad }}</gpx>").offers.single()
            assertEquals(bad, true, offer.entry.untimed)
            assertTrue(bad, offer.entry.id in TripCopy.STARTS)
        }
        val start = NOW - 86_400_000
        val mixed = open("<gpx>${track("y") { if (it == 0) "1969-05-01T10:00:00Z" else Instant.ofEpochMilli(start + it * 1_000L).toString() }}</gpx>")
        assertEquals("one such place does not make the start of the trip", false to start + 1_000, mixed.offers.single().entry.let { it.untimed to it.id })
    }

    @Test
    fun `what was received is not shared with all the rider's own, and nothing comes of sharing it alone`() {
        store.takeIn(open("<gpx>${track("a")}</gpx>").offers)
        val status = TripStatus(TripMoment.READY)
        val only = store.entries()
        assertEquals(emptyList<TripEntry>(), tripsToShare(only, status))
        val zip = ByteArrayOutputStream()
        assertNull("no file to hand on", TripExport(store, 0).writeZip(tripsToShare(only, status), zip).fileName)
        assertEquals(R.string.trips_share_received, TripsCopyUi(only, 0, false, "", null, null).shareSays)
        files.turnOn().ride(60).turnOff()
        val own = store.ownIds()
        assertEquals(own, tripsToShare(store.entries(), status).map { it.id })
        val saved = ByteArrayOutputStream().also { TripCopy(store).write(it) }
        assertEquals("the whole copy has both", 2, TripCopy(TripStore(File(folder.root, "new")) { 0 }).read({ ByteArrayInputStream(saved.toByteArray()) }).added)
    }

    private companion object {
        const val NOW = 1_800_000_000_000
    }
}
