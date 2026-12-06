package com.reau.app.aa

import com.reau.app.dash.ImageGapClock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What watches the picture does not take the pause of the dash's analog screen ([com.reau.app.service.AnalogHold]) for a fault: Android Auto, told to draw nothing, sends no picture, so the
 * stuck-picture watch ([StaleImage]), the nudge ([AaNudge]), the silent-session watch ([VideoSilence]) and the gap of the picture ([ImageGapClock]) are paused, and start over when the focus
 * comes back. Each of them as the owner of the loop calls it: a look every second, with the bike at 60 km/h and the maneuvers advancing.
 */
class AnalogWatchersTest {
    private val lines = mutableListOf<String>()
    private var nudged = 0
    private val nudge = AaNudge({ nudged++ }, { lines += it }, debugBuild = true)

    @Test
    fun `a picture told stuck is told so no more when the dash goes analog, and the 15 s start over when it comes back`() {
        val stale = StaleImage()
        assertNull(stale.check(0, 100, 60.0))
        assertEquals(true, stale.check(15_000, 100, 60.0))
        assertTrue(stale.pause())
        assertFalse("not stale any more", stale.isStale)
        assertFalse("pausing again has nothing more to tell", stale.pause())
        // 13 minutes of analog: the owner does not look; the focus comes back and Android Auto draws.
        assertNull("the first look after the return finds no old silence", stale.check(800_000, 100, 60.0))
        assertNull(stale.check(814_000, 100, 60.0))
        assertEquals("15 s of real silence after the return still counts", true, stale.check(815_000, 100, 60.0))
    }

    @Test
    fun `a picture that was never stuck pauses with nothing to tell`() {
        val stale = StaleImage()
        stale.check(0, 100, 60.0)
        assertFalse(stale.pause())
        assertNull(stale.check(2_000, 100, 60.0))
    }

    @Test
    fun `the nudge makes none in the analog screen and does not say that a picture did not come back`() {
        // The map is stuck and the maneuvers advance: one nudge.
        nudge.tick(15_000, stale = true, kmh = 60.0, maneuversAdvancing = true, pictures = 100)
        assertEquals(1, nudged)
        // The dash goes analog 1 s later: the owner pauses it at every look, and does not call tick.
        val said = lines.size
        nudge.pause()
        assertEquals("the pause is silent", said, lines.size)
        // The look that would have measured the nudge (5 s on) does not exist: nothing says "did not come back".
        nudge.pause()
        assertFalse(lines.toString(), lines.any { "did not come back" in it })
        // Back from the analog screen with a picture alive: a tick measures nothing and nudges nothing.
        nudge.tick(800_000, stale = false, kmh = 60.0, maneuversAdvancing = true, pictures = 101)
        assertEquals(1, nudged)
        assertFalse(lines.toString(), lines.any { "did not come back" in it })
        assertEquals("the trip's count stays", 1, nudge.nudges)
    }

    @Test
    fun `without the pause, the same silence would have been measured as a nudge that failed`() {
        nudge.tick(15_000, stale = true, kmh = 60.0, maneuversAdvancing = true, pictures = 100)
        nudge.tick(20_000, stale = true, kmh = 60.0, maneuversAdvancing = true, pictures = 100)
        assertTrue(lines.toString(), lines.any { "did not come back" in it })
    }

    @Test
    fun `the silent-session watch counts its 10 s from the return of the focus, and tells the end of a silence it had told`() {
        val silence = VideoSilence()
        assertNull(silence.check(0, 0))
        assertEquals(true, silence.check(10_000, 0))
        assertTrue("it was told silent: the owner tells it is no more", silence.restart(20_000))
        assertFalse(silence.isSilent)
        assertNull("a restart at 20 s: 29 s is not 10 s yet", silence.check(29_000, 0))
        assertEquals(true, silence.check(30_000, 0))
        assertFalse("nothing told, nothing to un-tell", VideoSilence().restart(0))
    }

    @Test
    fun `the picture's gap opens none while the dash is analog, and opens one again after`() {
        val gap = ImageGapClock()
        assertNull(gap.streaming(1_000))
        gap.analogHold(true)
        gap.lost(10_000, 100)
        assertEquals("no gap opened in the analog screen", 0L, gap.totalMs(900_000))
        assertNull(gap.streaming(900_000))
        gap.analogHold(false)
        gap.lost(950_000, 100)
        assertTrue(gap.totalMs(960_000) > 0)
        assertTrue(gap.streaming(990_000)!!.startsWith("image back:"))
        gap.forget()
    }

    @Test
    fun `a new projection forgets the analog hold of the gap`() {
        val gap = ImageGapClock()
        gap.analogHold(true)
        gap.forget()
        assertNull(gap.streaming(1_000))
        gap.lost(2_000, 0)
        assertTrue(gap.totalMs(3_000) > 0)
    }
}
