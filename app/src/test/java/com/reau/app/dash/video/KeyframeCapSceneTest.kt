package com.reau.app.dash.video

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * One change of scene, one cut (ride of 27/12/2026: going back from the menu to the map put out a P frame of 16896 B and, 0.17 s later, a keyframe of 32093 B; the second cut took the bitrate to 40 % and the
 * quick climb with it, and the picture was blocks for 1.5 s). The app's own cap and ceiling, 16 kB, and the frame sizes of that ride.
 */
class KeyframeCapSceneTest {
    private val ceiling = BigFrames.CEILING_BYTES

    private fun KeyframeCap.p(bytes: Int) = onOversizeFrame(bytes, ceiling)

    /** A regulator recovering from an earlier keyframe over the cap, at the factor the ride had before the menu: 0.61. */
    private fun recovering(): KeyframeCap {
        val c = KeyframeCap()
        c.onKeyframe(28_235) // 0.51
        repeat(4) { c.onKeyframe(5_000) } // two calm keyframes give 0.05 each
        assertEquals(0.61, c.factor, 0.001)
        return c
    }

    @Test
    fun `the P frame and the keyframe of the way back to the map are one cut, and the next keyframe gives back what was in force`() {
        val c = recovering()
        assertEquals(0.52, c.p(16_896)!!.factor, 0.001)
        assertNull("the keyframe of the same scene", c.onKeyframe(32_093))
        assertNull(c.p(2_736))
        assertEquals(0.61, c.onKeyframe(1_309)!!.factor, 0.001)
    }

    @Test
    fun `the two big P frames of the opening are one cut, to the floor, and the climb goes to the full bitrate`() {
        val c = KeyframeCap()
        c.startRamp()
        repeat(3) { c.onKeyframe(5_821) }
        assertEquals("0.9 x 16000 / 35952, as the ride log has it (idrcap=0.40)", 0.4005, c.p(35_952)!!.factor, 0.0001)
        assertNull(c.p(30_656))
        assertEquals(listOf(0.6, 0.8, 1.0), (1..3).map { Math.round(c.onKeyframe(3_853)!!.factor * 10) / 10.0 })
    }

    @Test
    fun `two P frames of one scene that does not reach the floor are cut once`() {
        val c = KeyframeCap()
        val first = c.p(17_808)!!.factor
        assertNull(c.p(30_656))
        assertEquals(first, c.factor, 1e-9)
        assertEquals(1.0, c.onKeyframe(5_000)!!.factor, 1e-9)
    }

    @Test
    fun `a keyframe and then a P frame are one cut, and the factor climbs quickly back to what was before the keyframe`() {
        val c = KeyframeCap()
        val cut = c.onKeyframe(16_189)!!.factor
        assertNull(c.p(17_808))
        assertEquals(cut, c.factor, 1e-9)
        assertEquals(1.0, c.onKeyframe(5_000)!!.factor, 1e-9)
    }

    @Test
    fun `a keyframe over the cap on its own is regulated as before, with the slow recovery`() {
        val c = KeyframeCap()
        assertEquals(0.45, c.onKeyframe(32_000)!!.factor, 1e-9)
        assertNull(c.onKeyframe(5_000))
        assertNull(c.onKeyframe(5_000))
        assertEquals(0.5, c.onKeyframe(5_000)!!.factor, 1e-9)
    }

    @Test
    fun `the scene ends at its keyframe, so a P frame after it is cut again`() {
        val c = KeyframeCap()
        c.onKeyframe(16_189)
        c.onKeyframe(5_000)
        val before = c.factor
        assertEquals(before * 0.9 * 16_000 / 17_808, c.p(17_808)!!.factor, 1e-9)
    }

    @Test
    fun `a phone whose keyframes are always over the cap goes to the floor and stays, big P frames or not`() {
        val alone = KeyframeCap()
        repeat(20) { alone.onKeyframe(20_000) }
        assertEquals(KeyframeCap.FLOOR, alone.factor, 1e-9)

        val after = KeyframeCap() // a big P frame before each keyframe
        val before = KeyframeCap() // and one after each
        repeat(20) {
            after.p(17_000)
            after.onKeyframe(20_000)
            before.onKeyframe(20_000)
            before.p(17_000)
        }
        assertEquals(KeyframeCap.FLOOR, after.factor, 1e-9)
        assertEquals(KeyframeCap.FLOOR, before.factor, 1e-9)
        assertNull("no quick climb is left armed", before.onKeyframe(5_000))
        assertNull("after either order", after.onKeyframe(5_000))
    }

    @Test
    fun `the second keyframe over the cap in a row is never spared`() {
        val c = KeyframeCap()
        val first = c.onKeyframe(18_000)!!.factor
        assertEquals(first * 0.9 * 16_000 / 18_000, c.onKeyframe(18_000)!!.factor, 1e-9)
        val second = c.factor
        assertEquals("nor is a P frame after it", second * 0.9 * 16_000 / 17_000, c.p(17_000)!!.factor, 1e-9)
    }

    @Test
    fun `a keyframe is spared again only after three keyframes under the cap`() {
        for (calm in listOf(2, 3)) {
            val c = KeyframeCap()
            c.onKeyframe(17_000)
            repeat(calm) { c.onKeyframe(13_000) }
            c.p(17_000)!!
            val asked = c.factor
            val change = c.onKeyframe(32_000)
            if (calm == 3) assertNull(change) else assertEquals(KeyframeCap.FLOOR, change!!.factor, 1e-9)
            assertEquals(calm == 3, c.factor == asked)
        }
    }

    @Test
    fun `a reconnection in the middle of a scene ends it, and the keyframe after it over the cap ends the ramp`() {
        val c = KeyframeCap()
        c.p(17_000)!!
        c.startRamp()
        c.onKeyframe(32_000)
        assertNull("regulated, not spared: no climb is left", c.onKeyframe(5_000))
        assertEquals(KeyframeCap.FLOOR, c.factor, 1e-9)
    }
}
