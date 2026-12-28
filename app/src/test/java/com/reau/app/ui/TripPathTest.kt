package com.reau.app.ui

import com.reau.app.trips.TripKind
import com.reau.app.trips.TripPoint
import com.reau.app.trips.TripReading
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the page of a trip takes from its file. */
class TripPathTest {
    private fun reading(points: Int) = TripReading(1, 0, keepPoints = true).apply {
        repeat(points) { add(TripPoint(TripKind.MOVE, it * 1_000, 100_000_000 + it * 1_000, 200_000_000)) }
    }

    @Test
    fun `the path is that of all the points of the file`() {
        val shape = TripPath.of(reading(60)).shape!!
        assertEquals(1, shape.lines.size)
        assertEquals("59 steps of a ten thousandth of a degree", 656.0, shape.high, 1.0)
    }

    @Test
    fun `what could not be read is told of, whatever could be drawn`() {
        assertFalse(TripPath.of(reading(60)).damaged)
        for (points in listOf(60, 1)) assertTrue(TripPath.of(reading(points).apply { damaged = true }).damaged)
        assertNotNull(TripPath.of(reading(60).apply { damaged = true }).shape)
    }

    @Test
    fun `with too few points, or no file, there is no path and nothing is said to be damaged`() {
        for (path in listOf(TripPath.of(reading(1)), TripPath.of(reading(0)), TripPath.of(null))) {
            assertNull(path.shape)
            assertFalse(path.damaged)
        }
    }
}
