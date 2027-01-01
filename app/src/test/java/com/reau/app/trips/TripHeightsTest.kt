package com.reau.app.trips

import kotlin.math.abs
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The altitude along a trip: smoothed, with a gap where nothing says it, and none at all when the phone gave it for less than half of the way. */
class TripHeightsTest {
    /** A point of a ride to the north at 15 m/s, [s] seconds after the start and [metres] high, or with no altitude. */
    private fun point(s: Int, metres: Double?, kind: TripKind = TripKind.MOVE, north: Int = s * 15) =
        TripPoint(kind, s * 1_000, 100_000_000 + north * 90, 200_000_000, 1_500, metres?.let { Math.round(it * 2).toInt() })

    private fun ride(seconds: Int, metres: (Int) -> Double?) = (0..seconds).map { point(it, metres(it)) }

    private fun heights(points: List<TripPoint>) = TripHeights.of(points, TripGeoid.NONE)!!

    @Test
    fun `a moment before the first altitude or after the last takes theirs, and one in a gap between has none`() {
        val heights = heights(ride(100) { 100.0 + it })
        assertEquals(heights.at(0), heights.within(-5_000), 0f)
        assertEquals(heights.at(100_000), heights.within(700_000), 0f)
        assertEquals(heights.at(50_000), heights.within(50_000), 0f)
        assertTrue(heights.at(700_000).isNaN())
        val cut = heights(ride(100) { 100.0 } + (160..260).map { point(it, 100.0, north = it * 15) })
        assertTrue(cut.within(130_000).isNaN())
    }

    @Test
    fun `a flat road with the noise of the phone stays flat`() {
        val noise = Random(7)
        val heights = heights(ride(600) { 700 + noise.nextDouble(-6.0, 6.0) })
        assertTrue("the readings are 12 m apart", heights.high - heights.low < 6)
        assertEquals(700.0, heights.at(300_000).toDouble(), 2.0)
    }

    @Test
    fun `a climb and a descent keep their place and their size`() {
        val heights = heights(ride(600) { if (it <= 300) 100.0 + it else 700.0 - it })
        assertEquals("smoothed both ways, so it does not come late", 250.0, heights.at(150_000).toDouble(), 0.5)
        assertEquals(250.0, heights.at(450_000).toDouble(), 0.5)
        assertEquals("the peak loses a little", 392.0, heights.high.toDouble(), 2.0)
        assertEquals(108.0, heights.low.toDouble(), 2.0)
    }

    @Test
    fun `each altitude is the mean of those within fifteen seconds of it`() {
        val heights = heights(ride(100) { if (it == 50) 131.0 else 100.0 })
        assertEquals(101.0, heights.at(50_000).toDouble(), 0.01)
        assertEquals(101.0, heights.at(35_000).toDouble(), 0.01)
        assertEquals(101.0, heights.at(65_000).toDouble(), 0.01)
        assertEquals(100.0, heights.at(34_000).toDouble(), 0.01)
        assertEquals(100.0, heights.at(66_000).toDouble(), 0.01)
    }

    @Test
    fun `a reading with no altitude is passed over, and a long silence is a gap, not a line`() {
        val heights = heights(ride(120) { if (it == 20 || it in 50..70) null else 100.0 + it })
        assertEquals(120.0, heights.at(20_000).toDouble(), 3.0)
        for (s in listOf(50, 60, 70)) assertTrue("$s", heights.at(s * 1_000).isNaN())
        assertTrue("nor between the last one before and the first one after", heights.at(49_500).isNaN())
        assertNotNull(heights.at(49_000).takeUnless { it.isNaN() })
        assertTrue("before the start and after the end", heights.at(-1).isNaN() && heights.at(121_000).isNaN())
    }

    @Test
    fun `where the GPS saw nothing there is a gap, and the mean does not go across it`() {
        val points = ride(60) { 100.0 } + (100..160).map { point(it, 500.0, north = it * 15) }
        val heights = heights(points)
        assertTrue(heights.at(80_000).isNaN())
        assertEquals(100f, heights.at(60_000), 0.01f)
        assertEquals(500f, heights.at(100_000), 0.01f)
    }

    @Test
    fun `a gap shorter than the time of the mean is not gone across either`() {
        val heights = heights(ride(120) { if (it in 41..51) null else if (it <= 40) 100.0 else 500.0 })
        assertEquals(100f, heights.at(40_000), 0.01f)
        assertEquals(500f, heights.at(52_000), 0.01f)
    }

    @Test
    fun `a jump of the GPS is a gap, however soon after`() {
        val heights = heights(ride(60) { 100.0 } + point(61, 500.0, TripKind.JUMP, north = 9_000) + (62..90).map { point(it, 500.0, north = 9_000 + (it - 61) * 15) })
        assertTrue(heights.at(60_500).isNaN())
        assertEquals(100f, heights.at(60_000), 0.01f)
    }

    @Test
    fun `in a stop the altitude goes from the one it had to the one it left with`() {
        val points = ride(20) { 100.0 } + point(21, 100.0, TripKind.STOP) + (600..620).map { point(it, 110.0, north = 315 + (it - 600) * 15) }
        val heights = heights(points)
        val middle = heights.at(310_000)
        assertTrue("$middle", middle > 100 && middle < 110)
    }

    @Test
    fun `with no altitude for most of the way there is none at all`() {
        assertNull(TripHeights.of(ride(100) { null }, TripGeoid.NONE))
        assertNull(TripHeights.of(ride(100) { if (it < 40) 100.0 else null }, TripGeoid.NONE))
        assertNotNull(TripHeights.of(ride(100) { if (it < 60) 100.0 else null }, TripGeoid.NONE))
        assertNull("a way with no GPS is part of the way", TripHeights.of(ride(60) { 100.0 } + point(300, 100.0, north = 20_000), TripGeoid.NONE))
        assertNotNull("a stop is not: it is no way", TripHeights.of(ride(60) { 100.0 } + point(61, null, TripKind.STOP) + (900..930).map { point(it, 100.0, north = 915 + (it - 900) * 15) }, TripGeoid.NONE))
    }

    @Test
    fun `one point, or altitudes with nothing beside them, make no profile`() {
        assertNull(TripHeights.of(listOf(point(0, 100.0)), TripGeoid.NONE))
        assertNull(TripHeights.of(emptyList(), TripGeoid.NONE))
        assertNull("one in every twenty readings", TripHeights.of(ride(200) { if (it % 20 == 0) 100.0 else null }, TripGeoid.NONE))
    }

    @Test
    fun `the pieces of the time have the lowest, the mean and the highest in each, and none where nothing is known`() {
        val pieces = heights(ride(40) { it.toDouble() } + (80..120).map { point(it, 50.0, north = it * 15) }).pieces(0, 120_000, 12)
        assertEquals(12, pieces.size)
        for (i in 4 until 8) assertNull("$i", pieces[i])
        val second = pieces[2]!!
        assertTrue("$second", second.low < second.mean && second.mean < second.high)
        assertEquals("the middle of the third ten seconds of a steady climb", 24.0, second.mean.toDouble(), 2.0)
        assertEquals(TripRise(50f, 50f, 50f), pieces[10])
    }

    @Test
    fun `half a day of readings is taken in at once`() {
        val heights = heights(ride(43_200) { 100.0 + abs(it % 2_000 - 1_000) / 10.0 })
        assertEquals(150.0, heights.at(1_500_000).toDouble(), 1.0)
        assertEquals(240, heights.pieces(0, 43_200_000, 240).count { it != null })
    }

    @Test
    fun `in parts, each is smoothed on its own and nothing is known between two of them`() {
        val points = route(0 to 0, 2_000 to 0, height = { if (it < 66) 100.0 else 500.0 })
        val half = points.indexOfFirst { it.altitudeHalfM!! > 600 }
        val parts = listOf(points.take(half - 3), points.drop(half + 3))
        val cut = TripHeights.ofParts(parts, TripGeoid.NONE)!!
        assertEquals(100f, cut.at(parts[0].last().tMs), 0.01f)
        assertEquals(500f, cut.at(parts[1].first().tMs), 0.01f)
        assertTrue(cut.at((parts[0].last().tMs + parts[1].first().tMs) / 2).isNaN())
        assertTrue("in one, they run into each other", TripHeights.of(parts.flatten(), TripGeoid.NONE)!!.at(parts[0].last().tMs) > 150f)
        for (point in parts[0]) assertEquals(TripHeights.of(parts[0], TripGeoid.NONE)!!.at(point.tMs), cut.at(point.tMs), 0f)
    }

    @Test
    fun `what is between two parts counts for nothing, also when the first has no altitude at all, and a part may begin with a stop`() {
        val silent = (0..20).map { point(it, null) }
        val said = (0..100).map { point(5_000 + it, 300.0) }
        assertNull("in one, most of the way has none", TripHeights.of(silent + said, TripGeoid.NONE))
        val cut = TripHeights.ofParts(listOf(silent, said), TripGeoid.NONE)!!
        assertEquals(300f, cut.at(5_000_000), 0f)
        assertTrue(cut.at(2_000_000).isNaN())
        val stop = point(4_900, 300.0, TripKind.STOP, north = 5_000 * 15)
        assertEquals("standing there from the first moment", 300f, TripHeights.ofParts(listOf(listOf(stop) + said), TripGeoid.NONE)!!.at(4_950_000), 0f)
    }
}
