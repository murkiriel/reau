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

    @Test
    fun `the highest speed of the page is that of the chart when it is worked out, and that of the trip when it is not`() {
        val numbers = TripNumbers(false, java.util.Locale.ROOT)
        fun top(reading: TripReading, guess: Boolean, untimed: Boolean = false): String? {
            val trip = com.reau.app.trips.TripEntry(1, 0, 0, reading.sum.totals, untimed = untimed)
            return tripFiguresOf(trip, numbers, TripPath.of(reading, guess).ride).singleOrNull { it.tag == "trip_top" }?.text
        }
        assertNull("none is asked for", top(reading(60), guess = false))
        assertEquals("11 m a second", "40 km/h", top(reading(60), guess = true))
        assertNull(top(reading(60), guess = true, untimed = true))
        val read = TripReading(1, 0, keepPoints = true).apply { reading(60).points.forEach { add(it.copy(speedCms = 1_500)) } }
        assertEquals("54 km/h", top(read, guess = true))
    }

    private fun source(name: String) = java.io.File("src/main/java/com/reau/app/ui/$name.kt").readText()

    @Test
    fun `the page says once that its speeds are approximate, and only then`() {
        val controls = source("TripReplayControls")
        assertTrue("if (ride.replay.guessed) Text(\n            stringResource(R.string.trip_speed_about)" in controls)
        val all = java.io.File("src/main/java").walk().filter { it.extension == "kt" }.sumOf { Regex("R\\.string\\.trip_speed_about").findAll(it.readText()).count() }
        assertEquals(1, all)
        assertTrue("TripKpis(tripFiguresOf(ui.trip, ui.numbers, ui.path?.ride))" in source("TripPage"))
    }
}
