package com.reau.app.settings

import com.reau.app.dash.DashConfig
import com.reau.app.dash.video.KeyframeCap
import com.reau.app.data.KeystoreBackedPrefsTest
import com.reau.app.stream.RaisedLimits
import com.reau.app.stream.StreamGovernor
import com.reau.app.stream.VideoLoop
import com.reau.app.ui.advancedRows
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The bitrates of the two profiles are fixed in every build (the owner's decision of 26/12/2026; they were the switch "Vídeo mais forte", R86): profile A 512 kbps and profile B 256 kbps in both video paces, whose frames a
 * second stay the pace's own (REau 6 and 4, Original 4 and 2). Whatever an older build stored for the switch is never read, and the next save removes it. The dash's raised limits are as they were.
 */
class FixedBitratesTest {
    private val oldKeys = listOf("stronger_video_default_on", "stronger_video")

    private fun prefs(vararg stored: Pair<String, Boolean>) = KeystoreBackedPrefsTest.FakePrefs().also { p -> stored.forEach { (k, v) -> p.edit().putBoolean(k, v).apply() } }

    @Test
    fun `the numbers - 512 and 256 kbps in either pace, at the pace's own frames a second`() {
        assertEquals(VideoProfiles(4, 512_000, 2, 256_000), VideoProfiles.of(VideoPace.ORIGINAL))
        assertEquals(VideoProfiles(6, 512_000, 4, 256_000), VideoProfiles.of(VideoPace.REAU))
        assertEquals(listOf(512_000, 256_000), listOf(DashConfig.STRONG_FULL_BPS, DashConfig.STRONG_REDUCED_BPS))
        assertEquals(listOf(528, 304, 1, 16_000), listOf(DashConfig.VIDEO_FRAME.width, DashConfig.VIDEO_FRAME.height, DashConfig.PROFILE_KEYFRAME_SEC, KeyframeCap.CAP_BYTES))
    }

    @Test
    fun `the stream of every build is made with them`() {
        for (debug in listOf(false, true)) {
            for (pace in VideoPace.entries) {
                val s = REauSettings(videoPace = pace).sanitized(debugBuild = debug)
                assertEquals(listOf(pace.fullFps, 512_000), listOf(s.fpsCeiling, s.streamBitrateBps))
                val stream = VideoLoop.Settings().withRider(s)
                assertEquals(listOf(pace.fullFps, 512_000, 256_000, pace.reducedFps), listOf(stream.ceilingFps, stream.bitrateBps, stream.profileBBps, stream.profileBFps))
                assertTrue("the keyframe's regulator, and its cap, stay on", stream.keyframeCap)
            }
        }
    }

    @Test
    fun `whoever had the switch off, under either key, gets 512 and 256, and the next save removes both keys`() {
        for (debug in listOf(false, true)) {
            for (stored in listOf(prefs("stronger_video_default_on" to false), prefs("stronger_video" to false), prefs("stronger_video_default_on" to false, "stronger_video" to false))) {
                stored.edit().putInt("density", 200).apply()
                val store = SettingsStore(stored, debugBuild = debug)
                val loaded = store.load()
                assertEquals(listOf(512_000, 256_000), listOf(loaded.streamBitrateBps, loaded.videoProfiles().reducedBps))
                assertEquals("the rest stays", 200, loaded.density)
                assertEquals("what was stored for the switch says nothing", SettingsStore(prefs().also { it.edit().putInt("density", 200).apply() }, debugBuild = debug).load(), loaded)
                store.save(loaded)
                for (key in oldKeys) assertFalse("$key is still stored", stored.map.containsKey(key))
                store.save(REauSettings())
                for (key in oldKeys) assertFalse("$key written again", stored.map.containsKey(key))
            }
        }
    }

    @Test
    fun `with the dash's limits raised the stream is the raised one, as before`() {
        val s = REauSettings(raisedLimits = true).sanitized(debugBuild = true)
        val stream = VideoLoop.Settings().withRider(s)
        assertEquals(listOf(12, 1_024_000, 1_024_000, 12), listOf(stream.ceilingFps, stream.bitrateBps, stream.profileBBps, stream.profileBFps))
        assertEquals(listOf(12, 1_024_000), listOf(RaisedLimits.FPS, RaisedLimits.STREAM_BPS))
    }

    @Test
    fun `the governor runs B at the video pace's own while it is under A's, else at half of A`() {
        val reau = StreamGovernor(6, bitrateCeilingBps = 512_000, keyframeSec = 1, profileBBitrateBps = 256_000, reducedFpsOverride = 4)
        assertEquals(512_000, reau.activeBitrateBps)
        assertEquals("profile A 6 fps / 512 kbps, B 4 fps / 256 kbps (lighter B)", reau.profilesText)
        val hot = StreamGovernor(4, bitrateCeilingBps = 512_000, keyframeSec = 1, profileBBitrateBps = 256_000, reducedFpsOverride = 4)
        assertEquals("a phone the heat held at 4 fps has B at half of it", "profile A 4 fps / 512 kbps, B 2 fps / 256 kbps (lighter B)", hot.profilesText)
        val plain = StreamGovernor(6, bitrateCeilingBps = 512_000, keyframeSec = 1, profileBBitrateBps = 256_000)
        assertEquals("with no pace of B's own (the plain governor of the tests) B is the half", "profile A 6 fps / 512 kbps, B 3 fps / 256 kbps (lighter B)", plain.profilesText)
    }

    @Test
    fun `there is no row, no field, no in-use answer and no text of the switch, in the release or in the Dev build`() {
        for (debug in listOf(false, true)) {
            assertFalse("stronger_video" in advancedRows(REauSettings(), {}, debugBuild = debug).map { it.tag })
            assertFalse("stronger_video" in Advanced.shown(debug))
        }
        assertFalse(REauSettings::class.java.declaredFields.any { "stronger" in it.name.lowercase() })
        assertFalse(REauSettings::class.java.declaredMethods.any { "stronger" in it.name.lowercase() })
        assertFalse("stronger" in SettingsInUse.line(REauSettings()).lowercase())
        for (folder in listOf("values", "values-pt", "values-es", "values-hi", "values-it", "values-th", "values-de", "values-fr", "values-in", "values-ko")) {
            val xml = File("src/main/res/$folder/strings.xml").readText()
            assertFalse("$folder still has a text of the switch", "name=\"stronger_video" in xml)
        }
        assertFalse("stronger video=" in File("src/main/java/com/reau/app/stream/VideoLoop.kt").readText())
    }
}
