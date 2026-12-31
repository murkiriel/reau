package com.reau.app.ui

import com.reau.app.R
import com.reau.app.trips.TripEntry
import com.reau.app.trips.TripTotals
import com.reau.app.trips.TripsBack
import com.reau.app.trips.TripsLack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** What is said of a copy that was read: never that trips came back when none did, nor that all did when some did not. */
class TripsCopyingTest {
    private val words = TripsBackWords(done = { "$it back" }, part = { "$it. Some not read" }, "all here", { it?.name ?: "no trips" }, "failed", "no times")

    private fun said(added: Int, had: Int, lacking: Boolean) = words.of(TripsBack(added, had, lacking))

    @Test
    fun `it says how many came back, and when some of it could not be read`() {
        assertEquals("3 back", said(3, 0, lacking = false))
        assertEquals("3 back", said(3, 5, lacking = false))
        assertEquals("1 back. Some not read", said(1, 0, lacking = true))
        assertEquals("0 back. Some not read", said(0, 2, lacking = true))
    }

    @Test
    fun `with none back it says why`() {
        assertEquals("all here", said(0, 2, lacking = false))
        assertEquals("no trips", said(0, 0, lacking = false))
        for (why in TripsLack.entries) assertEquals(why.name, words.of(TripsBack(0, 0, lacking = true, why = why)))
        assertEquals("failed", words.of(null))
    }

    @Test
    fun `points with no time are told of, with nothing back and with some`() {
        assertEquals("no times", words.of(TripsBack(0, 0, lacking = false, untimed = true)))
        assertEquals("1 back. Some not read", words.of(TripsBack(1, 0, lacking = false, untimed = true)))
        assertEquals("no times", words.of(TripsBack(0, 0, lacking = true, untimed = true)))
        assertEquals("ROOM", words.of(TripsBack(0, 0, lacking = true, untimed = true, why = TripsLack.ROOM)))
    }

    @Test
    fun `each reason has its own words`() {
        val said = (TripsLack.entries + null).map(::whyNone)
        assertEquals(said.size, said.toSet().size)
        assertEquals(R.string.trips_back_room, whyNone(TripsLack.ROOM))
        assertEquals(R.string.trips_back_none, whyNone(null))
    }

    private fun trip(readable: Boolean) = TripEntry(1, 0, 0, TripTotals(), readable = readable)

    private fun ui(trips: List<TripEntry>, toShare: Int, hasSpot: Boolean = false, busy: TripsBusy? = null) = TripsCopyUi(trips, toShare, hasSpot, "500 m", null, busy)

    @Test
    fun `why they cannot be shared is the true reason`() {
        assertEquals(R.string.trips_copy_none, ui(emptyList(), 0).shareSays)
        assertEquals(R.string.trips_share_sub, ui(listOf(trip(true), trip(false)), 1).shareSays)
        assertEquals("one is being recorded", R.string.trip_share_later, ui(listOf(trip(true), trip(false)), 0).shareSays)
        assertEquals(R.string.trips_share_unreadable, ui(listOf(trip(false), trip(false)), 0).shareSays)
    }

    @Test
    fun `erasing stays off while the trips are read or written, and is there for the parked place alone`() {
        assertTrue(ui(listOf(trip(true)), 1).canErase)
        assertTrue(ui(emptyList(), 0, hasSpot = true).canErase)
        assertFalse(ui(emptyList(), 0).canErase)
        for (work in TripsWork.entries) assertFalse(work.name, ui(listOf(trip(true)), 1, hasSpot = true, busy = TripsBusy(work)).canErase)
    }

    @Test
    fun `how far it has gone is of all to be saved, or shared, and of none when a file is read`() {
        val ui = ui(listOf(trip(true), trip(true), trip(false)), 2)
        assertEquals(listOf(3, 2, null), TripsWork.entries.map { TripsBusy(it, 1).of(ui) })
    }

    @Test
    fun `the room taken is said only with trips`() {
        assertEquals(null, roomSaid(null) { "$it B" })
        assertEquals(null, roomSaid(emptyList<TripEntry>() to 90L) { "$it B" })
        assertEquals("90 B", roomSaid(listOf(trip(true)) to 90L) { "$it B" })
    }

    @Test
    fun `the file of a copy is told to Android as the zip that it is`() {
        assertEquals("application/zip", TripOut.typeOf("REau_trips_2026-12-28.zip"))
        assertEquals("application/gpx+xml", TripOut.typeOf("REau_2026-12-28.gpx"))
        assertEquals("image/png", TripOut.typeOf("REau_2026-12-28.png"))
    }
}
