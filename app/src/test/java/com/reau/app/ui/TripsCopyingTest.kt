package com.reau.app.ui

import com.reau.app.trips.TripsBack
import org.junit.Assert.assertEquals
import org.junit.Test

/** What is said of a copy that was read: never that trips came back when none did, nor that all did when some did not. */
class TripsCopyingTest {
    private val words = TripsBackWords(done = { "$it back" }, part = { "$it. Some not read" }, "all here", "no trips", "failed", "no times")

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
        assertEquals("no trips", said(0, 0, lacking = true))
        assertEquals("failed", words.of(null))
    }

    @Test
    fun `points with no time are told of, with nothing back and with some`() {
        assertEquals("no times", words.of(TripsBack(0, 0, lacking = false, untimed = true)))
        assertEquals("1 back. Some not read", words.of(TripsBack(1, 0, lacking = false, untimed = true)))
    }

    @Test
    fun `the file of a copy is told to Android as the zip that it is`() {
        assertEquals("application/zip", TripOut.typeOf("REau_trips_2026-12-28.zip"))
        assertEquals("application/gpx+xml", TripOut.typeOf("REau_2026-12-28.gpx"))
        assertEquals("image/png", TripOut.typeOf("REau_2026-12-28.png"))
    }
}
