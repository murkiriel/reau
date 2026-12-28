package com.reau.app.dash.video

import com.reau.app.dash.DashConfig
import java.util.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The cap never leaves the video, for more than a passing cut, under the bitrate of the published 0.5.0 (the owner's decision of 28/12/2026): 400 kbps in profile A, 200 in profile B
 * ([KeyframeCap.SUSTAINED_FLOOR]). The app's own cap and ceiling, 16 kB.
 */
class KeyframeCapSustainedTest {
    private val floor = KeyframeCap.SUSTAINED_FLOOR
    private val a = DashConfig.STRONG_FULL_BPS
    private val b = DashConfig.STRONG_REDUCED_BPS

    private fun KeyframeCap.p(bytes: Int) = onOversizeFrame(bytes, BigFrames.CEILING_BYTES)

    @Test
    fun `the sustained floor is the published bitrate, 400 kbps of A's 512 and 200 of B's 256`() {
        assertEquals(400_000.0 / 512_000, floor, 0.0)
        val c = KeyframeCap()
        repeat(10) { c.onKeyframe(23_000) }
        assertEquals(400_000, c.effective(a))
        assertEquals(200_000, c.effective(b))
        assertEquals("the profile changes and comes back", 400_000, c.effective(a))
    }

    @Test
    fun `a phone whose keyframes are all over the cap is at the published bitrate three keyframes after the stream starts`() {
        val c = KeyframeCap()
        c.startRamp()
        val factors = (1..30).map {
            c.onKeyframe(23_000)
            c.factor
        }
        assertEquals(KeyframeCap.FLOOR, factors.first(), 1e-9)
        assertTrue(factors.toString(), factors.drop(2).all { it == floor })
    }

    @Test
    fun `a change of scene every second does not hold the factor under the sustained floor`() {
        for (keyframe in listOf(9_000, 14_000, 30_000)) {
            val c = KeyframeCap()
            val factors = (1..30).map {
                c.p(40_000)
                c.onKeyframe(keyframe)
                c.factor
            }
            assertTrue("$keyframe: $factors", factors.drop(5).all { it >= floor })
        }
    }

    @Test
    fun `from a passing cut to the sustained floor no calm keyframe is needed`() {
        val c = KeyframeCap()
        assertEquals(KeyframeCap.FLOOR, c.onKeyframe(96_589)!!.factor, 1e-9)
        assertEquals(0.6, c.onKeyframe(14_000)!!.factor, 1e-9)
        assertEquals(floor, c.onKeyframe(14_000)!!.factor, 1e-9)
        assertNull(c.onKeyframe(14_000))
    }

    @Test
    fun `a P frame in the climb neither raises the factor nor cuts it again`() {
        val c = KeyframeCap()
        c.onKeyframe(96_589)
        c.onKeyframe(14_000) // 0.6
        c.onKeyframe(14_000) // the sustained floor
        c.onKeyframe(20_000)
        assertNull("at the floor already", c.p(55_000))
        assertEquals(floor, c.factor, 1e-9)
    }

    @Test
    fun `a cut that is not passing, in the middle of the climb, does not raise the factor`() {
        val c = KeyframeCap()
        c.onKeyframe(96_589)
        c.onKeyframe(14_000) // 0.6
        assertNull(c.p(55_000))
        assertEquals(0.6, c.factor, 1e-9)
    }

    @Test
    fun `the keyframe that closes a repeated change of scene gives its step back`() {
        val c = KeyframeCap()
        c.p(96_589)
        c.onKeyframe(9_000) // 0.6, three keyframes under the cap: the next big P frame opens a scene, but too soon for a passing cut
        assertNull(c.p(40_000))
        assertEquals(floor, c.onKeyframe(30_000)!!.factor, 1e-9)
    }

    @Test
    fun `a P frame before three keyframes under the cap opens no scene`() {
        val c = KeyframeCap(minChange = 0.0)
        c.onKeyframe(16_100)
        repeat(2) { c.onKeyframe(13_000) }
        c.p(16_100)
        c.p(16_200)
        assertEquals("on top of the first, not sized against the factor before it", floor, c.factor, 1e-9)
    }

    @Test
    fun `the step back to the sustained floor is asked even when it is under the hysteresis`() {
        val c = KeyframeCap()
        c.onKeyframe(19_000) // 0.758
        assertEquals(floor, c.onKeyframe(19_000)!!.factor, 1e-9)
    }

    @Test
    fun `whatever comes, four keyframes with no frame over the limit, or four over it, end at the sustained floor or above`() {
        val random = Random(28_122_026L)
        repeat(4_000) { run ->
            val c = KeyframeCap()
            repeat(random.nextInt(20)) {
                when (random.nextInt(4)) {
                    0 -> c.startRamp()
                    1 -> c.p(random.nextInt(60_000))
                    else -> c.onKeyframe(1 + random.nextInt(60_000))
                }
            }
            val over = random.nextBoolean()
            repeat(4) { c.onKeyframe(if (over) 16_001 + random.nextInt(60_000) else 1 + random.nextInt(16_000)) }
            assertTrue("run $run over=$over: ${c.factor}", c.factor >= floor)
        }
    }
}
