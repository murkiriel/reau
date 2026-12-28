package com.reau.app.trips

import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The rules of the trips on made-up rides whose real distance is known: what they have to get right, and what they must not make up. */
class TripRidesTest {
    private fun only(ride: MadeUpRide): TripTotals = ListBook.of(ride.fixes).trips.also { assertEquals("one trip", 1, it.size) }.single().totals

    private fun assertNear(what: String, wanted: Double, got: Number, within: Double) =
        assertTrue("$what: $got for $wanted", abs(got.toDouble() - wanted) <= within)

    /** The time is always all accounted for, and the trip goes from its first movement to its last. */
    private fun assertTimes(book: ListBook) = book.begun.forEach { trip ->
        assertEquals(trip.points.last().tMs - trip.points.first().tMs, trip.totals.totalMs)
        assertTrue(minOf(trip.totals.movingMs, trip.totals.standingMs, trip.totals.lostMs) >= 0)
    }

    @Test
    fun `a road ridden at a steady pace`() {
        val totals = only(MadeUpRide(1).ride(1_200, 16.7))
        assertNear("distance", 20_040.0, totals.meters, 200.0)
        assertEquals(1_199_000, totals.movingMs)
        assertEquals(0, totals.standingMs)
        assertEquals(0, totals.lostMs)
        assertNear("highest speed", 16.7, totals.topCms / 100.0, 1.0)
    }

    @Test
    fun `a city with forty stops does not grow with the wavering of each`() {
        val ride = MadeUpRide(2)
        repeat(40) { ride.block(45, 6.0 + it % 9).stand(10 + it) }
        val totals = only(ride)
        assertTrue("adding every reading gives far more: ${ride.naiveMeters} for ${ride.realMeters}", ride.naiveMeters > ride.realMeters * 1.1)
        assertNear("distance", ride.realMeters, totals.meters, ride.realMeters * 0.02)
        assertNear("time standing", (0 until 39).sumOf { 10.0 + it }, totals.standingMs / 1000, 240.0)
    }

    @Test
    fun `a bike parked for half an hour makes no trip, and adds nothing to one, however far the GPS wanders`() {
        for (waver in listOf(6.0, 15.0, 25.0)) for (noise in listOf(0.25, 0.5)) {
            val parked = MadeUpRide(3, waver, speedNoise = noise).stand(1_800)
            val farthest = parked.fixes.maxOf { TripGeo.meters(parked.fixes[0], it) }
            assertTrue("the readings wander by $waver: ${parked.naiveMeters}, $farthest", parked.naiveMeters > 2_000 && farthest > 2 * waver)
            assertEquals(0, ListBook.of(parked.fixes).begun.size)
            fun after(standing: Int) = only(MadeUpRide(4, waver, speedNoise = noise).ride(300, 15.0).stand(standing))
            assertEquals("parked at the end of a ride, wandering by $waver", after(10), after(1_800))
        }
    }

    @Test
    fun `a walk makes no trip`() {
        assertEquals(0, ListBook.of(MadeUpRide(9).ride(600, 1.3).fixes).trips.size)
    }

    @Test
    fun `slow traffic is a ride`() {
        val ride = MadeUpRide(11).ride(120, 15.0)
        repeat(100) { ride.ride(6, 1.2 + it % 10 / 10.0) }
        ride.ride(120, 15.0)
        assertNear("distance", ride.realMeters, only(ride).meters, ride.realMeters * 0.03)
    }

    @Test
    fun `a queue slower than any start is a ride too, after a stop and for however long`() {
        for (minutes in listOf(3, 6, 25)) {
            val ride = MadeUpRide(20L + minutes).ride(300, 15.0).stand(60).ride(minutes * 60, 1.5).ride(300, 15.0)
            val queue = ride.fixes.subList(360, 360 + minutes * 60).map { it.speedMps!! }
            assertTrue("nothing in it is a start as usual", queue.windowed(3).none { three -> three.all { it > TripRules.GO_MPS } })
            val totals = only(ride)
            assertNear("$minutes min, distance", ride.realMeters, totals.meters, ride.realMeters * 0.02)
            assertEquals("$minutes min, and the GPS was good all along", 0, totals.lostMs)
            assertNear("$minutes min, time moving", 600.0 + minutes * 60, totals.movingMs / 1000, 5.0)
        }
    }

    @Test
    fun `a queue that goes a few metres at a time is a ride with many stops`() {
        for ((going, standing) in listOf(10 to 20, 10 to 50, 20 to 100)) {
            val ride = MadeUpRide(30L + standing).ride(300, 15.0).stand(30)
            repeat(1_800 / (going + standing)) { ride.ride(going, 1.5).stand(standing) }
            ride.ride(300, 15.0)
            val totals = only(ride)
            assertNear("$going s in ${going + standing}, distance", ride.realMeters, totals.meters, ride.realMeters * 0.02)
            assertEquals(0, totals.lostMs)
            assertNear("time moving", 600.0 + 1_800 / (going + standing) * going, totals.movingMs / 1000, 100.0)
        }
    }

    @Test
    fun `a tunnel counts its straight line, and its time as one with no GPS`() {
        val ride = MadeUpRide(4).ride(300, 20.0).ride(90, 20.0, heard = false).ride(300, 20.0)
        val totals = only(ride)
        assertNear("distance", ride.realMeters, totals.meters, 150.0)
        assertEquals(91_000, totals.lostMs)
        assertEquals("the average while moving is of the way that was seen", 20.0, totals.movingMeters * 1000.0 / totals.movingMs, 0.3)
    }

    @Test
    fun `a gap of exactly five minutes counts, and one a second longer does not`() {
        fun over(silence: Int) = ListBook.of(MadeUpRide(5, waver = 0.0).ride(60, 15.0).ride(silence, 15.0, heard = false).ride(60, 15.0).fixes).trips.single().totals
        assertNear("five minutes", 119 * 15.0 + 300 * 15.0, over(299).meters, 60.0)
        assertNear("more", 118 * 15.0, over(300).meters, 60.0)
        assertEquals(300_000, over(299).lostMs)
        assertEquals(301_000, over(300).lostMs)
    }

    @Test
    fun `a first reading in another country adds nothing`() {
        val ride = MadeUpRide(6)
        ride.fixes += TripFix(MadeUpRide.START_MS, -15.0, 20.0, errorM = 10f, speedMps = 0f)
        ride.ride(300, 15.0)
        assertTrue(ride.naiveMeters > 2_000_000)
        assertNear("distance", ride.realMeters, only(ride).meters, 100.0)
    }

    @Test
    fun `a jump of the GPS and the way back add nothing`() {
        for (seconds in listOf(1, 20)) {
            val ride = MadeUpRide(7).ride(200, 15.0).ride(seconds, 15.0, offM = 900.0).ride(200, 15.0)
            assertTrue(ride.naiveMeters > ride.realMeters + 1_700)
            assertNear("distance with $seconds s elsewhere", ride.realMeters, only(ride).meters, 120.0)
        }
    }

    @Test
    fun `a pause of up to twenty minutes is the same trip, and a longer one another`() {
        // The bike stops at the first slow reading and moves at the first fast one: the pause is from one to the other.
        fun pause(seconds: Int) = ListBook.of(MadeUpRide(10, waver = 0.0).ride(300, 15.0).stand(seconds).ride(300, 15.0).fixes)
        val same = pause(1_200)
        assertEquals(1, same.trips.size)
        assertEquals("the stop is time standing", 1_200_000, same.trips.single().totals.standingMs)
        assertEquals(2, pause(1_201).trips.size)
        assertEquals(1, pause(900).trips.size)
        assertEquals("the final stop is in no trip", 0, pause(1_500).trips.last().totals.standingMs)
    }

    @Test
    fun `readings too unsure of the place are not used`() {
        assertEquals(0, ListBook.of(MadeUpRide(13).ride(300, 16.7, errorM = 40f).fixes).begun.size)
        assertEquals(0, ListBook.of(MadeUpRide(13).ride(300, 16.7, errorM = 25.1f).fixes).begun.size)
        assertEquals(1, ListBook.of(MadeUpRide(13).ride(300, 16.7, errorM = 25f).fixes).trips.size)
        assertEquals("nor ones that do not say", 0, ListBook.of(MadeUpRide(13).ride(300, 16.7).fixes.map { it.copy(errorM = null) }).begun.size)
    }

    @Test
    fun `the wheeling of the bike out of the garage is too short to keep`() {
        assertEquals(0, ListBook.of(MadeUpRide(12).ride(30, 3.0).fixes).trips.size)
    }

    @Test
    fun `twelve hours are one trip`() {
        val ride = MadeUpRide(14)
        repeat(24) { ride.ride(1_500, 25.0).stand(300) }
        val totals = only(ride)
        assertNear("distance", ride.realMeters, totals.meters, ride.realMeters * 0.01)
        assertEquals(24 * 1_500_000.0, totals.movingMs.toDouble(), 24 * 5_000.0)
    }

    @Test
    fun `a ride across the 180th meridian goes on, with no way round the world`() {
        val ride = MadeUpRide(15, lat = -10.0, lon = 179.95).ride(900, 20.0)
        val crossed = ride.fixes.map { if (it.lon > 180) it.copy(lon = it.lon - 360) else it }
        assertTrue("it crosses", crossed.any { it.lon < 0 } && crossed.any { it.lon > 0 })
        assertNear("distance", ride.realMeters, ListBook.of(crossed).trips.single().totals.meters, 200.0)
    }

    @Test
    fun `with no speed in the readings the places tell the movement`() {
        val ride = MadeUpRide(16, waver = 0.5).stand(60).ride(300, 15.0).stand(60)
        val trip = ListBook.of(ride.fixes.map { it.copy(speedMps = null) }).trips.single()
        assertNear("distance", ride.realMeters, trip.totals.meters, 60.0)
        assertNear("time", 300.0, trip.totals.totalMs / 1000, 5.0)
        assertEquals("but not how fast it went at most", 0, trip.totals.topCms)
    }

    @Test
    fun `readings repeated or out of order change nothing`() {
        val ride = MadeUpRide(17).ride(300, 15.0).stand(30).ride(100, 15.0)
        val twice = ride.fixes.flatMap { listOf(it, it) }
        val late = ride.fixes.flatMapIndexed { i, fix -> if (i >= 3) listOf(fix, ride.fixes[i - 3]) else listOf(fix) }
        val wanted = ListBook.of(ride.fixes).trips.single()
        for (odd in listOf(twice, late)) assertEquals(wanted.points, ListBook.of(odd).trips.single().points)
    }

    @Test
    fun `the time of a trip is always its parts, whatever the readings`() {
        val random = java.util.Random(20)
        repeat(60) { round ->
            val ride = MadeUpRide(100L + round, waver = random.nextInt(8).toDouble())
            repeat(12) {
                val seconds = 1 + random.nextInt(400)
                when (random.nextInt(6)) {
                    0 -> ride.stand(seconds * 5)
                    1 -> ride.ride(seconds, 15.0, heard = false)
                    2 -> ride.ride(1 + random.nextInt(9), 15.0, offM = random.nextInt(5_000).toDouble())
                    3 -> ride.away(seconds * 4)
                    4 -> ride.ride(seconds, random.nextDouble() * 3)
                    else -> ride.ride(seconds, random.nextDouble() * 35)
                }
            }
            val book = ListBook.of(ride.fixes)
            assertTimes(book)
            assertTrue("round $round: ${book.begun.sumOf { it.totals.meters }} of ${ride.realMeters}", book.begun.sumOf { it.totals.meters } < ride.realMeters * 1.1 + 2_000)
        }
    }
}
