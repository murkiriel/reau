package com.reau.app.trips

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The time of the video of a trip: how long it is, where the bike is in each of its frames, and that it goes nowhere that the rider keeps to themselves. */
class TripReelTest {
    private fun reel(points: List<TripPoint>, meters: Int = 0): Pair<TripReel, TripSent> {
        val sent = sentOf(points, meters)!!
        return TripReel.of(sent.seen, TripShape.ofParts(sent.seen.parts)!!)!! to sent
    }

    private fun frames(reel: TripReel) = (0 until TripReel.FRAMES).map(reel::at)

    /** [points], stopped for [seconds] after the one of the index [at]. */
    private fun stopped(points: List<TripPoint>, at: Int, seconds: Int): List<TripPoint> {
        val here = points[at]
        val stop = here.copy(kind = TripKind.STOP, speedCms = 0)
        val go = here.copy(tMs = here.tMs + seconds * 1_000)
        return points.take(at) + stop + go + points.drop(at + 1).map { it.copy(tMs = it.tMs + seconds * 1_000) }
    }

    @Test
    fun `a video is from 20 to 30 seconds, of 30 frames each, with the last 3 standing still, however long the trip`() {
        assertEquals(30, TripReel.FPS)
        val seconds = TripReel.FRAMES / TripReel.FPS
        assertTrue("$seconds", seconds in 20..30)
        assertEquals(3 * TripReel.FPS, TripReel.FRAMES - TripReel.RIDE_FRAMES)
        assertEquals(24, seconds)
        for (trip in listOf(route(0 to 0, 90 to 0), route(0 to 0, 200_000 to 0, 200_000 to 100_000))) {
            val (reel, sent) = reel(trip)
            val all = frames(reel)
            assertEquals(List(TripReel.HOLD_FRAMES) { true }, all.takeLast(TripReel.HOLD_FRAMES).map { it.done })
            assertFalse(all.take(TripReel.RIDE_FRAMES).any { it.done })
            val last = all.last()
            assertEquals(sent.seen.totals.meters, last.meters)
            assertEquals(sent.seen.totals.totalMs, last.elapsedMs)
            assertEquals(trip.last().tMs, last.tMs)
            val near = all[TripReel.RIDE_FRAMES - 1]
            assertTrue("the ride comes to its end by the end of it", trip.last().tMs - near.tMs <= trip.last().tMs / 600 + 1)
        }
    }

    @Test
    fun `it starts at the start and goes on at one pace, its numbers growing and never past the trip's`() {
        val (reel, sent) = reel(route(0 to 0, 9_000 to 0, 9_000 to 9_000))
        val all = frames(reel)
        assertEquals(0, all.first().tMs)
        assertEquals(0, all.first().meters)
        for ((a, b) in all.zipWithNext()) assertTrue(a.tMs <= b.tMs && a.meters <= b.meters && a.elapsedMs <= b.elapsedMs)
        assertTrue(all.all { it.meters <= sent.seen.totals.meters && it.elapsedMs <= sent.seen.totals.totalMs })
        val half = all[TripReel.RIDE_FRAMES / 2]
        assertEquals(sent.seen.totals.meters / 2.0, half.meters.toDouble(), 100.0)
        assertEquals(9_000.0, half.place.east, 100.0)
    }

    @Test
    fun `a long stop takes little of the video`() {
        val (reel, _) = reel(stopped(route(0 to 0, 9_000 to 0), 300, 3 * 3_600))
        val still = frames(reel).take(TripReel.RIDE_FRAMES).zipWithNext().count { (a, b) -> a.place == b.place }
        assertTrue("$still frames", still in 1..TripReel.RIDE_FRAMES / 50)
    }

    @Test
    fun `hundreds of stops, all together, take a quarter of the time that the bike moves at most`() {
        var trip = route(0 to 0, 30_000 to 0)
        // All of them in the second half of the way.
        for (at in 1_900 downTo 1_000 step 2) trip = stopped(trip, at, 40)
        val half = frames(reel(trip).first).indexOfFirst { it.place.east >= 15_000 }
        assertTrue("$half", half > TripReel.RIDE_FRAMES * 0.35)
    }

    @Test
    fun `a part that begins with a stop has its time, and the last frame of the ride is at its end`() {
        val points = route(0 to 0, 9_000 to 0)
        val stop = points[0].copy(kind = TripKind.STOP, speedCms = 0)
        val later = points.drop(1).map { it.copy(tMs = it.tMs + 600_000) }
        val seen = TripSeen(listOf(listOf(stop) + later), TripSum(begun = true).apply { (listOf(stop) + later).forEach(::add) }.totals)
        val reel = TripReel.of(seen, TripShape.ofParts(seen.parts)!!)!!
        val near = reel.at(TripReel.RIDE_FRAMES - 1)
        assertEquals(seen.totals.totalMs, near.elapsedMs)
        assertEquals(seen.totals.meters, near.meters)
    }

    @Test
    fun `no frame is near what is hidden, also when the trip goes by home in the middle of it`() {
        val trip = route(0 to 0, 0 to 6_000, 6_000 to 6_000, 6_000 to 0, 0 to 0, -6_000 to 0, -6_000 to -6_000)
        for (meters in listOf(500, 1_000, 2_000)) {
            val (reel, sent) = reel(trip, meters)
            assertTrue("it is cut in two", sent.seen.parts.size > 1)
            val ends = listOf(trip.first(), trip.last())
            val shape = TripShape.ofParts(sent.seen.parts)!!
            val hidden = ends.map(shape::placeOf)
            val all = frames(reel)
            for ((a, b) in all.zipWithNext()) assertTrue("the numbers do not go back at a cut", a.meters <= b.meters && a.elapsedMs <= b.elapsedMs)
            for (frame in all) {
                for (end in hidden) assertTrue("$meters", Math.hypot(frame.place.east - end.east, frame.place.north - end.north) >= meters - 1)
                assertTrue("nor at a time that is not seen", sent.seen.parts.any { frame.tMs in it.first().tMs..it.last().tMs })
                assertTrue(frame.meters <= sent.seen.totals.meters && frame.elapsedMs <= sent.seen.totals.totalMs)
            }
        }
    }

    @Test
    fun `a way that the GPS did not see is said to be unknown, and a trip that no time went by in has no video`() {
        val points = route(0 to 0, 30_000 to 0)
        val tunnel = points.take(500) + points.drop(900)
        assertTrue(frames(reel(tunnel).first).any { !it.known })
        assertTrue(frames(reel(points).first).all { it.known })
        val still = listOf(points[0], points[100].copy(tMs = 0))
        val shape = TripShape.of(still)!!
        assertNull(TripReel.of(TripSeen(listOf(still), TripTotals()), shape))
    }
}
