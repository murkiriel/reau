package com.reau.app.settings

import com.reau.app.dash.DashConfig
import com.reau.app.data.KeystoreBackedPrefsTest
import com.reau.app.service.LiveTuning
import com.reau.app.stream.VideoLoop
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The video pace (plan 32, 20/11/2026): REau (A 6 fps, B 3) or Original (A 4, B 2), the rider's only choice about the video, in a debug and in a release
 * build alike. The default, what [REauSettings.sanitized] makes of it, how the store keeps it (an unknown or missing name is the default, Original), how it reaches the
 * video loop and the live tuning, and the ride log. What the governor does with each pace is VideoPaceGovernorTest's; the row is VideoPaceChoiceTest's.
 */
class VideoPaceSettingsTest {
    private fun stored(build: (android.content.SharedPreferences.Editor) -> Unit) = KeystoreBackedPrefsTest.FakePrefs().also { build(it.edit()) }

    @Test
    fun `there are two paces, REau first, with the numbers the owner asked for`() {
        assertEquals(listOf(VideoPace.REAU, VideoPace.ORIGINAL), VideoPace.entries)
        assertEquals(listOf(6, 4), listOf(VideoPace.REAU.fullFps, VideoPace.REAU.reducedFps))
        assertEquals(listOf(4, 2), listOf(VideoPace.ORIGINAL.fullFps, VideoPace.ORIGINAL.reducedFps))
        for (pace in VideoPace.entries) {
            // Original's B is the exact half of A; REau's is 4 of 6 since 16/12/2026 (the owner's decision), under A's either way.
            assertEquals("$pace: B", if (pace == VideoPace.ORIGINAL) pace.fullFps / 2 else 4, pace.reducedFps)
            assertTrue("$pace: B is under A", pace.reducedFps < pace.fullFps)
            assertEquals("$pace: the screens that are not the navigation's are 6 in both", 6, pace.lightScreenFps)
        }
        assertEquals("REau is DashConfig's profile pair", listOf(DashConfig.PROFILE_FULL_FPS, DashConfig.PROFILE_REDUCED_FPS), listOf(6, 4))
    }

    @Test
    fun `the default is Original (4 and 2), in the settings and after sanitizing in both builds, and a saved REau is kept`() {
        assertEquals(VideoPace.ORIGINAL, REauSettings.DEFAULT_VIDEO_PACE)
        assertEquals(VideoPace.ORIGINAL, REauSettings.defaultsOf(debugBuild = false).videoPace)
        assertEquals("the default's A pace is the default's own", VideoPace.ORIGINAL.fullFps, REauSettings.defaultsOf(debugBuild = false).fpsCeiling)
        for (debugBuild in listOf(true, false)) {
            val s = REauSettings.defaultsOf(debugBuild = false).sanitized(debugBuild)
            assertEquals(VideoPace.ORIGINAL, s.videoPace)
            assertEquals(4, s.fpsCeiling)
        }
        // only the default changed: who saved REau (A 6 / B 3) keeps it
        val prefs = KeystoreBackedPrefsTest.FakePrefs()
        SettingsStore(prefs, debugBuild = false).save(REauSettings.defaultsOf(debugBuild = false).copy(videoPace = VideoPace.REAU))
        val kept = SettingsStore(prefs, debugBuild = false).load()
        assertEquals(VideoPace.REAU, kept.videoPace)
        assertEquals(6, kept.fpsCeiling)
    }

    @Test
    fun `the pace is kept in a debug and in a release build, and A's pace follows it`() {
        for (debugBuild in listOf(true, false)) for (pace in VideoPace.entries) {
            val s = REauSettings.defaultsOf(debugBuild = false).copy(videoPace = pace).sanitized(debugBuild)
            assertEquals("$pace debugBuild=$debugBuild", pace, s.videoPace)
            assertEquals(pace.fullFps, s.fpsCeiling)
            assertEquals("the rest of the stream is the same", listOf(512_000, "528x304", 1), listOf(s.streamBitrateBps, s.videoFrame, s.keyframeSec))
        }
        // a stale pace of A, from code or from an old file, never wins over the pace chosen
        assertEquals(4, REauSettings.defaultsOf(debugBuild = false).copy(videoPace = VideoPace.ORIGINAL, fpsCeiling = 12).sanitized(false).fpsCeiling)
        assertEquals(6, REauSettings.defaultsOf(debugBuild = false).copy(videoPace = VideoPace.REAU, fpsCeiling = 4).sanitized(true).fpsCeiling)
    }

    @Test
    fun `each pace is saved and read back as it was`() {
        for (pace in VideoPace.entries) {
            val prefs = KeystoreBackedPrefsTest.FakePrefs()
            SettingsStore(prefs, debugBuild = false).save(REauSettings.defaultsOf(debugBuild = false).copy(videoPace = pace))
            assertEquals(pace.name, prefs.getString("video_pace_mode", null))
            assertEquals(pace, SettingsStore(prefs, debugBuild = false).load().videoPace)
            assertEquals(pace.fullFps, SettingsStore(prefs, debugBuild = false).load().fpsCeiling)
        }
    }

    @Test
    fun `an unknown, empty or missing pace is the default, Original`() {
        assertEquals(VideoPace.ORIGINAL, SettingsStore(KeystoreBackedPrefsTest.FakePrefs(), debugBuild = false).load().videoPace)
        for (name in listOf("", "original", "FAST", "6", "REAU ", "null", "ORIGINAL2")) {
            val loaded = SettingsStore(stored { it.putString("video_pace_mode", name).apply() }, debugBuild = false).load()
            assertEquals("'$name'", VideoPace.ORIGINAL, loaded.videoPace)
            assertEquals(4, loaded.fpsCeiling)
        }
        // the key the old pace choice lived in is another one and is still ignored
        assertEquals(VideoPace.ORIGINAL, SettingsStore(stored { it.putInt("video_pace_fps", 6).putString("video_pace", "REAU").apply() }, debugBuild = false).load().videoPace)
    }

    @Test
    fun `a pace saved with other settings leaves the other settings as they are`() {
        val prefs = KeystoreBackedPrefsTest.FakePrefs()
        val store = SettingsStore(prefs, debugBuild = false)
        store.save(store.load().copy(density = 200, videoPace = VideoPace.ORIGINAL))
        val loaded = store.load()
        assertEquals(listOf(200, VideoPace.ORIGINAL), listOf(loaded.density, loaded.videoPace))
        store.save(loaded.copy(videoPace = VideoPace.REAU))
        assertEquals(listOf(200, VideoPace.REAU), store.load().let { listOf(it.density, it.videoPace) })
    }

    @Test
    fun `it reaches the video loop as the pace of A and the light screens' pace, with the same bitrate and picture`() {
        val loop = VideoLoop.Settings()
        for (pace in VideoPace.entries) for (debugBuild in listOf(true, false)) {
            val s = loop.withRider(REauSettings.defaultsOf(debugBuild = false).copy(videoPace = pace).sanitized(debugBuild))
            assertEquals("$pace debugBuild=$debugBuild", listOf(pace.fullFps, 512_000, DashConfig.VIDEO_FRAME, 6), listOf(s.ceilingFps, s.bitrateBps, s.frame, s.lightScreenFps))
        }
        assertEquals("no pace given is the default's", 6, REauSettings.lightScreenFps())
        assertEquals(6, REauSettings.lightScreenFps(VideoPace.ORIGINAL))
        assertEquals(DashConfig.LIGHT_SCREEN_FPS, REauSettings.lightScreenFps(VideoPace.REAU))
    }

    @Test
    fun `it is a normal setting, not an experiment`() {
        assertTrue("no experiment is named after the pace", REauSettings::class.java.declaredFields.none { it.name.startsWith("experiment") && it.name.contains("VideoPace") })
    }

    @Test
    fun `the live tuning takes a change of pace as a new stream and nothing else`() {
        val base = REauSettings.defaultsOf(debugBuild = false).sanitized(true)
        val reau = base.copy(videoPace = VideoPace.REAU).sanitized(true)
        assertEquals(setOf(LiveTuning.Step.NEW_STREAM), LiveTuning.steps(base, reau))
        assertEquals(setOf(LiveTuning.Step.NEW_STREAM), LiveTuning.steps(reau, base))
        assertEquals(emptySet<LiveTuning.Step>(), LiveTuning.steps(reau, reau.copy()))
    }

    @Test
    fun `the running projection logs the new pace and starts the new stream with the settings it was given`() {
        val sides = File("src/main/java/com/reau/app/service/LiveSides.kt").readText()
        val branch = sides.substringAfter("if (LiveTuning.Step.NEW_STREAM in steps) {").substringBefore("if (LiveTuning.Step.NIGHT_NOW in steps)")
        assertTrue(branch, branch.contains("before.videoPace != settings.videoPace"))
        assertTrue(branch, branch.contains("RideDiagnostics.log(\"stream\", settings.videoPace.logLine(settings.fpsCeiling))"))
        assertTrue(branch, branch.contains("newStream(settings)"))
        val stream = sides.substringAfter("fun newStream(settings: REauSettings) {").substringBefore("fun followFallback")
        assertTrue(stream, stream.contains("riderVideo = ofThisMode(riderVideo.withRider(settings))") && stream.contains("videoSettings = riderVideo.forMovingWallpaper(motionMarked)"))
        assertTrue("the same session: only the stream's loop is replaced", stream.contains("loops.replace { newLoop(it) }"))
        assertFalse(stream, stream.contains("reconfigure") || stream.contains("newAndroidAutoSession"))
    }

    @Test
    fun `the ride log's line says the pace, and the settings line carries it`() {
        assertEquals("video pace: REAU (A 6 fps / B 4 fps)", VideoPace.REAU.logLine())
        assertEquals("video pace: ORIGINAL (A 4 fps / B 2 fps)", VideoPace.ORIGINAL.logLine())
        assertTrue(SettingsInUse.line(REauSettings.defaultsOf(debugBuild = false)).contains(" videoPace=ORIGINAL "))
        assertTrue(SettingsInUse.line(REauSettings.defaultsOf(debugBuild = false).copy(videoPace = VideoPace.REAU)).contains(" videoPace=REAU "))
        assertEquals(listOf("videoPace: ORIGINAL -> REAU"), REauSettings.defaultsOf(debugBuild = false).changesTo(REauSettings.defaultsOf(debugBuild = false).copy(videoPace = VideoPace.REAU)))
    }
}
