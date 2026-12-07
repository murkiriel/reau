package com.reau.app.settings

import com.reau.app.dash.DashConfig
import com.reau.app.dash.video.KeyframeCap
import com.reau.app.data.KeystoreBackedPrefsTest
import com.reau.app.service.LiveTuning
import com.reau.app.stream.StreamGovernor
import com.reau.app.stream.VideoLoop
import com.reau.app.ui.experimentalRows
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * R86, "Vídeo mais forte" (the owner's request of 06/12/2026): an experiment of the test build only, off by default. On, profile A is 6 fps at 512 kbps (400 today) and profile B 4 fps at
 * 256 kbps (200 kbps at half of A's pace today), whatever the video pace; off, everything is as it was. The 50 kB cap of a keyframe and the contained transitions hold either way, the ride
 * log says the configuration of each stream, and a change counts at once as a new stream, the way a change of the video pace does.
 */
class StrongerVideoSettingTest {
    private val on = REauSettings(strongerVideo = true)

    @Test
    fun `it is off by default, in the settings and with nothing stored, and the rider's choice is kept in the test build`() {
        assertFalse(REauSettings().strongerVideo)
        assertFalse(SettingsStore(KeystoreBackedPrefsTest.FakePrefs()).load().strongerVideo)
        assertTrue(on.sanitized(debugBuild = true).strongerVideo)
        assertTrue(on.strongerVideoInUse(debugBuild = true))
        assertFalse(REauSettings().strongerVideoInUse(debugBuild = true))
    }

    @Test
    fun `a release never has it, whatever is stored, and reads, logs and stores it off`() {
        assertFalse(on.strongerVideoInUse(debugBuild = false))
        assertFalse(on.sanitized(debugBuild = false).strongerVideo)
        val stored = KeystoreBackedPrefsTest.FakePrefs().also { it.edit().putBoolean("stronger_video", true).apply() }
        assertTrue("a file a test build wrote says on", SettingsStore(stored).load().strongerVideo)
        assertFalse("and a release does not use it", SettingsStore(stored).load().strongerVideoInUse(debugBuild = false))
        // In a release the profiles are the ones of always, whatever the file says.
        val release = on.sanitized(debugBuild = false)
        assertEquals(listOf(4, 400_000), listOf(release.fpsCeiling, release.streamBitrateBps))
        assertEquals(VideoProfiles.of(VideoPace.ORIGINAL, stronger = false), on.videoProfiles(debugBuild = false))
        assertTrue(
            "the only source of the in-use answer is the build and the switch",
            File("src/main/java/com/reau/app/settings/REauSettings.kt").readText()
                .contains("fun strongerVideoInUse(debugBuild: Boolean = com.reau.app.BuildConfig.DEBUG): Boolean = debugBuild && strongerVideo"),
        )
    }

    @Test
    fun `the choice is stored under its own key and read back`() {
        val prefs = KeystoreBackedPrefsTest.FakePrefs()
        SettingsStore(prefs).save(on)
        assertEquals(true, prefs.map["stronger_video"])
        assertTrue(SettingsStore(prefs).load().strongerVideo)
        SettingsStore(prefs).save(REauSettings())
        assertEquals(false, prefs.map["stronger_video"])
        val older = KeystoreBackedPrefsTest.FakePrefs().also { it.edit().putInt("density", 200).apply() }
        assertFalse(SettingsStore(older).load().strongerVideo)
    }

    @Test
    fun `the numbers - off, the pace's own with 400 and 200 kbps, on, 6 fps 512 and 4 fps 256 whatever the pace`() {
        assertEquals(VideoProfiles(4, 400_000, 2, 200_000, stronger = false), VideoProfiles.of(VideoPace.ORIGINAL, stronger = false))
        assertEquals(VideoProfiles(6, 400_000, 3, 200_000, stronger = false), VideoProfiles.of(VideoPace.REAU, stronger = false))
        for (pace in VideoPace.entries) assertEquals(VideoProfiles(6, 512_000, 4, 256_000, stronger = true), VideoProfiles.of(pace, stronger = true))
        assertEquals(listOf(6, 512_000, 4, 256_000), listOf(DashConfig.STRONG_FULL_FPS, DashConfig.STRONG_FULL_BPS, DashConfig.STRONG_REDUCED_FPS, DashConfig.STRONG_REDUCED_BPS))
        assertEquals("stronger video=on A 6 fps / 512 kbps, B 4 fps / 256 kbps", VideoProfiles.of(VideoPace.ORIGINAL, true).text())
        assertEquals("stronger video=off A 6 fps / 400 kbps, B 3 fps / 200 kbps", VideoProfiles.of(VideoPace.REAU, false).text())
    }

    @Test
    fun `the settings' ceiling and bitrate follow the profile, on and off`() {
        val s = on.sanitized(debugBuild = true)
        assertEquals(listOf(6, 512_000), listOf(s.fpsCeiling, s.streamBitrateBps))
        val reau = REauSettings(strongerVideo = true, videoPace = VideoPace.REAU).sanitized(debugBuild = true)
        assertEquals(listOf(6, 512_000), listOf(reau.fpsCeiling, reau.streamBitrateBps))
        val off = REauSettings(videoPace = VideoPace.REAU).sanitized(debugBuild = true)
        assertEquals(listOf(6, 400_000), listOf(off.fpsCeiling, off.streamBitrateBps))
        assertEquals(listOf(4, 400_000), REauSettings().sanitized(debugBuild = true).let { listOf(it.fpsCeiling, it.streamBitrateBps) })
    }

    @Test
    fun `the stream is made with them - B's own pace and bitrate only with the key on, the cap of a keyframe either way`() {
        val strong = VideoLoop.Settings().withRider(on.sanitized(debugBuild = true))
        assertEquals(listOf(6, 512_000, 256_000, 4), listOf(strong.ceilingFps, strong.bitrateBps, strong.profileBBps, strong.profileBFps))
        assertTrue(strong.strongerVideo)
        assertTrue("the keyframe's regulator, and its 50 kB, stay on", strong.keyframeCap)
        val plain = VideoLoop.Settings().withRider(REauSettings().sanitized(debugBuild = true))
        assertEquals(listOf(4, 400_000, 200_000), listOf(plain.ceilingFps, plain.bitrateBps, plain.profileBBps))
        assertNull("B is the exact half of A, as always", plain.profileBFps)
        assertFalse(plain.strongerVideo)
        assertEquals(50_000, KeyframeCap.CAP_BYTES)
    }

    @Test
    fun `the governor runs B at the key's pace while it is under A's, else at half of A`() {
        val strong = StreamGovernor(6, bitrateCeilingBps = 512_000, keyframeSec = 1, profileBBitrateBps = 256_000, reducedFpsOverride = 4)
        assertEquals(512_000, strong.activeBitrateBps)
        assertEquals("profile A 6 fps / 512 kbps, B 4 fps / 256 kbps (lighter B)", strong.profilesText)
        val hot = StreamGovernor(4, bitrateCeilingBps = 512_000, keyframeSec = 1, profileBBitrateBps = 256_000, reducedFpsOverride = 4)
        assertEquals("a phone the heat held at 4 fps has B at half of it", "profile A 4 fps / 512 kbps, B 2 fps / 256 kbps (lighter B)", hot.profilesText)
        val plain = StreamGovernor(6, bitrateCeilingBps = 400_000, keyframeSec = 1, profileBBitrateBps = 200_000)
        assertEquals("profile A 6 fps / 400 kbps, B 3 fps / 200 kbps (lighter B)", plain.profilesText)
    }

    @Test
    fun `the ride log says it - the settings line, a change of it, and the line of each stream's start`() {
        assertTrue("strongerVideo=false" in SettingsInUse.line(REauSettings()))
        assertTrue("strongerVideo=true" in SettingsInUse.line(on))
        assertEquals(listOf("strongerVideo: false -> true"), REauSettings().changesTo(on))
        assertTrue("strongerVideo" in SettingsInUse.LOGGED)
        val loop = File("src/main/java/com/reau/app/stream/VideoLoop.kt").readText()
        assertTrue("stronger video=\${if (settings.strongerVideo) \"on\" else \"off\"}" in loop)
        assertTrue("\${g.profilesText}" in loop)
    }

    @Test
    fun `a change of it is a new stream at once, as the pace's is, and nothing else`() {
        val before = REauSettings().sanitized(debugBuild = true)
        val after = on.sanitized(debugBuild = true)
        assertTrue(LiveTuning.Step.NEW_STREAM in LiveTuning.steps(before, after))
        assertTrue(LiveTuning.Step.NEW_STREAM in LiveTuning.steps(after, before))
        assertEquals(setOf(LiveTuning.Step.NEW_STREAM), LiveTuning.steps(before, after))
        // Whatever the settings' own fixing does, the key alone is a change of the stream.
        assertEquals(setOf(LiveTuning.Step.NEW_STREAM), LiveTuning.steps(REauSettings(), on))
        assertTrue("the picture's size is not touched", before.frameSize == after.frameSize)
    }

    @Test
    fun `the row is in the section of the test build and not in a release's, in four languages, with its chip`() {
        assertTrue(experimentalRows(REauSettings(), {}, debugBuild = true).size >= 3)
        assertEquals(0, experimentalRows(REauSettings(), {}, debugBuild = false).size)
        val row = File("src/main/java/com/reau/app/ui/SettingsNoDashStop.kt").readText().substringAfter("internal fun StrongerVideo(").substringBefore("\n}\n")
        assertTrue(row, "R.string.stronger_video_title, R.string.stronger_video_sub, R.string.stronger_video, s.strongerVideo, \"stronger_video\", now = true" in row)
        assertTrue(row, "change(s.copy(strongerVideo = it))" in row)
        for (folder in listOf("values", "values-pt", "values-es", "values-hi")) {
            val xml = File("src/main/res/$folder/strings.xml").readText()
            for (name in listOf("stronger_video_title", "stronger_video_sub", "stronger_video")) {
                assertTrue("$folder/$name", Regex("""<string name="$name">[^<]+</string>""").containsMatchIn(xml))
            }
        }
    }
}
