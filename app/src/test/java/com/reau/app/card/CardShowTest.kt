package com.reau.app.card

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CardShowTest {
    private val said = mutableListOf<Triple<Int, WallpaperProblem, Boolean>>()
    private fun run(vararg tries: () -> Unit, timeoutMs: Long = 1_000) =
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
    fun `with no picture at all nothing is drawn`() {
        assertEquals(CardShow.Result.NothingDrawn(WallpaperProblem.DRAW_FAILED), run())
        assertNull(said.firstOrNull())
    }
}
