package com.reau.app.trips

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the points of a trip add up to, one pair of them after another. */
class TripSumTest {
    private fun point(kind: TripKind, second: Int, meters: Double, cms: Int? = 1_000, altitude: Double? = null) =
        TripPoint(kind, second * 1000, 100_000_000 + (meters / 111_195.0 * 1e7).toInt(), 200_000_000, cms, altitude?.let { (it * 2).toInt() })

    private fun sum(vararg points: TripPoint) = TripSum().apply { points.forEach(::add) }.totals

    private fun move(second: Int, meters: Double, cms: Int? = 1_000) = point(TripKind.MOVE, second, meters, cms)

    private fun stop(second: Int, meters: Double) = point(TripKind.STOP, second, meters)

    @Test
    fun `points in a row are movement`() {
        val totals = sum(move(0, 0.0), move(1, 10.0), move(11, 110.0))
        assertEquals(TripTotals(meters = 110, movingMeters = 110, movingMs = 11_000, topCms = 1_000), totals)
        assertEquals(11_000, totals.totalMs)
    }

    @Test
    fun `more than ten seconds with no point is a stretch with no GPS`() {
        assertEquals(TripTotals(meters = 200, lostMs = 11_000), sum(move(0, 0.0), move(11, 200.0)))
        assertEquals("up to five minutes its straight line counts", 3_000, sum(move(0, 0.0), move(300, 3_000.0)).meters)
        assertEquals(0, sum(move(0, 0.0), move(301, 3_000.0)).meters)
    }

    @Test
    fun `a stop is time standing until it moves again, even with the GPS off meanwhile`() {
        val totals = sum(move(0, 0.0), stop(1, 10.0), move(601, 14.0), move(602, 24.0))
        assertEquals(TripTotals(meters = 20, movingMeters = 20, movingMs = 2_000, standingMs = 600_000, topCms = 1_000), totals)
        assertEquals("the final one is in no trip", 1_000, sum(move(0, 0.0), stop(1, 10.0)).totalMs)
    }

    @Test
    fun `a stop that ends elsewhere was a ride nobody saw`() {
        val near = sum(move(0, 0.0), stop(1, 10.0), move(1_000, 159.0))
        assertEquals(999_000, near.standingMs)
        val far = sum(move(0, 0.0), stop(1, 10.0), move(1_000, 510.0))
        assertEquals("500 m are 100 s of a slow ride", 100_000.0, far.lostMs.toDouble(), 10.0)
        assertEquals("until then it stood", 999_000, far.standingMs + far.lostMs)
        assertEquals("a short one counts its straight line, however long the stop", 510, far.meters)
        assertEquals("all of a short stop", 2_010, sum(move(0, 0.0), stop(1, 10.0), move(201, 2_010.0)).meters)
        assertEquals("a little over the 150 m", 30_200.0, sum(move(0, 0.0), stop(1, 10.0), move(1_000, 161.0)).lostMs.toDouble(), 10.0)
        val farther = sum(move(0, 0.0), stop(1, 10.0), move(1_000, 1_520.0))
        assertEquals("302 s, and a longer one counts nothing", 10, farther.meters)
        val farthest = sum(move(0, 0.0), stop(1, 10.0), move(1_000, 9_000.0))
        assertEquals("with no time to have stood", TripTotals(meters = 10, movingMeters = 10, movingMs = 1_000, lostMs = 999_000, topCms = 1_000), farthest)
    }

    @Test
    fun `a hole with the bike in the same place is a stop`() {
        assertEquals(TripTotals(standingMs = 900_000), sum(move(0, 0.0), move(900, 100.0)))
        assertEquals("a red light under a bridge", 20_000, sum(move(0, 0.0), move(20, 15.0)).standingMs)
        assertEquals("but not when it kept going", 20_000, sum(move(0, 0.0), move(20, 25.0)).lostMs)
        assertEquals("nor far away", 900_000, sum(move(0, 0.0), move(900, 151.0)).lostMs)
    }

    @Test
    fun `a jump adds its time and no distance`() {
        assertEquals(TripTotals(meters = 20, movingMeters = 20, movingMs = 2_000, lostMs = 2_000, topCms = 1_000), sum(move(0, 0.0), move(1, 10.0), point(TripKind.JUMP, 3, 900.0), move(4, 910.0)))
        assertEquals("from a stop it is time standing", 60_000, sum(move(0, 0.0), stop(1, 0.0), point(TripKind.JUMP, 61, 900.0)).standingMs)
    }

    @Test
    fun `the distance goes in steps, and a short one waits for the next`() {
        assertEquals(0, sum(move(0, 0.0), move(1, 5.0), move(2, 0.0), move(3, 5.0), move(4, 0.0)).meters)
        assertEquals(9, sum(move(0, 0.0), move(1, 3.0), move(2, 6.0), move(3, 9.0)).meters)
        assertEquals("up to the first of them", 0, sum(move(0, 0.0), move(1, 3.0), move(2, 6.0), move(3, 7.9)).meters)
    }

    @Test
    fun `one average is of the movement alone and the other has the stops too, and neither the time with no GPS`() {
        val ride = TripTotals(meters = 12_000, movingMeters = 9_000, movingMs = 600_000, standingMs = 300_000, lostMs = 300_000)
        assertEquals("9 km in 10 minutes", 1_500, ride.movingAverageCms)
        assertEquals("and in 15", 1_000, ride.averageCms)
        assertEquals("days of it", 2_000, TripTotals(movingMeters = 12_000_000, movingMs = 600_000_000).movingAverageCms)
        for (none in listOf(TripTotals(), TripTotals(standingMs = 9_000), TripTotals(meters = 500, lostMs = 60_000))) {
            assertNull(none.movingAverageCms)
            assertNull(none.averageCms)
        }
    }

    @Test
    fun `the highest speed is one seen twice in a row`() {
        assertEquals(1_200, sum(move(0, 0.0, 1_000), move(1, 10.0, 6_900), move(2, 20.0, 1_200), move(3, 30.0, 1_100)).topCms)
        assertEquals("not across a hole", 0, sum(move(0, 0.0, 3_000), move(3, 90.0, 3_000)).topCms)
        assertEquals(3_000, sum(move(0, 0.0, 3_000), move(2, 60.0, 3_000)).topCms)
        assertEquals("nor from one that did not say", 0, sum(move(0, 0.0, 3_000), move(1, 30.0, null)).topCms)
    }

    @Test
    fun `a damaged file gives no time that went back and no stop before the start`() {
        assertEquals(TripTotals(), sum(stop(0, 0.0)))
        assertEquals(5_000, sum(stop(0, 0.0), move(10, 0.0), move(15, 50.0)).totalMs)
        val back = sum(move(10, 0.0), move(15, 50.0), move(3, 9_000.0), move(16, 60.0))
        assertEquals("as if it were not there", TripTotals(meters = 60, movingMeters = 60, movingMs = 6_000, topCms = 1_000), back)
        assertEquals("a stop said twice is one, since the first", 1_000, sum(move(0, 0.0), stop(1, 10.0), stop(9, 90.0)).totalMs)
    }

    private fun hilly(seconds: Int, altitude: (Int) -> Double?) =
        TripSum().apply { repeat(seconds) { add(point(TripKind.MOVE, it, it * 15.0, altitude = altitude(it))) } }.totals.climbM

    @Test
    fun `a climb counts whole, from its valley to its peak`() {
        assertEquals("up 200 m and down", 200.0, hilly(1_200) { if (it < 600) 100 + it / 3.0 else 300 - (it - 600) / 3.0 }!!.toDouble(), 5.0)
        assertEquals("three hills of 60", 180.0, hilly(1_800) { 100 + 30 * (1 - kotlin.math.cos(it * Math.PI / 300)) }!!.toDouble(), 12.0)
        assertEquals("still going up at the end", 100.0, hilly(600) { it / 6.0 }!!.toDouble(), 5.0)
        assertEquals("a road that only goes down", 0, hilly(600) { 500 - it / 2.0 })
    }

    @Test
    fun `the wavering of the altitude climbs nothing`() {
        assertEquals(0, hilly(3_600) { 100 + 6 * kotlin.math.sin(it / 40.0) })
        assertEquals("nor one wild reading", 0, hilly(600) { if (it == 300) 180.0 else 100.0 })
        assertEquals("nor the first ones", 0, hilly(600) { if (it < 2) 40.0 else 100.0 })
    }

    @Test
    fun `with no altitude for most of the way there is no climb to show`() {
        assertNull(hilly(600) { null })
        assertNull(hilly(600) { if (it % 5 < 2) it / 6.0 else null })
        assertTrue(hilly(600) { if (it % 5 < 3) it / 6.0 else null }!! > 80)
        assertNull(TripSum().totals.climbM)
    }

    @Test
    fun `a place that changed all at once is not climbed to`() {
        fun over(kind: TripKind): Int? {
            val sum = TripSum()
            repeat(60) { sum.add(point(TripKind.MOVE, it, it * 15.0, altitude = 100.0)) }
            sum.add(point(kind, 60, 5_000.0, altitude = 400.0))
            repeat(60) { sum.add(point(TripKind.MOVE, 61 + it, 5_000 + it * 15.0, altitude = 400.0)) }
            return sum.totals.climbM
        }
        assertEquals(0, over(TripKind.JUMP))
        val tunnel = TripSum()
        repeat(60) { tunnel.add(point(TripKind.MOVE, it, it * 15.0, altitude = 100.0)) }
        repeat(60) { tunnel.add(point(TripKind.MOVE, 180 + it, 2_700 + it * 15.0, altitude = 160.0)) }
        assertEquals("a tunnel through the mountain is", 60, tunnel.totals.climbM)
    }
}
