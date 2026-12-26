package com.reau.app.dash.video

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The ramp of the keyframe's size after a restart ([KeyframeCap.startRamp]; ride of 04/12/2026: the keyframe after the reconnection was about 15 kB, 5.4 s before the
 * dash went quiet again): the next keyframes are asked at 40 % of the bitrate and climb 20 % at each one, 1 s apart, up to what was in force.
 */
class KeyframeCapRampTest {
    // The arithmetic of the regulator is the same at any cap: these are written for one of 50 kB (the app's own is [KeyframeCap.CAP_BYTES]).
    private val cap = 50_000

    @Test
    fun `a restart asks the next keyframes at 40 percent and each one under the cap gives 20 percent back, to the full bitrate in 3 s`() {
        val c = KeyframeCap(capBytes = cap)
        val start = c.startRamp()!!
        assertEquals(0.4, start.factor, 1e-9)
        assertTrue(start.ramp)
        assertEquals(160_000, c.effective(400_000))
        val factors = (1..4).map { c.onKeyframe(7_000)?.factor }
        assertEquals(listOf(0.6, 0.8, 1.0, null), factors.map { it?.let { f -> Math.round(f * 10) / 10.0 } })
        assertEquals(1.0, c.factor, 1e-9)
        assertEquals("the bitrate is the others' again", 400_000, c.effective(400_000))
    }

    @Test
    fun `the keyframes of the ramp say so in the log, and the start says it too`() {
        val c = KeyframeCap(capBytes = cap)
        val start = c.startRamp()!!
        assertEquals("keyframe cap: stream restart, the first keyframes start small -> bitrate 160 kbps (idrcap=0.40)", KeyframeCap.changeLine(start, c.effective(400_000)))
        val up = c.onKeyframe(6_500)!!
        assertTrue(up.ramp)
        assertFalse(up.overCap)
        assertEquals("keyframe cap: IDR of 6500 B, restart ramp climbing -> bitrate 240 kbps (idrcap=0.60)", KeyframeCap.changeLine(up, c.effective(400_000)))
    }

    @Test
    fun `a keyframe over the cap in the middle of the ramp ends it and the usual rule takes over`() {
        val c = KeyframeCap(capBytes = cap)
        c.startRamp()
        c.onKeyframe(7_000)
        val over = c.onKeyframe(100_000)!!
        assertTrue(over.overCap)
        assertFalse(over.ramp)
        assertEquals(0.4, c.factor, 1e-9)
        assertNull("no longer climbing: a calm keyframe waits for its three", c.onKeyframe(7_000))
    }

    @Test
    fun `the ramp climbs only to the factor that was in force, a phone that needed the cap keeps it`() {
        val c = KeyframeCap(capBytes = cap)
        c.onKeyframe(62_500)
        assertEquals(0.72, c.factor, 1e-9)
        c.startRamp()
        assertEquals(0.4, c.factor, 1e-9)
        assertEquals(0.6, c.onKeyframe(7_000)!!.factor, 1e-9)
        assertEquals(0.72, c.onKeyframe(7_000)!!.factor, 1e-9)
        assertNull(c.onKeyframe(7_000))
        assertEquals(0.72, c.factor, 1e-9)
    }

    @Test
    fun `a regulator off, or one already at the floor, has no ramp to start`() {
        assertNull(KeyframeCap(enabled = false).startRamp())
        val low = KeyframeCap(capBytes = cap)
        low.onKeyframe(500_000)
        assertEquals(KeyframeCap.FLOOR, low.factor, 1e-9)
        assertNull(low.startRamp())
        assertNull(low.onKeyframe(7_000))
    }

    @Test
    fun `a second restart in the middle of the ramp starts it over and keeps its goal, not the low factor it had climbed to`() {
        val c = KeyframeCap(capBytes = cap)
        c.onKeyframe(62_500)
        assertEquals(0.72, c.factor, 1e-9)
        assertNotNull(c.startRamp())
        assertEquals(0.6, c.onKeyframe(7_000)!!.factor, 1e-9)
        assertEquals("a second restart goes back to the start", 0.4, c.startRamp()!!.factor, 1e-9)
        assertEquals(0.6, c.onKeyframe(7_000)!!.factor, 1e-9)
        assertEquals("the goal is still the factor before the first restart", 0.72, c.onKeyframe(7_000)!!.factor, 1e-9)
        assertNull(c.onKeyframe(7_000))
        assertEquals(0.72, c.factor, 1e-9)
    }

    @Test
    fun `starting the ramp twice with no keyframe in between is the same ramp`() {
        val c = KeyframeCap(capBytes = cap)
        assertNotNull(c.startRamp())
        assertNull(c.startRamp())
        assertEquals(1.0, listOf(7_000, 7_000, 7_000).map { c.onKeyframe(it)!!.factor }.last(), 1e-9)
    }

    @Test
    fun `after a ramp that reached its goal a new restart takes the factor then in force as the goal`() {
        val c = KeyframeCap(capBytes = cap)
        c.startRamp()
        repeat(3) { c.onKeyframe(7_000) }
        assertEquals(1.0, c.factor, 1e-9)
        c.onKeyframe(62_500)
        assertEquals(0.72, c.factor, 1e-9)
        c.startRamp()
        repeat(2) { c.onKeyframe(7_000) }
        assertEquals(0.72, c.factor, 1e-9)
    }

    @Test
    fun `the numbers of the ramp`() {
        assertEquals(0.4, KeyframeCap.RAMP_START, 0.0)
        assertEquals(0.2, KeyframeCap.RAMP_STEP, 0.0)
        assertEquals(KeyframeCap.FLOOR, KeyframeCap.RAMP_START, 0.0)
    }
}
