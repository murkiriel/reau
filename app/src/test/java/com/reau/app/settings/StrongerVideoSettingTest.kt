package com.reau.app.settings

import com.reau.app.dash.DashConfig
import com.reau.app.dash.video.KeyframeCap
import com.reau.app.data.KeystoreBackedPrefsTest
import com.reau.app.service.LiveTuning
import com.reau.app.stream.StreamGovernor
import com.reau.app.stream.VideoLoop
import com.reau.app.ui.advancedRows
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * R86, "Vídeo mais forte" (the owner's request of 06/12/2026): in the group "Avançado" of every build since 18/12/2026, the rider's choice, on by default in every build since 25/12/2026. Since 16/12/2026 it is a bitrate alone: on, profile A is 512 kbps (400 off) and profile B
 * 256 kbps (200 off), in both video paces, and the frames a second are always the pace's own (REau 6 and 4, Original 4 and 2); off, everything is as it was. The 50 kB cap of a keyframe and the contained
 * transitions hold either way, the ride log says the configuration of each stream, and a change counts at once as a new stream, the way a change of the video pace does.
 */
class StrongerVideoSettingTest {
    private val on = REauSettings(strongerVideo = true)

    @Test
    fun `it starts on in every build - a new install, and nothing of the build's`() {
        assertTrue(REauSettings().strongerVideo)
        for (debug in listOf(false, true)) {
            assertTrue(REauSettings.defaultsOf(debug).strongerVideo)
            val fresh = SettingsStore(KeystoreBackedPrefsTest.FakePrefs(), debugBuild = debug).load()
            assertTrue(fresh.strongerVideo)
            assertEquals(512_000, fresh.streamBitrateBps)
            assertTrue(on.sanitized(debugBuild = debug).strongerVideo)
            assertFalse(REauSettings(strongerVideo = false).sanitized(debugBuild = debug).strongerVideo)
        }
        assertTrue(on.strongerVideoInUse())
        assertFalse(REauSettings(strongerVideo = false).strongerVideoInUse())
    }

    @Test
    fun `whoever updates with the old key saved off gets it on - the old key is never read and the next save removes it`() {
        for (debug in listOf(false, true)) {
            val updated = KeystoreBackedPrefsTest.FakePrefs().also { it.edit().putBoolean("stronger_video", false).putInt("density", 200).apply() }
            val store = SettingsStore(updated, debugBuild = debug)
            val loaded = store.load()
            assertTrue(loaded.strongerVideo)
            assertEquals(listOf(512_000, 256_000), listOf(loaded.streamBitrateBps, loaded.videoProfiles().reducedBps))
            store.save(loaded)
            assertFalse(updated.map.containsKey("stronger_video"))
            assertEquals(true, updated.map["stronger_video_default_on"])
        }
    }

    @Test
    fun `turned off after that, it stays off`() {
        for (debug in listOf(false, true)) {
            val prefs = KeystoreBackedPrefsTest.FakePrefs().also { it.edit().putBoolean("stronger_video", false).apply() }
            val store = SettingsStore(prefs, debugBuild = debug)
            store.save(store.load().copy(strongerVideo = false))
            val again = SettingsStore(prefs, debugBuild = debug)
            assertFalse(again.load().strongerVideo)
            again.save(again.load())
            assertFalse(SettingsStore(prefs, debugBuild = debug).load().strongerVideo)
            assertEquals(400_000, again.load().streamBitrateBps)
        }
    }

    @Test
    fun `a release follows the rider's choice, and off the video is exactly the one of always - the governor's and the encoder's numbers are the 0-4-1 ones`() {
        // The key stored on is used in every build ...
        val stored = KeystoreBackedPrefsTest.FakePrefs().also { it.edit().putBoolean("stronger_video_default_on", true).apply() }
        assertTrue(SettingsStore(stored).load().strongerVideoInUse())
        assertEquals(listOf(4, 512_000), on.sanitized(debugBuild = false).let { listOf(it.fpsCeiling, it.streamBitrateBps) })
        // ... and off, in either build and either pace, the profiles, the settings' ceiling and bitrate, the stream's settings and the governor are the ones a release always had.
        val off = REauSettings.defaultsOf(debugBuild = false).copy(strongerVideo = false)
        for (debug in listOf(false, true)) {
            val clean = off.sanitized(debugBuild = debug)
            assertEquals(listOf(4, 400_000), listOf(clean.fpsCeiling, clean.streamBitrateBps))
            assertEquals(listOf(6, 400_000), off.copy(videoPace = VideoPace.REAU).sanitized(debugBuild = debug).let { listOf(it.fpsCeiling, it.streamBitrateBps) })
        }
        assertEquals(VideoProfiles(4, 400_000, 2, 200_000, stronger = false), off.videoProfiles())
        assertEquals(VideoProfiles(6, 400_000, 4, 200_000, stronger = false), off.copy(videoPace = VideoPace.REAU).videoProfiles())
        val stream = VideoLoop.Settings().withRider(off.sanitized(debugBuild = false))
        assertEquals(listOf(4, 400_000, 200_000, 2), listOf(stream.ceilingFps, stream.bitrateBps, stream.profileBBps, stream.profileBFps))
        assertFalse(stream.strongerVideo)
        assertFalse("with both off the stream has no containment either", stream.containBigFrames)
        assertEquals("and nothing else of the stream differs from the plain one", VideoLoop.Settings().withRider(off.sanitized(debugBuild = false)), VideoLoop.Settings().withRider(off.sanitized(debugBuild = true)))
        val governor = StreamGovernor(stream.ceilingFps, bitrateCeilingBps = stream.bitrateBps, keyframeSec = 1, profileBBitrateBps = stream.profileBBps, reducedFpsOverride = stream.profileBFps)
        assertEquals("profile A 4 fps / 400 kbps, B 2 fps / 200 kbps (lighter B)", governor.profilesText)
        assertEquals(400_000, governor.activeBitrateBps)
        assertTrue(
            "the in-use answer is the rider's switch and nothing else",
            File("src/main/java/com/reau/app/settings/REauSettings.kt").readText().contains("fun strongerVideoInUse(): Boolean = strongerVideo"),
        )
    }

    @Test
    fun `the choice is stored under its own key and read back`() {
        val prefs = KeystoreBackedPrefsTest.FakePrefs()
        SettingsStore(prefs).save(on)
        assertEquals(true, prefs.map["stronger_video_default_on"])
        assertTrue(SettingsStore(prefs).load().strongerVideo)
        SettingsStore(prefs).save(REauSettings(strongerVideo = false))
        assertEquals(false, prefs.map["stronger_video_default_on"])
        assertFalse(SettingsStore(prefs).load().strongerVideo)
    }

    @Test
    fun `the numbers - the pace's own fps in the four cases, and 400 and 200 kbps off, 512 and 256 kbps on`() {
        assertEquals(VideoProfiles(4, 400_000, 2, 200_000, stronger = false), VideoProfiles.of(VideoPace.ORIGINAL, stronger = false))
        assertEquals(VideoProfiles(6, 400_000, 4, 200_000, stronger = false), VideoProfiles.of(VideoPace.REAU, stronger = false))
        assertEquals(VideoProfiles(4, 512_000, 2, 256_000, stronger = true), VideoProfiles.of(VideoPace.ORIGINAL, stronger = true))
        assertEquals(VideoProfiles(6, 512_000, 4, 256_000, stronger = true), VideoProfiles.of(VideoPace.REAU, stronger = true))
        assertEquals(listOf(512_000, 256_000), listOf(DashConfig.STRONG_FULL_BPS, DashConfig.STRONG_REDUCED_BPS))
        assertEquals("the key has no fps of its own any more", emptyList<String>(), DashConfig::class.java.declaredFields.map { it.name }.filter { "STRONG" in it && "FPS" in it })
    }

    @Test
    fun `the settings' ceiling and bitrate follow the profile, on and off`() {
        val s = on.sanitized(debugBuild = true)
        assertEquals("the Original pace's own 4 fps, with 512 kbps", listOf(4, 512_000), listOf(s.fpsCeiling, s.streamBitrateBps))
        val reau = REauSettings(strongerVideo = true, videoPace = VideoPace.REAU).sanitized(debugBuild = true)
        assertEquals(listOf(6, 512_000), listOf(reau.fpsCeiling, reau.streamBitrateBps))
        val off = REauSettings(videoPace = VideoPace.REAU, strongerVideo = false).sanitized(debugBuild = true)
        assertEquals(listOf(6, 400_000), listOf(off.fpsCeiling, off.streamBitrateBps))
        assertEquals(listOf(4, 400_000), REauSettings(strongerVideo = false).sanitized(debugBuild = true).let { listOf(it.fpsCeiling, it.streamBitrateBps) })
    }

    @Test
    fun `the stream is made with them - B's bitrate only with the key on and B's pace the video pace's own either way, the cap of a keyframe always`() {
        val strong = VideoLoop.Settings().withRider(on.copy(videoPace = VideoPace.REAU).sanitized(debugBuild = true))
        assertEquals(listOf(6, 512_000, 256_000, 4), listOf(strong.ceilingFps, strong.bitrateBps, strong.profileBBps, strong.profileBFps))
        assertTrue(strong.strongerVideo)
        assertTrue("the keyframe's regulator, and its 50 kB, stay on", strong.keyframeCap)
        val strongOriginal = VideoLoop.Settings().withRider(on.sanitized(debugBuild = true))
        assertEquals(listOf(4, 512_000, 256_000, 2), listOf(strongOriginal.ceilingFps, strongOriginal.bitrateBps, strongOriginal.profileBBps, strongOriginal.profileBFps))
        val plain = VideoLoop.Settings().withRider(REauSettings(strongerVideo = false).sanitized(debugBuild = true))
        assertEquals(listOf(4, 400_000, 200_000, 2), listOf(plain.ceilingFps, plain.bitrateBps, plain.profileBBps, plain.profileBFps))
        val plainReau = VideoLoop.Settings().withRider(REauSettings(videoPace = VideoPace.REAU, strongerVideo = false).sanitized(debugBuild = true))
        assertEquals(listOf(6, 400_000, 200_000, 4), listOf(plainReau.ceilingFps, plainReau.bitrateBps, plainReau.profileBBps, plainReau.profileBFps))
        assertFalse(plain.strongerVideo)
        assertEquals(50_000, KeyframeCap.CAP_BYTES)
    }

    @Test
    fun `the governor runs B at the video pace's own while it is under A's, else at half of A`() {
        val strong = StreamGovernor(6, bitrateCeilingBps = 512_000, keyframeSec = 1, profileBBitrateBps = 256_000, reducedFpsOverride = 4)
        assertEquals(512_000, strong.activeBitrateBps)
        assertEquals("profile A 6 fps / 512 kbps, B 4 fps / 256 kbps (lighter B)", strong.profilesText)
        val hot = StreamGovernor(4, bitrateCeilingBps = 512_000, keyframeSec = 1, profileBBitrateBps = 256_000, reducedFpsOverride = 4)
        assertEquals("a phone the heat held at 4 fps has B at half of it", "profile A 4 fps / 512 kbps, B 2 fps / 256 kbps (lighter B)", hot.profilesText)
        val plain = StreamGovernor(6, bitrateCeilingBps = 400_000, keyframeSec = 1, profileBBitrateBps = 200_000)
        assertEquals("with no pace of B's own (the plain governor of the tests) B is the half", "profile A 6 fps / 400 kbps, B 3 fps / 200 kbps (lighter B)", plain.profilesText)
        val reau = StreamGovernor(6, bitrateCeilingBps = 400_000, keyframeSec = 1, profileBBitrateBps = 200_000, reducedFpsOverride = 4)
        assertEquals("REau's pace, as the video loop builds it", "profile A 6 fps / 400 kbps, B 4 fps / 200 kbps (lighter B)", reau.profilesText)
    }

    @Test
    fun `the ride log says it - the settings line, a change of it, and the line of each stream's start`() {
        assertTrue("strongerVideo=false" in SettingsInUse.line(REauSettings(strongerVideo = false)))
        assertTrue("strongerVideo=true" in SettingsInUse.line(on))
        assertEquals(listOf("strongerVideo: false -> true"), REauSettings(strongerVideo = false).changesTo(on))
        assertTrue("strongerVideo" in SettingsInUse.LOGGED)
        val loop = File("src/main/java/com/reau/app/stream/VideoLoop.kt").readText()
        assertTrue("stronger video=\${if (settings.strongerVideo) \"on\" else \"off\"}" in loop)
        assertTrue("\${g.profilesText}" in loop)
    }

    @Test
    fun `a change of it is a new stream at once, as the pace's is, and nothing else`() {
        val before = REauSettings(strongerVideo = false).sanitized(debugBuild = true)
        val after = on.sanitized(debugBuild = true)
        assertTrue(LiveTuning.Step.NEW_STREAM in LiveTuning.steps(before, after))
        assertTrue(LiveTuning.Step.NEW_STREAM in LiveTuning.steps(after, before))
        assertEquals(setOf(LiveTuning.Step.NEW_STREAM), LiveTuning.steps(before, after))
        // Whatever the settings' own fixing does, the key alone is a change of the stream.
        assertEquals(setOf(LiveTuning.Step.NEW_STREAM), LiveTuning.steps(REauSettings(strongerVideo = false), on))
        assertTrue("the picture's size is not touched", before.frameSize == after.frameSize)
    }

    @Test
    fun `the row is in the group Avançado of the Dev build and of a release, in nine languages, with its chip`() {
        assertTrue("stronger_video" in advancedRows(REauSettings(), {}, debugBuild = true).map { it.tag })
        assertTrue("stronger_video" in advancedRows(REauSettings(), {}, debugBuild = false).map { it.tag })
        val row = File("src/main/java/com/reau/app/ui/SettingsNoDashStop.kt").readText().substringAfter("internal fun StrongerVideo(").substringBefore("\n}\n")
        assertTrue(row, "R.string.stronger_video_title, R.string.stronger_video_sub, R.string.stronger_video, s.strongerVideo, \"stronger_video\", now = true" in row)
        assertTrue(row, "change(s.copy(strongerVideo = it))" in row)
        for (folder in listOf("values", "values-pt", "values-es", "values-hi", "values-it", "values-th", "values-de", "values-fr", "values-in", "values-ko")) {
            val xml = File("src/main/res/$folder/strings.xml").readText()
            for (name in listOf("stronger_video_title", "stronger_video_sub", "stronger_video")) {
                assertTrue("$folder/$name", Regex("""<string name="$name">[^<]+</string>""").containsMatchIn(xml))
            }
        }
    }
}
