package com.reau.app.trips

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The phone almost full stops the recording, and only it: the trips have no ceiling of their own. */
class TripRoomTest {
    private val mb = 1024L * 1024

    @Test
    fun `it stops below fifty megabytes free and goes on with sixty`() {
        var free = 50 * mb
        val room = TripRoom { free }
        assertTrue("exactly fifty is enough", room.look())
        free = 50 * mb - 1
        assertFalse(room.look())
        assertFalse(room.enough)
        free = 60 * mb - 1
        assertFalse("not at the first byte freed", room.look())
        free = 60 * mb
        assertTrue(room.look())
        free = 51 * mb
        assertTrue(room.look())
        assertTrue(room.enough)
    }

    @Test
    fun `what is left is far more than the longest trip takes`() {
        val day = 24 * 3_600L * TripFormat.RECORD_BYTES
        assertTrue(TripRoom.LEAST_BYTES > 20 * day)
        assertEquals("hours of ride", 728, TripRoom.LEAST_BYTES / (3_600 * TripFormat.RECORD_BYTES))
    }
}
