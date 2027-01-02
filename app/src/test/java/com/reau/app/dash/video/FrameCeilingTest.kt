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
            "frame ceiling: given up, P frame of 60001 B (ceiling 60000 B) goes as it is, no holding of frames up to 65000 B for 60 s unless the video is suspended or restarted or the encoder changes",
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

    /** The sizes of a ride with the map still: the codec took three requests to come down. */
    @Test
    fun `the keyframes of a still map that went out before are held now, and the first that fits the second ceiling goes`() {
        assertEquals(Verdict.SEND, ceiling.frame(48_198, 0))
        assertEquals(Verdict.HOLD, ceiling.frame(62_389, 800))
        assertEquals(Verdict.HOLD, ceiling.frame(70_755, 1_100))
        for ((i, bytes) in listOf(70_755, 69_965, 70_875, 92_412).withIndex()) assertEquals("$bytes", Verdict.HOLD, ceiling.frame(bytes, 1_300 + i * 1_000L))
        assertEquals("between the two ceilings, the turn being over: it goes", Verdict.GIVE_UP, ceiling.frame(62_000, 4_800))
        // The rest of a minute: nothing up to the second ceiling is held, what is over it still is.
        assertEquals(Verdict.SEND, ceiling.frame(62_000, 6_000))
        assertEquals(Verdict.HOLD, ceiling.frame(102_270, 7_000))
        assertEquals(Verdict.HOLD, ceiling.frame(102_908, 8_000))
        assertEquals(Verdict.SEND, ceiling.frame(9_024, 9_000))
        assertEquals("the ten seconds after a hold: still not over the second one", Verdict.HOLD, ceiling.frame(85_711, 11_000))
    }

    /** A ride at half the pace: a still screen, keyframes of 8 kB, and one of 95 kB on its own inside the rest after a give up. */
    @Test
    fun `one huge keyframe on its own during the rest is held, and the small one after it goes`() {
        repeat(2) { assertEquals(Verdict.HOLD, ceiling.frame(70_000, it * 1_000L)) }
        assertEquals(Verdict.GIVE_UP, ceiling.frame(62_000, 2_000))
        assertEquals(Verdict.HOLD, ceiling.frame(95_332, 26_000))
        assertEquals(Verdict.SEND, ceiling.frame(8_698, 26_800))
        assertEquals(Verdict.HOLD, ceiling.frame(99_117, 85_000))
        assertEquals(Verdict.SEND, ceiling.frame(8_439, 85_800))
    }

    /** The same ride as the still screen gives way to a moving map, the codec slow to come down. */
    @Test
    fun `a moving map with a slow codec lets one out after five seconds and resumes at the first keyframe under the second ceiling`() {
        val sizes = listOf(66_321 to 0L, 70_361 to 1_000L, 88_247 to 2_300L, 88_274 to 3_300L, 92_581 to 6_000L, 73_202 to 10_100L, 64_760 to 13_100L)
        val verdicts = sizes.map { (bytes, at) -> ceiling.frame(bytes, at) }
        val hold = Verdict.HOLD
        assertEquals(listOf(hold, hold, hold, hold, Verdict.GIVE_UP, hold, Verdict.GIVE_UP), verdicts)
    }

    @Test
    fun `the second ceiling is 65000 bytes, and a codec that never gets under it lets one out every five seconds`() {
        assertEquals(Verdict.HOLD, ceiling.frame(70_000, 0))
        assertEquals(Verdict.HOLD, ceiling.frame(65_001, 100))
        assertEquals(Verdict.HOLD, ceiling.frame(65_001, 4_999))
        assertEquals(Verdict.GIVE_UP, ceiling.frame(65_001, 5_000))
        assertEquals("and holds again at once", Verdict.HOLD, ceiling.frame(65_001, 6_000))
        assertEquals(Verdict.HOLD, ceiling.frame(70_000, 10_999))
        assertEquals(Verdict.GIVE_UP, ceiling.frame(70_000, 11_000))
        assertEquals("65000 is not over it: the rest lets it go", Verdict.SEND, ceiling.frame(65_000, 12_000))
    }

    @Test
    fun `in a long stop the keyframe is asked for every half second and not at each frame dropped`() {
        fun dropHard(atMs: Long) {
            assertEquals(Verdict.HOLD, ceiling.frame(70_000, atMs))
            ceiling.wantKeyframe()
        }
        repeat(2) { dropHard(it * 100L) }
        assertTrue(asked(100))
        dropHard(200)
        assertFalse(asked(200))
        assertFalse(asked(599))
        assertTrue(asked(600))
    }

    @Test
    fun `frames far over the ceiling held in a row are counted, and one under the second ceiling or a fit starts over`() {
        assertEquals(0, ceiling.hardHeld)
        ceiling.frame(70_000, 0)
        assertEquals(1, ceiling.hardHeld)
        ceiling.frame(70_000, 500)
        assertEquals(2, ceiling.hardHeld)
        ceiling.frame(8_000, 1_000)
        assertEquals(0, ceiling.hardHeld)
        ceiling.frame(70_000, 20_000)
        ceiling.frame(62_000, 20_500)
        assertEquals("not in a row", 0, ceiling.hardHeld)
        ceiling.reset()
        ceiling.frame(70_000, 30_000)
        ceiling.reset()
        assertEquals(0, ceiling.hardHeld)
    }

    @Test
    fun `only a software encoder is built anew, with two held, and every twenty seconds at most`() {
        assertTrue(FrameCeiling.restartDue(2, software = true, nowMs = 5, lastMs = null))
        assertFalse(FrameCeiling.restartDue(1, software = true, nowMs = 5, lastMs = null))
        assertFalse(FrameCeiling.restartDue(2, software = false, nowMs = 5, lastMs = null))
        assertFalse(FrameCeiling.restartDue(9, software = true, nowMs = 20_004, lastMs = 5))
        assertTrue(FrameCeiling.restartDue(2, software = true, nowMs = 20_005, lastMs = 5))
    }

    @Test
    fun `an encoder that takes the place of one that runs tries that one's codec and nothing else, not even the system's pick`() {
        assertEquals(listOf<String?>("sw"), EncoderOrder.tries(listOf("chip", "sw", "other"), only = "sw"))
        assertEquals("nor when the list does not have it", listOf<String?>("gone"), EncoderOrder.tries(listOf("chip"), only = "gone"))
        val any = EncoderOrder.tries(listOf("chip", "sw"), only = null)
        assertEquals("any other: the whole order, and the system's pick last", listOf("chip", "sw", null), any)
    }

    /** With nothing over the ceiling the two regulators decide what they decided before: every frame goes and nothing is asked or restarted. */
    @Test
    fun `a stream that never passes 60000 bytes is not touched`() {
        val random = java.util.Random(7)
        var now = 0L
        repeat(2_000) {
            val bytes = if (it % 97 == 0) 60_000 else 1 + random.nextInt(60_000)
            now += 250
            assertEquals(Verdict.SEND, ceiling.frame(bytes, now))
            assertNull(ceiling.line(Verdict.SEND, bytes, true, now))
            assertFalse(ceiling.takeAsk { error("no hold, no clock") })
            assertFalse(FrameCeiling.restartDue(ceiling.hardHeld, software = true, nowMs = now, lastMs = null))
        }
    }
}
