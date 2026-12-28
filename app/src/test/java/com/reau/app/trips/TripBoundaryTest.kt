package com.reau.app.trips

import org.junit.Assert.assertEquals
import org.junit.Test

/** Where a trip begins and ends: the panel seen or not, the pauses, and the trip of before that goes on. */
class TripBoundaryTest {
    private val book = ListBook()
    private val boundary = TripBoundary(book)

    private fun mark(second: Int, kind: TripKind = TripKind.MOVE) = TripMark(kind, TripFix(second * 1000L, 10.0, 20.0, 5f, 10f))

    private fun move(vararg seconds: Int) = boundary.take(seconds.map { mark(it) })

    private fun begun() = book.begun.map { trip -> trip.startMs / 1000 to trip.points.size }

    @Test
    fun `with no panel nothing is a trip`() {
        move(1, 2, 3)
        assertEquals(emptyList<Any>(), begun())
    }

    @Test
    fun `the panel connecting brings the last five minutes of movement`() {
        move(*(1..400).toList().toIntArray())
        boundary.connected()
        assertEquals(listOf(100L to 301), begun())
        move(401)
        assertEquals(listOf(100L to 302), begun())
        boundary.connected()
        assertEquals("connecting again changes nothing", listOf(100L to 302), begun())
    }

    @Test
    fun `a stop left over from the movement forgotten begins no trip`() {
        move(1)
        boundary.take(listOf(mark(2, TripKind.STOP)))
        move(302, 303)
        boundary.connected()
        assertEquals(listOf(302L to 2), begun())
    }

    @Test
    fun `a pause of exactly twenty minutes goes on, and a longer one begins another`() {
        boundary.connected()
        move(1, 2)
        boundary.take(listOf(mark(3, TripKind.STOP)))
        move(1_203)
        assertEquals(1, book.begun.size)
        move(2_404)
        assertEquals(listOf(1L to 4, 2_404L to 1), begun())
    }

    @Test
    fun `a stop said after the trip was over is no trip`() {
        boundary.connected()
        move(1, 2)
        boundary.take(listOf(mark(2_000, TripKind.STOP)))
        assertEquals(listOf(1L to 2), begun())
        move(2_100)
        assertEquals(2, book.begun.size)
    }

    @Test
    fun `the trip of before goes on when it moves in time`() {
        book.begin(1_000)
        boundary.resume(startMs = 1_000, lastMs = 60_000)
        move(1_250, 1_260)
        assertEquals("not before the panel is seen", listOf(1L to 0), begun())
        boundary.connected()
        assertEquals(listOf(1L to 2), begun())
    }

    @Test
    fun `the trip of before is over when it moves too late, or was erased`() {
        book.begin(1_000)
        boundary.connected()
        boundary.resume(startMs = 1_000, lastMs = 60_000)
        move(1_261)
        assertEquals(2, book.begun.size)
        boundary.forget()
        move(1_262)
        assertEquals(3, book.begun.size)
    }

    @Test
    fun `a trip never outgrows its clock`() {
        boundary.connected()
        val week = 7 * 24 * 3_600
        for (second in 0..week step 1_200) move(second)
        assertEquals(1, book.begun.size)
        move(week + 1)
        assertEquals(2, book.begun.size)
    }
}
