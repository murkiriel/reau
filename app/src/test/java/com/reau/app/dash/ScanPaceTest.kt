package com.reau.app.dash

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The pace of the scans asked for while a dash never approved is looked for ([ScanPace]). */
class ScanPaceTest {
    private var now = 1_000_000L
    private val pace = ScanPace { now }

    @Test
    fun `the first is asked for at once, the next only when it is due`() {
        assertTrue(pace.take(onlyIfDue = true))
        now += ScanPace.EVERY_MS - 1
        assertFalse(pace.take(onlyIfDue = true))
        now += 1
        assertTrue(pace.take(onlyIfDue = true))
        assertFalse(pace.take(onlyIfDue = true))
    }

    @Test
    fun `the screen coming on asks at once, and the projection counts from there`() {
        assertTrue(pace.take(onlyIfDue = true))
        now += 5_000
        assertTrue(pace.take(onlyIfDue = false))
        now += ScanPace.EVERY_MS - 1
        assertFalse(pace.take(onlyIfDue = true))
    }

    @Test
    fun `what is left until the next is due goes down to nothing, and is nothing before the first`() {
        assertEquals(0L, pace.leftMs())
        assertTrue(pace.take(onlyIfDue = true))
        assertEquals(ScanPace.EVERY_MS, pace.leftMs())
        now += ScanPace.EVERY_MS - 1
        assertEquals(1L, pace.leftMs())
        now += 1
        assertEquals(0L, pace.leftMs())
        now += 60_000
        assertEquals("a pace long past is not owed", 0L, pace.leftMs())
        assertTrue(pace.take(onlyIfDue = true))
    }

    @Test
    fun `the screen and the projection together never pass what Android takes`() {
        val taken = mutableListOf<Long>()
        repeat(1_200) {
            if (pace.take(onlyIfDue = true)) taken += now
            now += 500
        }
        val most = taken.maxOf { from -> taken.count { it in from until from + 120_000 } }
        assertEquals("four every two minutes", 4, most)
    }
}
