package com.reau.app.trips

import org.junit.Assert.assertEquals
import org.junit.Test

/** Whether the bike rode on at a moment of its trip: two hundred metres in the minute after it. */
class TripMovesTest {
    private val start = FakeClock.NOON

    /** The bike at [mps], a point a second from [from] to [to]; and what comes before it, [stop]. */
    private fun reading(from: Int, to: Int, mps: Int, stop: Int? = null) = TripReading(start, 0, keepPoints = true).apply {
        stop?.let { add(TripPoint(TripKind.STOP, it * 1_000, 0, 0)) }
        for (s in from..to) add(TripPoint(TripKind.MOVE, s * 1_000, (s * mps / 111_195.0 * 1e7).toInt(), 0))
    }

    private fun TripReading.rodeOn(second: Int) = TripMoves(start, this).rodeOn(start + second * 1_000)

    @Test
    fun `it did with two hundred metres made in the next minute, and did not with less`() {
        assertEquals(listOf(true, true, true), listOf(0, 10, 100).map { reading(0, 200, mps = 15).rodeOn(it) })
        assertEquals("slow traffic, 210 m in a minute", true, reading(0, 200, mps = 4).rodeOn(10))
        assertEquals("180 m in a minute", false, reading(0, 200, mps = 3).rodeOn(10))
        assertEquals("the ride ended 150 m on", false, reading(0, 60, mps = 15).rodeOn(50))
    }

    @Test
    fun `it did not when it stood, was not seen, or was not there yet`() {
        assertEquals("it left 40 s later", false, reading(100, 200, mps = 15, stop = 50).rodeOn(60))
        assertEquals("last seen 11 s before", false, TripReading(start, 0, true).apply { add(TripPoint(TripKind.MOVE, 0, 0, 0)); add(TripPoint(TripKind.MOVE, 20_000, 90_000, 0)) }.rodeOn(11))
        assertEquals("seen 10 s before, and then 1 km away", true, TripReading(start, 0, true).apply { add(TripPoint(TripKind.MOVE, 0, 0, 0)); add(TripPoint(TripKind.MOVE, 20_000, 90_000, 0)) }.rodeOn(10))
        assertEquals("before the trip", false, reading(0, 200, mps = 15).rodeOn(-1))
        assertEquals("no point at all", false, TripReading(start, 0, true).rodeOn(5))
        assertEquals("after the last one", false, reading(0, 60, mps = 15).rodeOn(90))
    }
}
