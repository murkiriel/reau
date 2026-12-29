package com.reau.app.ui

import com.reau.app.trips.route
import com.reau.app.trips.TripHeights
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The lines of the chart of altitudes, in the rider's unit: far enough apart that the noise of a flat road is no mountain. */
class TripRiseAxisTest {
    private val metric = TripNumbers(miles = false, Locale.US)
    private val imperial = TripNumbers(miles = true, Locale.US)

    @Test
    fun `a flat road has fifty metres from the lowest line to the top one, with the road in the middle`() {
        val axis = metric.riseAxis(700f, 704f)
        assertEquals(TripRiseAxis(675, 25, 1.0), axis)
        assertEquals(listOf("725", "700", "675"), axis.words)
        assertTrue("four metres are less than a tenth of it", axis.level(704f) - axis.level(700f) < 0.1f)
        val feet = imperial.riseAxis(700f, 704f)
        assertEquals("in feet, two hundred", 200, feet.step * 2)
        assertEquals("and the numbers of its lines are feet", listOf("2400", "2300", "2200"), feet.words)
    }

    @Test
    fun `the lines hold all of a climb, also one under the zero of the phone's model of the Earth`() {
        for ((low, high) in listOf(100f to 900f, -92f to -60f, -10f to 10f, 0f to 4_800f, 2_000f to 2_049f)) {
            for (numbers in listOf(metric, imperial)) {
                val axis = numbers.riseAxis(low, high)
                assertTrue("$low to $high: $axis", axis.level(low) >= 0f && axis.level(high) <= 1f)
                assertTrue("and fills a good part: $axis", axis.level(high) - axis.level(low) > (high - low) / 10_000f)
            }
        }
        assertEquals(TripRiseAxis(0, 500, 1.0), metric.riseAxis(100f, 900f))
    }

    @Test
    fun `an altitude is said to the nearest ten, in metres or in feet`() {
        assertEquals("700 m", metric.aboutHeight(703.4f))
        assertEquals("710 m", metric.aboutHeight(705f))
        assertEquals("-90 m", metric.aboutHeight(-92f))
        assertEquals("2,310 ft", imperial.aboutHeight(703.4f))
        for (tens in 0..1_500) assertEquals("%,d ft".format(Locale.US, tens * 10), imperial.aboutHeight(tens * 10 / 3.28084f))
        assertEquals("ft" to "m", imperial.heightUnit to metric.heightUnit)
    }

    @Test
    fun `the height of a moment is said about, and a dash where it is not known`() {
        val points = route(0 to 0, 2_000 to 0, height = { 123.0 }).mapIndexed { i, point -> if (i in 60..100) point.copy(altitudeHalfM = null) else point }
        val heights = TripHeights.of(points)!!
        val numbers = TripNumbers(false, Locale.US)
        assertEquals("120 m", numbers.heightAt(heights, points[10].tMs))
        assertEquals("–", numbers.heightAt(heights, points[80].tMs))
        assertEquals("400 ft", TripNumbers(true, Locale.US).heightAt(heights, points[10].tMs))
    }
}
