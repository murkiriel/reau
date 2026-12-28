package com.reau.app.dash.video

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The regulator of the keyframe's size ([KeyframeCap], the owner's decision of 28/11/2026: 50 000 bytes): what it does to the factor of the bitrate, keyframe by keyframe. */
class KeyframeCapTest {
    // The arithmetic of the regulator is the same at any cap: these are written for one of 50 kB (the app's own is [KeyframeCap.CAP_BYTES]).
    private val cap = 50_000

    @Test
    fun `a keyframe over the cap lowers the factor in proportion, aiming a tenth under the cap`() {
        val c = KeyframeCap(capBytes = cap)
        val change = c.onKeyframe(62_500)!!
        assertEquals(0.9 * 50_000 / 62_500, change.factor, 1e-9)
        assertEquals(0.72, c.factor, 1e-9)
        assertTrue(change.overCap)
        assertEquals(62_500, change.keyframeBytes)
        assertEquals(cap, change.capBytes)
        assertEquals("the bitrate asked is the others' times it", 288_000, c.effective(400_000))
    }

    @Test
    fun `the bitrate asked is rounded to the nearest, not cut`() {
        val c = KeyframeCap(capBytes = cap)
        c.onKeyframe(73_000)
        assertEquals(0.9 * 50_000 / 73_000, c.factor, 1e-9)
        assertEquals("200 kbps x 0.6164 = 123287.67", 123_288, c.effective(200_000))
        assertEquals("400 kbps x 0.6164 = 246575.34", 246_575, c.effective(400_000))
    }

    @Test
    fun `a bigger keyframe lowers it more, and the next one over the cap lowers what is left`() {
        val c = KeyframeCap(capBytes = cap)
        c.onKeyframe(50_500)
        assertEquals(0.9 * 50_000 / 50_500, c.factor, 1e-9)
        c.onKeyframe(50_500)
        assertEquals(0.9 * 50_000 / 50_500 * (0.9 * 50_000 / 50_500), c.factor, 1e-9)
    }

    @Test
    fun `the factor never goes under the floor, and frames that stay over the cap come back up to the sustained floor`() {
        val c = KeyframeCap(capBytes = cap)
        assertEquals(0.4, c.onKeyframe(400_000)!!.factor, 1e-9)
        assertEquals(160_000, c.effective(400_000))
        assertEquals("the next one, over the cap too, already gives a step back", 0.6, c.onKeyframe(400_000)!!.factor, 1e-9)
        assertEquals(KeyframeCap.SUSTAINED_FLOOR, c.onKeyframe(400_000)!!.factor, 1e-9)
        assertNull("and there it rests", c.onKeyframe(400_000))
        assertEquals(312_500, c.effective(400_000))
    }

    @Test
    fun `a keyframe just under the cap changes nothing, and neither does one in the band between three quarters and the cap`() {
        val c = KeyframeCap(capBytes = cap)
        assertNull(c.onKeyframe(50_000))
        assertNull(c.onKeyframe(49_999))
        assertNull(c.onKeyframe(37_500))
        assertEquals(1.0, c.factor, 0.0)
        assertEquals(400_000, c.effective(400_000))
    }

    @Test
    fun `a phone whose keyframes stay under the cap never leaves 1`() {
        val c = KeyframeCap(capBytes = cap)
        for (size in listOf(12_000, 16_000, 11_500, 13_000, 15_900, 12_300)) assertNull(c.onKeyframe(size))
        assertEquals(1.0, c.factor, 0.0)
        for (bps in listOf(400_000, 300_000, 200_000)) assertEquals("the bitrate asked is the bitrate the codec gets", bps, c.effective(bps))
    }

    @Test
    fun `the factor recovers only after three calm keyframes in a row, five points at each one, up to 1`() {
        val c = KeyframeCap(capBytes = cap)
        c.onKeyframe(55_000) // 0.818
        val cut = 0.9 * 50_000 / 55_000
        assertNull(c.onKeyframe(20_000))
        assertNull(c.onKeyframe(20_000))
        assertEquals("two calm ones are not enough", cut, c.factor, 1e-9)
        assertEquals(cut + 0.05, c.onKeyframe(20_000)!!.factor, 1e-9)
        assertFalse(c.onKeyframe(20_000)!!.overCap)
        assertEquals(cut + 0.10, c.factor, 1e-9)
        c.onKeyframe(20_000)
        assertEquals(cut + 0.15, c.factor, 1e-9)
        assertEquals(1.0, c.onKeyframe(20_000)!!.factor, 0.0)
        assertNull("at 1 there is nothing left to give back", c.onKeyframe(20_000))
    }

    @Test
    fun `a keyframe that is not calm starts the count of the calm ones again`() {
        val c = KeyframeCap(capBytes = cap)
        c.onKeyframe(55_000) // 0.818
        c.onKeyframe(20_000)
        c.onKeyframe(20_000)
        assertNull("in the band: no recovery, and the count starts over", c.onKeyframe(40_000))
        assertNull(c.onKeyframe(20_000))
        assertNull(c.onKeyframe(20_000))
        assertEquals(0.9 * 50_000 / 55_000, c.factor, 1e-9)
        assertNotNull(c.onKeyframe(20_000))
    }

    @Test
    fun `an over-the-cap keyframe in the middle of a recovery starts the count again too`() {
        val c = KeyframeCap(capBytes = cap)
        c.onKeyframe(55_000) // 0.818
        repeat(3) { c.onKeyframe(20_000) } // 0.868
        val before = c.factor
        c.onKeyframe(52_000)
        assertEquals(before * 0.9 * 50_000 / 52_000, c.factor, 1e-9)
        assertNotNull("under the sustained floor: a step back at once", c.onKeyframe(20_000))
        assertNull(c.onKeyframe(20_000))
        assertNull(c.onKeyframe(20_000))
        assertNotNull(c.onKeyframe(20_000))

        val above = KeyframeCap(capBytes = cap) // a cut that stays above the sustained floor, with no step back to restart the count
        above.onKeyframe(50_500)
        repeat(2) { above.onKeyframe(20_000) }
        above.onKeyframe(50_500)
        repeat(2) { assertNull(above.onKeyframe(20_000)) }
        assertNotNull(above.onKeyframe(20_000))
    }

    @Test
    fun `a keyframe exactly at three quarters of the cap is not calm`() {
        val c = KeyframeCap(capBytes = cap)
        c.onKeyframe(55_000)
        repeat(5) { assertNull(c.onKeyframe(37_500)) }
        assertEquals(0.9 * 50_000 / 55_000, c.factor, 1e-9)
        repeat(2) { assertNull(c.onKeyframe(37_499)) }
        assertNotNull(c.onKeyframe(37_499))
    }

    @Test
    fun `the codec is not asked for a change smaller than the hysteresis, and what was held back is not lost`() {
        val c = KeyframeCap(capBytes = cap, minChange = 0.15)
        assertNull("0.89 is 11 points from 1.0: held back", c.onKeyframe(50_500))
        assertEquals("the codec still has 1.0", 1.0, c.factor, 0.0)
        assertEquals(400_000, c.effective(400_000))
        val asked = c.onKeyframe(50_500)!!
        assertEquals("the next one counts from the 0.89 it held back", 0.9 * 50_000 / 50_500 * (0.9 * 50_000 / 50_500), asked.factor, 1e-9)
        assertEquals(asked.factor, c.factor, 0.0)
    }

    @Test
    fun `reaching 1 is asked even when it is a step under the hysteresis`() {
        val c = KeyframeCap(capBytes = cap, minChange = 0.32)
        assertEquals(0.652, c.onKeyframe(69_000)!!.factor, 1e-3)
        assertEquals("back at the sustained floor, told whatever the step", KeyframeCap.SUSTAINED_FLOOR, c.onKeyframe(20_000)!!.factor, 1e-9)
        repeat(6) { assertNull("the next steps are held back", c.onKeyframe(20_000)) }
        assertEquals("the step to 1.0 is told whatever its size", 1.0, c.onKeyframe(20_000)!!.factor, 0.0)
    }

    @Test
    fun `reaching the floor is asked even when it is a step under the hysteresis`() {
        val c = KeyframeCap(capBytes = cap, minChange = 0.65)
        assertEquals("0.4 is 60 points from 1.0, and it is the floor: asked", 0.4, c.onKeyframe(400_000)!!.factor, 1e-9)
        val d = KeyframeCap(capBytes = cap, minChange = 0.65)
        assertNull("0.45 is 55 points from 1.0: held back", d.onKeyframe(100_000))
    }

    @Test
    fun `off, the factor is always 1 and nothing is ever asked`() {
        val c = KeyframeCap(enabled = false)
        assertFalse(c.enabled)
        assertNull(c.onKeyframe(200_000))
        assertNull(c.onKeyframe(50_001))
        assertEquals(1.0, c.factor, 0.0)
        assertEquals(400_000, c.effective(400_000))
        assertEquals(333_333, c.effective(333_333))
    }

    @Test
    fun `a keyframe with no bytes is ignored`() {
        val c = KeyframeCap(capBytes = cap)
        c.onKeyframe(62_500) // 0.72
        repeat(5) { assertNull(c.onKeyframe(0)) }
        repeat(5) { assertNull(c.onKeyframe(-5)) }
        assertEquals("zero bytes are no calm keyframes: nothing is given back", 0.72, c.factor, 1e-9)
    }

    @Test
    fun `the others' changes of bitrate compose with the factor, whenever they come`() {
        val c = KeyframeCap(capBytes = cap)
        assertEquals(400_000, c.effective(400_000))
        c.onKeyframe(55_000) // 0.818
        assertEquals("the profile goes from 400 to 300 kbps while the cap holds 0.818", 245_455, c.effective(300_000))
        assertEquals(163_636, c.effective(200_000))
        repeat(4) { c.onKeyframe(20_000) } // 3 calm then one more step of 5 points: 0.918
        assertEquals(0.9 * 50_000 / 55_000 + 0.1, c.factor, 1e-9)
        assertEquals(275_455, c.effective(300_000))
    }

    @Test
    fun `the cap counts the bytes that go to the dash, the parameter sets in front of the keyframe`() {
        val idr = byteArrayOf(0, 0, 0, 1, 0x65, 1, 2, 3)
        assertEquals("the keyframe's buffer and the SPS/PPS the processor puts before it", 8 + 25, KeyframeCap.sentBytes(idr, 25))
        val withParameterSets = byteArrayOf(0, 0, 0, 1, 0x67, 1, 2, 3)
        assertEquals("an encoder that prepends its own parameter sets already counts them", 8, KeyframeCap.sentBytes(withParameterSets, 25))
        val threeByteStart = byteArrayOf(0, 0, 1, 0x68, 9, 9)
        assertEquals(6, KeyframeCap.sentBytes(threeByteStart, 25))
        assertEquals("nothing known of the parameter sets yet", 8, KeyframeCap.sentBytes(idr, 0))
    }

    @Test
    fun `the log says the keyframe, the cap, the bitrate asked and the factor, and what the line of the stream carries`() {
        val c = KeyframeCap(capBytes = cap)
        val over = c.onKeyframe(55_000)!!
        assertEquals("keyframe cap: IDR of 55000 B over the 50000 B cap -> bitrate 327 kbps (idrcap=0.82)", KeyframeCap.changeLine(over, c.effective(400_000)))
        assertEquals("idrcap=0.82", c.text())
        repeat(2) { c.onKeyframe(20_000) }
        val back = c.onKeyframe(20_000)!!
        assertEquals("keyframe cap: IDR of 20000 B, calm, giving the bitrate back -> bitrate 347 kbps (idrcap=0.87)", KeyframeCap.changeLine(back, c.effective(400_000)))
    }

    @Test
    fun `the cap is 16 kB, the floor 40 percent`() {
        assertEquals(16_000, KeyframeCap.CAP_BYTES)
        assertEquals(0.4, KeyframeCap.FLOOR, 0.0)
        assertEquals(0.9, KeyframeCap.OVERSHOOT_AIM, 0.0)
        assertEquals(0.75, KeyframeCap.CALM_RATIO, 0.0)
        assertEquals(3, KeyframeCap.CALM_KEYFRAMES)
        assertEquals(0.05, KeyframeCap.RECOVER_STEP, 0.0)
        assertEquals(0.03, KeyframeCap.MIN_CHANGE, 0.0)
    }
}
