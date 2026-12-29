package com.reau.app.trips

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Where a trip begins and ends: the panel seen or not, the pauses, and the trip of before that goes on. */
class TripBoundaryTest {
    private val book = ListBook()
    private val boundary = TripBoundary(book)

    private fun mark(second: Int, kind: TripKind = TripKind.MOVE) = TripMark(kind, TripFix(second * 1000L, 10.0, 20.0, 5f, 10f))

    private fun move(vararg seconds: Int) = boundary.take(seconds.map { mark(it) })

    private fun connected(second: Int) = boundary.connected(second * 1000L)

    /** The panel is gone at [ms], which is looked at before what moves then. */
    private fun gone(ms: Long) = boundary.gone(ms)

    private fun begun() = book.begun.map { trip -> trip.startMs / 1000 to trip.points.size }

    @Test
    fun `with no panel nothing is a trip`() {
        move(1, 2, 3)
        assertEquals(emptyList<Any>(), begun())
    }

    @Test
    fun `the panel connecting for the first time brings the last five minutes of movement, however late`() {
        move(*(1..400).toList().toIntArray())
        connected(900)
        assertEquals(listOf(100L to 301), begun())
        move(901)
        assertEquals(listOf(100L to 302), begun())
        connected(902)
        assertEquals("connecting again changes nothing", listOf(100L to 302), begun())
    }

    @Test
    fun `a stop left over from the movement forgotten begins no trip`() {
        move(1)
        boundary.take(listOf(mark(2, TripKind.STOP)))
        move(302, 303)
        connected(303)
        assertEquals(listOf(302L to 2), begun())
    }

    @Test
    fun `a pause of exactly twenty minutes goes on, and a longer one begins another`() {
        connected(0)
        move(1, 2)
        boundary.take(listOf(mark(3, TripKind.STOP)))
        move(1_203)
        assertEquals(1, book.begun.size)
        move(2_404)
        assertEquals(listOf(1L to 4, 2_404L to 1), begun())
    }

    @Test
    fun `a stop said after the trip was over is no trip`() {
        connected(0)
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
        connected(1_270)
        assertEquals(listOf(1L to 2), begun())
    }

    @Test
    fun `it may still be added to for as long as a movement of its pause may be told of`() {
        assertFalse("there is none", boundary.mayGoOn(1_000))
        connected(0)
        move(1, 2)
        assertTrue(boundary.mayGoOn(2_000))
        val over = 2_000 + TripRules.PAUSE_MS + TripRules.CREPT_MS
        assertTrue("a queue is told of five minutes after it began", boundary.mayGoOn(over))
        assertFalse(boundary.mayGoOn(over + 1))
        gone(over)
        move(1_200)
        assertTrue("it waits for the panel, however late that comes", boundary.mayGoOn(20 * over))
        boundary.connected(20 * over)
        assertEquals("but this one had stopped long before", listOf(1L to 2), begun())
        assertFalse(boundary.mayGoOn(20 * over))
        boundary.resume(startMs = 1_000, lastMs = 60_000)
        assertTrue(boundary.mayGoOn(60_000))
        boundary.forget()
        assertFalse("nor when it was erased", boundary.mayGoOn(60_000))
    }

    @Test
    fun `the trip of before is over when it moves too late, or was erased`() {
        book.begin(1_000)
        connected(0)
        boundary.resume(startMs = 1_000, lastMs = 60_000)
        move(1_261)
        assertEquals(2, book.begun.size)
        boundary.forget()
        move(1_262)
        assertEquals(3, book.begun.size)
    }

    @Test
    fun `a trip never outgrows its clock`() {
        connected(0)
        val week = 7 * 24 * 3_600
        for (second in 0..week step 1_200) move(second)
        assertEquals(1, book.begun.size)
        move(week + 1)
        assertEquals(2, book.begun.size)
    }

    @Test
    fun `with the panel gone what moves is the bike, until it has stood for more than five minutes`() {
        connected(10)
        for (second in 11..400) {
            gone(second * 1000L)
            move(second)
        }
        gone(700_000)
        assertTrue("a quick stop", boundary.open)
        move(700)
        assertEquals(listOf(11L to 391), begun())
        gone(1_000_001)
        assertFalse(boundary.open)
        move(1_001, 1_002)
        assertEquals("nobody knows what it is", listOf(11L to 391), begun())
    }

    @Test
    fun `the five minutes begin when the panel goes, if the bike stood before that`() {
        move(1)
        connected(1)
        for (second in 2..900) connected(second)
        gone(1_200_000)
        assertTrue(boundary.open)
        gone(1_200_001)
        assertFalse(boundary.open)
    }

    @Test
    fun `what waited is of the bike when the panel comes back up to two minutes after it, and of nobody later`() {
        for ((late, points) in listOf(120_000L to 5, 120_001L to 1)) {
            val book = ListBook()
            val boundary = TripBoundary(book).apply { connected(1_000) }
            boundary.take(listOf(mark(1)))
            boundary.gone(305_000)
            boundary.take(listOf(mark(305), mark(306), mark(307), mark(308, TripKind.STOP)))
            boundary.connected(308_000 + late)
            assertEquals("$late", points, book.begun.single().points.size)
            boundary.take(listOf(mark(430)))
            assertEquals("and the trip goes on", points + 1, book.begun.single().points.size)
            boundary.gone(731_000)
            boundary.take(listOf(mark(731)))
            boundary.connected(732_000)
            assertEquals("with nothing left of before", points + 2, book.begun.single().points.size)
        }
    }

    @Test
    fun `it waits for five minutes at most, and the panel gone before it ever came changes nothing`() {
        connected(0)
        move(1)
        gone(310_000)
        move(*(200..600).toList().toIntArray())
        connected(600)
        assertEquals("from 300 on", listOf(1L to 302), begun())
        val never = TripBoundary(book).apply { gone(700_000) }
        assertFalse(never.open)
    }

    @Test
    fun `the trip erased with the panel gone, the bike that goes on makes another`() {
        connected(0)
        move(1, 2)
        gone(100_000)
        boundary.forget()
        gone(101_000)
        move(101, 102)
        assertEquals(listOf(1L to 2, 101L to 2), begun())
    }
}
