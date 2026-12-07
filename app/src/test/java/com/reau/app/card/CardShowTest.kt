package com.reau.app.card

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CardShowTest {
    private val said = mutableListOf<Triple<Int, WallpaperProblem, Boolean>>()
    private fun run(vararg tries: (CardShow.Turn) -> Unit, timeoutMs: Long = 1_000) =
        CardShow.run(tries.toList(), timeoutMs) { index, problem, error -> said += Triple(index, problem, error != null) }

    @Test
    fun `the first picture that is drawn is the one, with nothing to say`() {
        assertEquals(CardShow.Result.Drawn(0, null), run({ }, { error("not asked") }))
        assertTrue(said.isEmpty())
    }

    @Test
    fun `a picture that cannot be had gives way to the next, and the first problem is the one told`() {
        val result = run({ throw WallpaperFailure(WallpaperProblem.MISSING) }, { throw IllegalStateException("surface") }, { })
        assertEquals(CardShow.Result.Drawn(2, WallpaperProblem.MISSING), result)
        assertEquals(listOf(Triple(0, WallpaperProblem.MISSING, true), Triple(1, WallpaperProblem.DRAW_FAILED, true)), said)
    }

    @Test
    fun `a drawing that throws is a drawing that failed, not a picture that could not be read`() {
        val result = run({ throw SecurityException("lock") }, { })
        assertEquals(CardShow.Result.Drawn(1, WallpaperProblem.DRAW_FAILED), result)
    }

    @Test
    fun `a picture that takes too long is left and the next goes, said as too slow without an exception`() {
        val result = run({ Thread.sleep(5_000) }, { }, timeoutMs = 100)
        assertEquals(CardShow.Result.Drawn(1, WallpaperProblem.TOO_SLOW), result)
        assertEquals(listOf(Triple(0, WallpaperProblem.TOO_SLOW, false)), said)
    }

    @Test
    fun `when not one is drawn the first problem is told, and the dash is never left waiting`() {
        val result = run({ throw WallpaperFailure(WallpaperProblem.NOT_READABLE) }, { error("x") })
        assertEquals(CardShow.Result.NothingDrawn(WallpaperProblem.NOT_READABLE), result)
        assertEquals(2, said.size)
    }

    @Test
    fun `a try that was given up never draws afterwards, and the one that went is the last on the surface`() {
        val lock = Any()
        val onSurface = java.util.Collections.synchronizedList(mutableListOf<Int>())
        val slow = { turn: CardShow.Turn ->
            // Not a sleep: an interrupt (what BoundedCall does) must not end it, as a file read or a wait for a lock is not ended by one.
            val end = System.nanoTime() + 400_000_000L
            while (System.nanoTime() < end) Thread.onSpinWait()
            CardShow.drawIfCurrent(lock, turn) { onSurface += 0 }
        }
        val next = { turn: CardShow.Turn -> CardShow.drawIfCurrent(lock, turn) { onSurface += 1 } }
        assertEquals(CardShow.Result.Drawn(1, WallpaperProblem.TOO_SLOW), run(slow, next, timeoutMs = 100))
        Thread.sleep(800)
        assertEquals("the late try found itself given up", listOf(1), onSurface.toList())
    }

    @Test
    fun `a try that is current draws, a given up one does not, and two never draw at once`() {
        val lock = Any()
        val turn = CardShow.Turn()
        var drawn = 0
        CardShow.drawIfCurrent(lock, turn) { drawn++ }
        assertEquals(1, drawn)
        turn.abandon()
        CardShow.drawIfCurrent(lock, turn) { drawn++ }
        assertEquals(1, drawn)
        var inside = 0
        var most = 0
        val threads = List(4) {
            Thread { CardShow.drawIfCurrent(lock, CardShow.Turn()) { inside++; most = maxOf(most, inside); Thread.sleep(20); inside-- } }.also { it.start() }
        }
        threads.forEach { it.join() }
        assertEquals(1, most)
    }

    @Test
    fun `with no picture at all nothing is drawn`() {
        assertEquals(CardShow.Result.NothingDrawn(WallpaperProblem.DRAW_FAILED), run())
        assertNull(said.firstOrNull())
    }
}
