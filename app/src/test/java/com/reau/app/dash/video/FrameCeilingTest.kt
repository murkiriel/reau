package com.reau.app.dash.video

import com.reau.app.dash.video.FrameCeiling.Verdict
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The ceiling on the biggest frame sent ([FrameCeiling]): what it holds, when it gives up and when it holds again, with a clock given by hand. */
class FrameCeilingTest {
    private val ceiling = FrameCeiling()
    private val fits = 60_000
    private val over = 60_001

    private fun asked(nowMs: Long) = ceiling.takeAsk { nowMs }

    /** A frame over the ceiling as the output takes it: dropped, and then its keyframe wanted. */
    private fun drop(atMs: Long) {
        assertEquals(Verdict.HOLD, ceiling.frame(over, atMs))
        ceiling.wantKeyframe()
    }

    /** Holds and ends well, so that what follows starts from the rest after a hold. */
    private fun holdAndEndWell(atMs: Long) {
        assertEquals(Verdict.HOLD, ceiling.frame(over, atMs))
        assertEquals(Verdict.SEND, ceiling.frame(fits, atMs + 100))
    }

    @Test
    fun `a frame of 60000 bytes goes and one of 60001 is held`() {
        assertEquals(60_000, ceiling.limitBytes)
        assertEquals(Verdict.SEND, ceiling.frame(fits, 0))
        assertEquals(Verdict.HOLD, ceiling.frame(over, 500))
    }

    @Test
    fun `two are dropped in a row, the third goes, and the ceiling rests a minute before it holds again`() {
        for (i in 1..2) assertEquals("dropped $i", Verdict.HOLD, ceiling.frame(over, i * 100L))
        assertEquals(Verdict.GIVE_UP, ceiling.frame(over, 300))
        assertEquals(Verdict.SEND, ceiling.frame(over, 500))
        assertEquals("a frame that fits does not end the rest", Verdict.SEND, ceiling.frame(fits, 600))
        assertEquals(Verdict.SEND, ceiling.frame(over, 60_299))
        assertEquals(Verdict.HOLD, ceiling.frame(over, 60_300))
    }

    @Test
    fun `a second and a half after the first dropped one the second big one goes, however much later it comes`() {
        assertEquals(Verdict.HOLD, ceiling.frame(over, 10_000))
        assertEquals("one millisecond early: dropped", Verdict.HOLD, ceiling.frame(over, 11_499))
        ceiling.reset()
        assertEquals(Verdict.HOLD, ceiling.frame(over, 20_000))
        assertEquals(Verdict.GIVE_UP, ceiling.frame(over, 21_500))
        ceiling.reset()
        assertEquals(Verdict.HOLD, ceiling.frame(over, 30_000))
        assertEquals(Verdict.GIVE_UP, ceiling.frame(over, 39_000))
    }

    @Test
    fun `a keyframe that fits ends the hold however late, and a big frame within ten seconds goes as it is`() {
        assertEquals(Verdict.HOLD, ceiling.frame(over, 0))
        assertEquals(Verdict.SEND, ceiling.frame(fits, 5_000))
        assertEquals(Verdict.SEND, ceiling.frame(over, 14_999))
        assertEquals("the one that went does not start the ten seconds over", Verdict.HOLD, ceiling.frame(over, 15_000))
    }

    @Test
    fun `no hold or give up turns it off for good`() {
        var now = 0L
        repeat(20) {
            holdAndEndWell(now)
            now += 20_000
            repeat(2) { assertEquals(Verdict.HOLD, ceiling.frame(over, now)) }
            assertEquals(Verdict.GIVE_UP, ceiling.frame(over, now))
            now += 60_000
        }
    }

    @Test
    fun `the keyframe is asked at once after each held frame and every half second while the picture is stopped`() {
        assertFalse(asked(5_000))
        drop(10_000)
        assertTrue(asked(10_000))
        assertFalse(asked(10_499))
        assertTrue(asked(10_500))
        assertFalse(asked(10_999))
        assertTrue(asked(11_000))
        drop(11_100)
        assertTrue("dropped again: asked again", asked(11_100))
        ceiling.frame(fits, 11_200)
        assertFalse(asked(90_000))
    }

    @Test
    fun `the clock is not read with nothing held`() {
        assertFalse(ceiling.takeAsk { error("no hold, no clock") })
        ceiling.frame(fits, 0)
        assertFalse(ceiling.takeAsk { error("no hold, no clock") })
    }

    @Test
    fun `a reset forgets the hold, the count, the time and both rests`() {
        drop(0)
        drop(100)
        ceiling.reset()
        assertFalse(asked(1_000))
        repeat(2) { assertEquals(Verdict.HOLD, ceiling.frame(over, 9_000)) }
        assertEquals(Verdict.GIVE_UP, ceiling.frame(over, 9_000))
        ceiling.reset()
        holdAndEndWell(9_100)
        ceiling.reset()
        assertEquals(Verdict.HOLD, ceiling.frame(over, 9_300))
    }

    @Test
    fun `the lines say size and ceiling, one a second of each kind, and nothing for a frame that goes`() {
        assertNull(ceiling.line(Verdict.SEND, 10, true, 0))
        assertEquals("frame ceiling: keyframe of 60001 B (ceiling 60000 B) dropped, a smaller keyframe asked for", ceiling.line(Verdict.HOLD, over, true, 0))
        assertNull(ceiling.line(Verdict.HOLD, over, false, 100))
        assertEquals(
            "the give up is not silenced by the holds",
            "frame ceiling: given up, P frame of 60001 B (ceiling 60000 B) goes as it is, no holding for 60 s unless the video is suspended or restarted or the encoder changes",
            ceiling.line(Verdict.GIVE_UP, over, false, 300),
        )
    }

    @Test
    fun `a held frame cuts the bitrate straight to the floor and the ramp brings it back`() {
        val cap = KeyframeCap()
        assertNull("a frame that fits changes nothing", cap.onOversizeFrame(60_000, 60_000, held = true))
        val cut = cap.onOversizeFrame(60_001, 60_000, held = true)!!
        assertEquals(KeyframeCap.FLOOR, cut.factor, 0.0)
        cap.onKeyframe(30_000)
        assertEquals("the smaller keyframe gives a step back", KeyframeCap.FLOOR + KeyframeCap.RAMP_STEP, cap.factor, 1e-9)
        cap.onKeyframe(30_000)
        assertEquals(KeyframeCap.SUSTAINED_FLOOR, cap.factor, 1e-9)
    }

    @Test
    fun `calm keyframes after a held frame climb back to what was in force`() {
        val cap = KeyframeCap()
        cap.onOversizeFrame(80_000, 60_000, held = true)
        repeat(3) { cap.onKeyframe(8_000) }
        assertEquals(1.0, cap.factor, 1e-9)
    }

    @Test
    fun `a held frame goes to the floor even under the lasting floor of frames that keep coming`() {
        val cap = KeyframeCap()
        repeat(5) { cap.onKeyframe(80_000) }
        assertEquals(KeyframeCap.SUSTAINED_FLOOR, cap.factor, 1e-9)
        assertEquals(KeyframeCap.FLOOR, cap.onOversizeFrame(80_000, 60_000, held = true)!!.factor, 0.0)
        assertNull("already there", cap.onOversizeFrame(80_000, 60_000, held = true))
    }
}
