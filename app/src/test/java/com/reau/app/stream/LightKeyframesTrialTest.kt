package com.reau.app.stream

import com.reau.app.dash.DashTrial
import com.reau.app.dash.DashTrials
import com.reau.app.dash.NoTimeTrial
import com.reau.app.dash.video.KeyframeCap
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** [DashTrial.LIGHT_KEYFRAMES]: the regulator of the keyframe's size at 16 kB; off, the cap of always. */
class LightKeyframesTrialTest {
    @After
    fun off() = DashTrials.apply(emptySet(), NoTimeTrial.AS_NOW, debugBuild = true)

    private fun light() = KeyframeCap(true, KeyframeCap.LIGHT_CAP_BYTES)

    @Test
    fun `off, a stream keeps the cap of always and a picture under it changes nothing`() {
        assertFalse(VideoTrials.now().lightKeyframes)
        val usual = KeyframeCap(true)
        assertEquals(50_000, usual.capBytes)
        repeat(20) { assertNull(usual.onKeyframe(20_000)) }
        assertEquals(400_000, usual.effective(400_000))
    }

    @Test
    fun `on, a picture over 16 kB lowers the bitrate asked, a tenth under what would fit`() {
        DashTrials.apply(setOf(DashTrial.LIGHT_KEYFRAMES), NoTimeTrial.AS_NOW, debugBuild = true)
        assertTrue(VideoTrials.now().lightKeyframes)
        val cap = light()
        assertEquals(16_000, cap.capBytes)
        val change = checkNotNull(cap.onKeyframe(20_000))
        assertEquals(0.72, change.factor, 0.001)
        assertEquals(288_000, cap.effective(400_000))
    }

    @Test
    fun `a picture the codec cannot bring under the cap leaves the factor at the floor, asked of the codec once`() {
        val cap = light()
        val changes = (1..60).mapNotNull { cap.onKeyframe(55_000) }
        assertEquals("one change and no more, however long it goes on", 1, changes.size)
        assertEquals(KeyframeCap.FLOOR, cap.factor, 0.0)
        assertEquals(160_000, cap.effective(400_000))
        // Between three quarters of the cap and the cap it holds; only calm pictures give the bitrate back.
        repeat(10) { assertNull(cap.onKeyframe(14_000)) }
        repeat(2) { assertNull(cap.onKeyframe(9_000)) }
        assertNotNull(cap.onKeyframe(9_000))
        assertEquals(KeyframeCap.FLOOR + KeyframeCap.RECOVER_STEP, cap.factor, 0.001)
    }

    @Test
    fun `the log gets a line of the full pictures a minute and one for the whole video`() {
        val tally = FullPictureTally()
        assertNull(tally.total())
        assertNull(tally.add(10_000, 1_000))
        assertNull(tally.add(20_000, 30_000))
        assertEquals("full pictures of the last 60 s: n=3 bytes min=10000 avg=28000 max=54000, over 16000 B: 2, over 50000 B: 1", tally.add(54_000, 61_000))
        assertNull("a new minute begins", tally.add(12_000, 62_000))
        assertEquals("full pictures of the last 60 s: n=2 bytes min=12000 avg=12000 max=12000, over 16000 B: 0, over 50000 B: 0", tally.add(12_000, 121_000))
        assertEquals("full pictures of the whole video: n=5 bytes min=10000 avg=21600 max=54000, over 16000 B: 2, over 50000 B: 1", tally.total())
    }

    @Test
    fun `the loop takes the lower cap only with the switch on, and counts the pictures`() {
        val loop = File("src/main/java/com/reau/app/stream/VideoLoop.kt").readText()
        assertTrue("if (trials.lightKeyframes) keyframeCap = KeyframeCap(settings.keyframeCap, KeyframeCap.LIGHT_CAP_BYTES)" in loop)
        assertTrue("fullPictures.add(bytes, SystemClock.elapsedRealtime())" in loop)
        assertTrue("fullPictures.total()" in loop)
    }
}
