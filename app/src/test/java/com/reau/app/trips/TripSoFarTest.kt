package com.reau.app.trips

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The numbers of a trip on the way of its video: the sum of the page, point by point. */
class TripSoFarTest {
    private val trips by lazy {
        (1..6).flatMap { seed ->
            val ride = MadeUpRide(seed.toLong()).ride(400, 14.0).stand(60).ride(200, 20.0, heard = false).ride(500, 17.0).ride(5, 9.0, offM = 900.0).ride(300, 12.0).stand(40).ride(400, 22.0)
            ListBook.of(ride.fixes).trips.map { it.points }
        } + listOf(route(0 to 0, 0 to 6_000, 6_000 to 6_000, 0 to 0, -6_000 to 0, -6_000 to -6_000, height = { 100.0 + it % 300 }))
    }

    private fun seen(points: List<TripPoint>, meters: Int) = TripHiding(TripHiding.endsOf(points), meters).of(points)

    @Test
    fun `at the last point they are those of what is seen, whatever is hidden of it`() {
        var cut = 0
        for (points in trips) for (meters in listOf(0, 200, 500, 1_000)) {
            val seen = seen(points, meters) ?: continue
            if (seen.parts.size > 1) cut++
            val end = TripSoFar.of(seen.parts)!!.at(seen.last.tMs)
            assertEquals("$meters", seen.totals, end)
        }
        assertTrue(cut > 0)
    }

    @Test
    fun `none gets less, and the bike never moves longer than the time that went by`() {
        for (points in trips) for (meters in listOf(0, 500)) {
            val seen = seen(points, meters) ?: continue
            val soFar = TripSoFar.of(seen.parts)!!
            var before = soFar.at(seen.first.tMs)
            for (tMs in seen.first.tMs..seen.last.tMs step 700) {
                val now = soFar.at(tMs)
                assertTrue(now.meters >= before.meters && now.movingMeters >= before.movingMeters && now.movingMs >= before.movingMs)
                assertTrue(now.topCms >= before.topCms && (now.climbM ?: 0) >= (before.climbM ?: 0))
                assertTrue(now.movingMs <= tMs - seen.first.tMs)
                before = now
            }
        }
    }

    @Test
    fun `between two points with the bike moving its time grows with it`() {
        val soFar = TripSoFar.of(listOf(route(0 to 0, 900 to 0)))!!
        assertEquals(10_500, soFar.at(10_500).movingMs)
    }

    @Test
    fun `a climb is not taken back where the phone lost the altitude for a while`() {
        val points = route(0 to 0, 30_000 to 0, height = { it.toDouble() / 4 }).mapIndexed { i, point -> if (i in 600..1_300) point.copy(altitudeHalfM = null) else point }
        val soFar = TripSoFar.of(listOf(points))!!
        var before = 0
        for (point in points) {
            val now = soFar.at(point.tMs).climbM!!
            assertTrue("$now after $before", now >= before)
            before = now
        }
        assertTrue(before > 100)
    }

    @Test
    fun `what is hidden has no part in any of them`() {
        val points = route(0 to 0, 0 to 6_000, 6_000 to 6_000, height = { 100.0 + it % 300 }).map { it.copy(speedCms = 1_000) }
        val seen = seen(points, 1_000)!!
        val visible = seen.parts.flatten().map { it.tMs }.toSet()
        val wild = points.map { if (it.tMs in visible) it else it.copy(speedCms = 9_000, altitudeHalfM = 8_000) }
        val there = seen(wild, 1_000)!!
        for (tMs in seen.first.tMs..seen.last.tMs step 5_000) assertEquals(TripSoFar.of(seen.parts)!!.at(tMs), TripSoFar.of(there.parts)!!.at(tMs))
    }

    @Test
    fun `with no point there is nothing to say`() {
        assertNull(TripSoFar.of(emptyList()))
    }
}
