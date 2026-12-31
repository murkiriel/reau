package com.reau.app.ui

import com.reau.app.trips.TripLog
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

/** What the ride log has of a trip is the Dev build's alone (the owner's request of 31/12/2026): the public app does not even read it for that. */
class TripLogShownTest {
    @Test
    fun `the Dev build reads it, and the public one does not`() = runBlocking {
        val log = TripLog()
        var reads = 0
        assertSame(log, tripLogIfShown(debugBuild = true) { log.also { reads++ } })
        assertNull(tripLogIfShown(debugBuild = false) { log.also { reads++ } })
        assertEquals(1, reads)
    }
}
