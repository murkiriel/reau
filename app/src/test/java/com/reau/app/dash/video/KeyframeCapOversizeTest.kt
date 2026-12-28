package com.reau.app.dash.video

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The big frames' containment (R01, 11/12/2026): a frame that is not a keyframe of the regulator's and comes out over the ceiling of [BigFrames] makes the bitrate asked of the codec dip, and the keyframes that
 * follow bring it back to what was in force before, a fifth at a time. The frame itself is never the cap's to cut; the cap only changes what the next ones may be.
 */
class KeyframeCapOversizeTest {
    // The arithmetic of the regulator is the same at any cap and ceiling: these are written for a cap of 50 kB and a ceiling of 30 kB (the app's own are both [KeyframeCap.CAP_BYTES], which the last tests use).
    private val cap = 50_000

    private val ceiling = 30_000

    @Test
    fun `a frame at or under the ceiling changes nothing`() {
        val c = KeyframeCap(capBytes = cap)
        assertNull(c.onOversizeFrame(ceiling, ceiling))
        assertNull(c.onOversizeFrame(4_000, ceiling))
        assertEquals(1.0, c.factor, 1e-9)
        assertEquals(400_000, c.effective(400_000))
    }

    @Test
    fun `a frame over the ceiling dips the bitrate to a tenth under what would have fitted, and says so`() {
        val c = KeyframeCap(capBytes = cap)
        val change = c.onOversizeFrame(33_000, ceiling)!!
        assertEquals(0.9 * 30_000 / 33_000, change.factor, 1e-9)
        assertTrue(change.oversize)
        assertFalse("it is not the keyframe cap's own overshoot", change.overCap)
        assertTrue("it climbs back", change.ramp)
        assertEquals(ceiling, change.capBytes)
        assertEquals(33_000, change.keyframeBytes)
        assertEquals(
            "keyframe cap: frame of 33000 B over the 30000 B big-frame ceiling, the bitrate dips and climbs back -> bitrate 327 kbps (idrcap=0.82)",
            KeyframeCap.changeLine(change, c.effective(400_000)),
        )
    }

    @Test
    fun `the three frames of the ride of 10 December are one change of scene, cut as the biggest asks, and the next keyframes give it all back`() {
        val c = KeyframeCap(capBytes = cap)
        assertEquals(0.9 * 30_000 / 33_000, c.onOversizeFrame(33_000, ceiling)!!.factor, 1e-9)
        assertEquals("not one cut on top of the other", 0.9 * 30_000 / 55_000, c.onOversizeFrame(55_000, ceiling)!!.factor, 1e-9)
        assertNull(c.onOversizeFrame(33_000, ceiling))
        val climb = (1..4).map { c.onKeyframe(7_000)?.factor }
        assertEquals(listOf(0.69, 0.89, 1.0, null), climb.map { it?.let { f -> Math.round(f * 100) / 100.0 } })
        assertEquals(400_000, c.effective(400_000))
    }

    @Test
    fun `the factor the cap's own regulation had reached is the goal it climbs back to, never more`() {
        val c = KeyframeCap(capBytes = cap)
        c.onKeyframe(52_000) // over the 50 kB cap: 0.865
        c.onKeyframe(7_000) // the scene is over
        val before = c.factor
        assertEquals(0.9 * 50_000 / 52_000, before, 1e-9)
        c.onOversizeFrame(33_000, ceiling)!!
        assertEquals("too soon for a passing cut", KeyframeCap.SUSTAINED_FLOOR, c.factor, 1e-9)
        assertEquals("the first keyframe under the cap is back at what was in force", before, c.onKeyframe(7_000)!!.factor, 1e-9)
        assertNull("and that is the end of the climb", c.onKeyframe(7_000))
    }

    @Test
    fun `a ramp already climbing keeps its goal through a big frame`() {
        val c = KeyframeCap(capBytes = cap)
        c.startRamp()
        c.onKeyframe(7_000) // 0.6
        c.onOversizeFrame(55_000, ceiling)!!
        val factors = (1..4).map { c.onKeyframe(7_000)?.factor }
        assertEquals("up to the full bitrate that the ramp was going to", 1.0, c.factor, 1e-9)
        assertNotNull(factors.first())
    }

    @Test
    fun `a keyframe over the cap in the middle of the dip takes over, as it does over any ramp`() {
        val c = KeyframeCap(capBytes = cap)
        c.onOversizeFrame(33_000, ceiling)!!
        assertTrue("the scene's own keyframe deepens the cut and leaves the climb armed", c.onKeyframe(100_000)!!.ramp)
        val next = c.onKeyframe(100_000)!!
        assertTrue(next.overCap)
        assertEquals("over the cap too, and it gives a step back: 0.45 to 0.65", 0.65, next.factor, 1e-9)
        assertEquals(KeyframeCap.SUSTAINED_FLOOR, c.onKeyframe(7_000)!!.factor, 1e-9)
        assertNull("no longer climbing: a calm keyframe waits for its three", c.onKeyframe(7_000))
    }

    @Test
    fun `with the app's ceiling a P frame of 16000 B changes nothing and one of 17 kB lowers the bitrate`() {
        val c = KeyframeCap()
        assertNull("at the ceiling, not over it", c.onOversizeFrame(16_000, BigFrames.CEILING_BYTES))
        assertEquals(1.0, c.factor, 1e-9)
        val change = c.onOversizeFrame(17_000, BigFrames.CEILING_BYTES)!!
        assertEquals(0.9 * 16_000 / 17_000, change.factor, 1e-9)
        assertEquals(16_000, change.capBytes)
    }

    @Test
    fun `a cap that is off never changes anything`() {
        val c = KeyframeCap(enabled = false)
        assertNull(c.onOversizeFrame(99_000, ceiling))
        assertEquals(1.0, c.factor, 1e-9)
        assertEquals(400_000, c.effective(400_000))
    }

    @Test
    fun `the keyframe and the ramp lines are what they were`() {
        val c = KeyframeCap(capBytes = cap)
        val over = c.onKeyframe(100_000)!!
        assertEquals("keyframe cap: IDR of 100000 B over the 50000 B cap -> bitrate 180 kbps (idrcap=0.45)", KeyframeCap.changeLine(over, c.effective(400_000)))
    }
}
