package com.reau.app.stream

import com.reau.app.dash.DashTrial
import com.reau.app.dash.video.BigFrames
import com.reau.app.dash.video.KeyframeCap
import com.reau.app.data.KeystoreBackedPrefsTest
import com.reau.app.settings.SettingsStore
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The keyframe's cap is 16 kB in every build, with no switch (25/12/2026), and the big frame's ceiling is that same number (26/12/2026). */
class NativeKeyframeCapTest {
    @Test
    fun `the cap is 16 kB and the big frame's ceiling is the same`() {
        assertEquals(16_000, KeyframeCap.CAP_BYTES)
        assertEquals(16_000, KeyframeCap().capBytes)
        assertEquals(16_000, BigFrames.CEILING_BYTES)
        val cap = KeyframeCap()
        repeat(20) { assertNull(cap.onKeyframe(14_000)) }
        assertEquals(400_000, cap.effective(400_000))
    }

    @Test
    fun `a picture over 16 kB lowers the bitrate asked, a tenth under what would fit`() {
        val cap = KeyframeCap()
        val change = checkNotNull(cap.onKeyframe(20_000))
        assertEquals(0.72, change.factor, 0.001)
        assertEquals(288_000, cap.effective(400_000))
    }

    @Test
    fun `a picture the codec cannot bring under the cap leaves the factor at the sustained floor, 400 kbps of 512`() {
        val cap = KeyframeCap()
        val changes = (1..60).mapNotNull { cap.onKeyframe(55_000)?.factor }
        assertEquals("one passing cut, two steps back and no more", listOf(KeyframeCap.FLOOR, 0.6, KeyframeCap.SUSTAINED_FLOOR), changes.map { Math.round(it * 100_000) / 100_000.0 })
        assertEquals(400_000, cap.effective(512_000))
        // Between three quarters of the cap and the cap it holds; only calm pictures give the bitrate back.
        repeat(10) { assertNull(cap.onKeyframe(14_000)) }
        repeat(2) { assertNull(cap.onKeyframe(9_000)) }
        assertNotNull(cap.onKeyframe(9_000))
        assertEquals(KeyframeCap.SUSTAINED_FLOOR + KeyframeCap.RECOVER_STEP, cap.factor, 0.001)
    }

    @Test
    fun `the log counts the full pictures over the cap in use and over 30 kB, a line a minute and one for the whole video`() {
        val tally = FullPictureTally()
        assertNull(tally.total())
        assertNull(tally.add(10_000, 1_000))
        assertNull(tally.add(20_000, 30_000))
        assertEquals("full pictures of the last 60 s: n=3 bytes min=10000 avg=21666 max=35000, over 16000 B: 2, over 30000 B: 1", tally.add(35_000, 61_000))
        assertNull("a new minute begins", tally.add(12_000, 62_000))
        assertEquals("full pictures of the last 60 s: n=2 bytes min=12000 avg=12000 max=12000, over 16000 B: 0, over 30000 B: 0", tally.add(12_000, 121_000))
        assertEquals("full pictures of the whole video: n=5 bytes min=10000 avg=17800 max=35000, over 16000 B: 2, over 30000 B: 1", tally.total())
    }

    @Test
    fun `the trial's switch is gone and what was stored for it is ignored`() {
        assertFalse(DashTrial.entries.any { it.key == "trial_light_keyframes" })
        assertEquals(9, DashTrial.entries.size)
        val stored = KeystoreBackedPrefsTest.FakePrefs().also { it.edit().putBoolean("trial_light_keyframes", true).putBoolean("trial_video_numbers", true).apply() }
        assertEquals(setOf(DashTrial.VIDEO_NUMBERS, DashTrial.PICTURE_SOONER), SettingsStore(stored, debugBuild = true).load().dashTrials.on)
    }

    @Test
    fun `the loop counts the pictures`() {
        val loop = File("src/main/java/com/reau/app/stream/VideoLoop.kt").readText()
        assertTrue("fullPictures.add(bytes, SystemClock.elapsedRealtime())" in loop)
        assertTrue("fullPictures.total()" in loop)
    }
}
