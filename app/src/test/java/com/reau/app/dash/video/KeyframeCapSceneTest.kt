package com.reau.app.dash.video

import java.util.Random
import kotlin.math.max
import kotlin.math.min
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * One change of scene, one cut: the one its biggest frame asks for (ride of 27/12/2026: going back from the menu to the map put out a P frame of 16896 B and, 0.17 s later, a keyframe of 32093 B; the second
 * cut, on top of the first, dropped the quick climb, and the picture was blocks for 1.5 s). The app's own cap and ceiling, 16 kB, and the frame sizes of that ride.
 */
class KeyframeCapSceneTest {
    private val ceiling = BigFrames.CEILING_BYTES

    private fun KeyframeCap.p(bytes: Int) = onOversizeFrame(bytes, ceiling)

    /** A regulator that an earlier keyframe over the cap left at 0.85, with three keyframes under the cap since. */
    private fun recovering(): KeyframeCap {
        val c = KeyframeCap()
        c.onKeyframe(17_000) // 0.847
        repeat(3) { c.onKeyframe(13_000) } // under the cap, and not calm: it holds
        assertEquals(0.847, c.factor, 0.001)
        return c
    }

    @Test
    fun `the P frame and the keyframe of the way back to the map are cut as the keyframe asks, and the next keyframe gives back what was in force`() {
        val c = KeyframeCap()
        assertEquals(0.852, c.p(16_896)!!.factor, 0.001)
        val closing = c.onKeyframe(32_093)!!
        assertEquals(0.9 * 16_000 / 32_093, closing.factor, 1e-9)
        assertTrue("the log calls it a keyframe", closing.overCap)
        assertFalse(closing.oversize)
        assertNull(c.p(2_736))
        assertEquals(listOf(0.649, 0.849, 1.0), listOf(1_309, 4_957, 5_000).map { Math.round(c.onKeyframe(it)!!.factor * 1000) / 1000.0 })
    }

    @Test
    fun `the two big P frames of the opening go to the floor, and the climb goes to the full bitrate`() {
        val c = KeyframeCap()
        c.startRamp()
        repeat(3) { c.onKeyframe(5_821) }
        assertEquals("0.9 x 16000 / 35952, as the ride log has it (idrcap=0.40)", 0.4005, c.p(35_952)!!.factor, 0.0001)
        assertNull(c.p(30_656))
        assertEquals(listOf(0.6, 0.8, 1.0), (1..3).map { Math.round(c.onKeyframe(3_853)!!.factor * 10) / 10.0 })
    }

    @Test
    fun `a bigger second frame deepens the cut to what it asks on its own, never less`() {
        val c = KeyframeCap()
        c.p(17_000)!!
        val second = c.p(55_000)!!
        assertEquals(KeyframeCap.FLOOR, second.factor, 1e-9)
        assertTrue("the log calls it a big frame", second.oversize)
        assertEquals(16_000, second.capBytes)
        assertEquals(listOf(0.6, 0.8, 1.0), (1..3).map { Math.round(c.onKeyframe(5_000)!!.factor * 10) / 10.0 })

        val two = KeyframeCap()
        two.p(17_808)
        assertEquals("0.9 x 16000 / 30656, not on top of 0.81", 0.9 * 16_000 / 30_656, two.p(30_656)!!.factor, 1e-9)
        assertNull("a smaller one changes nothing", two.p(20_000))
    }

    @Test
    fun `a keyframe and then a bigger P frame are cut as the P frame asks, and the factor climbs quickly back to what was before the keyframe`() {
        val c = KeyframeCap()
        c.onKeyframe(16_189)
        assertEquals(0.9 * 16_000 / 17_808, c.p(17_808)!!.factor, 1e-9)
        assertEquals(1.0, c.onKeyframe(5_000)!!.factor, 1e-9)

        val deep = KeyframeCap()
        deep.onKeyframe(16_189)
        deep.p(55_000)!!
        assertEquals("the climb is still to what was before", listOf(0.6, 0.8, 1.0), (1..3).map { Math.round(deep.onKeyframe(5_000)!!.factor * 10) / 10.0 })
    }

    @Test
    fun `after a keyframe and a P frame the quick climb stops at what was in force, not at the full bitrate`() {
        val c = recovering()
        val before = c.factor
        c.onKeyframe(16_189)
        c.p(17_808)!!
        assertEquals(before, c.onKeyframe(5_000)!!.factor, 1e-9)
        assertNull(c.onKeyframe(5_000))
    }

    @Test
    fun `inside a scene the factor is never over what its biggest frame alone would ask`() {
        val random = Random(27_122_026L)
        for (run in 0 until PROPERTY_RUNS) {
            val minChange = if (run % 2 == 0) 0.0 else KeyframeCap.MIN_CHANGE
            val c = KeyframeCap(minChange = minChange)
            // Any history first: cuts, ramps and reconnections; then three keyframes under the cap, so that the next big frame opens a scene.
            repeat(random.nextInt(12)) {
                when (random.nextInt(4)) {
                    0 -> c.startRamp()
                    1 -> c.p(random.nextInt(60_000))
                    else -> c.onKeyframe(1 + random.nextInt(60_000))
                }
            }
            repeat(KeyframeCap.CALM_KEYFRAMES) { c.onKeyframe(1_000 + random.nextInt(14_000)) }
            val start = c.factor
            val byKeyframe = random.nextBoolean()
            var biggest = ceiling + 1 + random.nextInt(60_000)
            if (byKeyframe) c.onKeyframe(biggest) else c.p(biggest)
            fun check() {
                // A cut that begins with the factor at the sustained floor, or under it, may stop there.
                val lowest = if (start > KeyframeCap.SUSTAINED_FLOOR + KeyframeCap.MIN_CHANGE) KeyframeCap.FLOOR else min(start, KeyframeCap.SUSTAINED_FLOOR)
                val alone = max(lowest, start * KeyframeCap.OVERSHOOT_AIM * ceiling / biggest)
                assertTrue("run $run: ${c.factor} over $alone", c.factor <= alone + minChange + 1e-9)
                assertTrue("run $run: under the floor", c.factor >= KeyframeCap.FLOOR)
            }
            check()
            repeat(random.nextInt(5)) {
                val bytes = random.nextInt(60_000)
                c.p(bytes)
                biggest = max(biggest, bytes)
                check()
            }
            if (!byKeyframe) {
                val bytes = ceiling + 1 + random.nextInt(60_000)
                c.onKeyframe(bytes)
                biggest = max(biggest, bytes)
                check()
            }
        }
    }

    @Test
    fun `a keyframe over the cap on its own is cut as deep as it asks, comes back quickly to the sustained floor and slowly from there`() {
        val c = KeyframeCap()
        assertEquals(0.45, c.onKeyframe(32_000)!!.factor, 1e-9)
        assertEquals(0.65, c.onKeyframe(5_000)!!.factor, 1e-9)
        assertEquals(KeyframeCap.SUSTAINED_FLOOR, c.onKeyframe(5_000)!!.factor, 1e-9)
        assertNull(c.onKeyframe(5_000))
        assertNull(c.onKeyframe(5_000))
        assertEquals(KeyframeCap.SUSTAINED_FLOOR + 0.05, c.onKeyframe(5_000)!!.factor, 1e-9)
    }

    @Test
    fun `the scene ends at its keyframe, so a P frame after it is cut again`() {
        val c = KeyframeCap()
        c.onKeyframe(16_189)
        c.onKeyframe(5_000)
        val before = c.factor
        assertEquals(before * 0.9 * 16_000 / 16_100, c.p(16_100)!!.factor, 1e-9)
    }

    @Test
    fun `a phone whose keyframes are always over the cap rests at the sustained floor, big P frames or not`() {
        val alone = KeyframeCap()
        repeat(20) { alone.onKeyframe(20_000) }
        assertEquals(KeyframeCap.SUSTAINED_FLOOR, alone.factor, 1e-9)

        val after = KeyframeCap() // a big P frame before each keyframe
        val before = KeyframeCap() // and one after each
        repeat(20) {
            after.p(17_000)
            after.onKeyframe(20_000)
            before.onKeyframe(20_000)
            before.p(17_000)
        }
        assertEquals(KeyframeCap.SUSTAINED_FLOOR, after.factor, 1e-9)
        assertEquals(KeyframeCap.SUSTAINED_FLOOR, before.factor, 1e-9)
        assertNull("no quick climb is left armed", before.onKeyframe(5_000))
        assertNull("after either order", after.onKeyframe(5_000))
    }

    @Test
    fun `the second keyframe over the cap in a row is cut on top of the first, down to the sustained floor`() {
        val c = KeyframeCap()
        val first = c.onKeyframe(16_200)!!.factor
        val second = c.onKeyframe(16_200)!!.factor
        assertEquals(first * 0.9 * 16_000 / 16_200, second, 1e-9)
        assertNull("a P frame after them would stop at the sustained floor, too near to ask for", c.p(17_000))
        assertEquals(second, c.factor, 0.0)
    }

    @Test
    fun `a new passing cut needs three keyframes under the cap, and short of that it stops at the sustained floor`() {
        for (calm in listOf(2, 3)) {
            val c = KeyframeCap()
            c.onKeyframe(17_000)
            repeat(calm) { c.onKeyframe(13_000) }
            val start = c.factor
            c.p(17_000)!!
            c.p(18_000)
            assertEquals("$calm", if (calm == 3) start * 0.9 * 16_000 / 18_000 else KeyframeCap.SUSTAINED_FLOOR, c.factor, 1e-9)
        }
    }

    @Test
    fun `a reconnection in the middle of a scene ends it, and the keyframe after it over the cap ends the ramp`() {
        val c = KeyframeCap()
        c.p(17_000)!!
        c.startRamp()
        c.onKeyframe(32_000)
        assertEquals("a step towards the sustained floor, not the scene's climb", 0.6, c.onKeyframe(5_000)!!.factor, 1e-9)
        assertEquals(KeyframeCap.SUSTAINED_FLOOR, c.onKeyframe(5_000)!!.factor, 1e-9)
        assertNull(c.onKeyframe(5_000))
    }

    private companion object {
        const val PROPERTY_RUNS = 4_000
    }
}
