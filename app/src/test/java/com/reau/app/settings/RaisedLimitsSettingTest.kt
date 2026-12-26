package com.reau.app.settings

import com.reau.app.card.motion.MotionLimits
import com.reau.app.dash.DashConfig
import com.reau.app.dash.video.KeyframeCap
import com.reau.app.data.KeystoreBackedPrefsTest
import com.reau.app.service.LiveTuning
import com.reau.app.stream.NavSpeed
import com.reau.app.stream.RaisedLimits
import com.reau.app.stream.StreamGovernor
import com.reau.app.stream.ThermalCeiling
import com.reau.app.stream.VideoLoop
import com.reau.app.ui.advancedRows
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * "Aumentar os limites do painel" (the owner's request of 25/12/2026): on, one profile for everything, 12 fps at 1024 kbps with a 32 kB keyframe cap and the big frames contained; off, everything is as without
 * it. Off as it comes in every build, and offered by the Dev build alone for now.
 */
class RaisedLimitsSettingTest {
    private val on = REauSettings(raisedLimits = true).sanitized(debugBuild = true)
    private fun stream(s: REauSettings) = VideoLoop.Settings().withRider(s)
    private fun governor(s: VideoLoop.Settings) = StreamGovernor(
        s.ceilingFps, bitrateCeilingBps = s.bitrateBps, keyframeSec = s.keyframeSec, lightScreenFps = s.lightScreenFps, profileBBitrateBps = s.profileBBps,
        reducedFpsOverride = s.profileBFps, singleProfile = s.raisedLimits,
    )

    @Test
    fun `it is off as it comes, in the Dev build too, and a release neither shows it nor turns it on`() {
        assertFalse(REauSettings().raisedLimits)
        for (debug in listOf(true, false)) {
            assertFalse(REauSettings.defaultsOf(debug).raisedLimits)
            assertFalse(SettingsStore(KeystoreBackedPrefsTest.FakePrefs(), debugBuild = debug).load().raisedLimits)
        }
        assertTrue(Advanced.raisedLimitsOffered(debugBuild = true))
        assertFalse(Advanced.raisedLimitsOffered(debugBuild = false))
        assertTrue("raised_dash_limits" in Advanced.shown(debugBuild = true))
        assertFalse("raised_dash_limits" in Advanced.shown(debugBuild = false))
        assertTrue("raised_dash_limits" in advancedRows(REauSettings(), {}, debugBuild = true).map { it.tag })
        assertFalse("raised_dash_limits" in advancedRows(REauSettings(), {}, debugBuild = false).map { it.tag })
        val stored = KeystoreBackedPrefsTest.FakePrefs().also { it.edit().putBoolean("raised_dash_limits", true).apply() }
        val release = SettingsStore(stored, debugBuild = false).load()
        assertFalse(release.raisedLimits)
        assertEquals(listOf(4, 512_000), listOf(release.fpsCeiling, release.streamBitrateBps))
        assertFalse(REauSettings(raisedLimits = true).raisedLimitsInUse(debugBuild = false))
        assertTrue(SettingsStore(stored, debugBuild = true).load().raisedLimits)
    }

    @Test
    fun `off, the stream is the one without it`() {
        for (pace in VideoPace.entries) {
            val off = REauSettings(videoPace = pace).sanitized(debugBuild = true)
            val s = stream(off)
            assertEquals(listOf(pace.fullFps, 512_000, 256_000, pace.reducedFps), listOf(s.ceilingFps, s.bitrateBps, s.profileBBps, s.profileBFps))
            assertEquals(listOf(16_000, false, off.containBigFrames), listOf(s.keyframeCapBytes, s.raisedLimits, s.containBigFrames))
            assertEquals(pace.lightScreenFps, s.lightScreenFps)
            // Turned on and off again, nothing of it stays in the stream's settings.
            assertEquals(s, stream(on.copy(videoPace = pace).sanitized(debugBuild = true)).withRider(off))
        }
    }

    @Test
    fun `on, one profile of 12 fps, 1024 kbps and a 32 kB cap with the big frames contained, whatever the pace and the stronger video, which are kept`() {
        assertEquals(12, MotionLimits.FPS)
        assertEquals(12, RaisedLimits.FPS)
        for (pace in VideoPace.entries) {
            for (stronger in listOf(true, false)) {
                val s = REauSettings(videoPace = pace, strongerVideo = stronger, containBigFrames = false, raisedLimits = true).sanitized(debugBuild = true)
                assertEquals(listOf(pace, stronger), listOf(s.videoPace, s.strongerVideo))
                assertEquals(listOf(12, 1_024_000), listOf(s.fpsCeiling, s.streamBitrateBps))
                assertEquals("the picture's size never changes", DashConfig.VIDEO_FRAME, s.frameSize)
                val v = stream(s)
                assertEquals(listOf(12, 1_024_000, 1_024_000, 12, 32_000), listOf(v.ceilingFps, v.bitrateBps, v.profileBBps, v.profileBFps, v.keyframeCapBytes))
                assertTrue(v.raisedLimits && v.containBigFrames && !v.strongerVideo)
                assertEquals(DashConfig.VIDEO_FRAME, v.frame)
                assertEquals("one profile 12 fps / 1024 kbps", governor(v).profilesText)
            }
        }
    }

    @Test
    fun `nothing lowers it - not the maneuver's distance, the speed or a light screen - and a keyframe a second is twelve frames`() {
        val v = stream(on)
        val g = governor(v)
        g.start(0)
        var now = 0L
        val far = StreamGovernor.NavSample(maneuverProfileEnabled = true, speedProfileEnabled = true, distanceToManeuverMeters = 5_000, speedKmh = 120.0)
        repeat(100) {
            now += 250
            val actions = g.onPoll(
                StreamGovernor.Poll(
                    now, com.reau.app.video.DashCompositor.Stats(0, 0, 0, 0L), framesOut = 3, bytesOut = 30_000, lateFrames = 0, encodeNs = 0, dashAcks = 0,
                    firstFrameConfirmed = true, navSample = far, lightScreen = it > 50,
                ),
            )
            assertTrue("$actions", actions.none { a -> a is StreamGovernor.Action.SetBitrate || (a is StreamGovernor.Action.Log && ("nav profile" in a.line || "light screen" in a.line)) })
            assertEquals(12, g.fps)
            assertEquals(1_024_000, g.activeBitrateBps)
        }
        assertEquals(listOf(12, 12, 1), listOf(g.encoderFps, g.gopFps, g.encoderKeyframeSec))
    }

    @Test
    fun `the heat still lowers the pace, of the running stream too`() {
        assertEquals(listOf(8, 6, 6), listOf(2, 3, 4).map { ThermalCeiling.capFor(it, on.fpsCeiling) })
        val g = VideoLoop.governorFor(stream(on), 0)
        g.start(0)
        g.onPoll(
            StreamGovernor.Poll(
                250, com.reau.app.video.DashCompositor.Stats(0, 0, 0, 0L), framesOut = 3, bytesOut = 30_000, lateFrames = 0, encodeNs = 0, dashAcks = 0,
                firstFrameConfirmed = true, thermalStatus = 3,
            ),
        )
        assertEquals(listOf(6, 1_024_000), listOf(g.fps, g.activeBitrateBps))
    }

    @Test
    fun `a moving wallpaper under it leaves the stream at 12 fps, whatever the movement's pace`() {
        val v = stream(on)
        assertEquals(v, v.forMovingWallpaper(6, contain = true))
        assertEquals(KeyframeCap.CAP_BYTES, stream(REauSettings().sanitized(debugBuild = true)).keyframeCapBytes)
    }

    @Test
    fun `a change of it is a new stream at once, and the ride log says it`() {
        val off = REauSettings().sanitized(debugBuild = true)
        assertTrue(LiveTuning.Step.NEW_STREAM in LiveTuning.steps(off, on))
        assertTrue(LiveTuning.Step.NEW_STREAM in LiveTuning.steps(on, off))
        assertTrue("raisedLimits=true" in SettingsInUse.line(on))
        assertTrue("raisedLimits=false" in SettingsInUse.line(off))
        val loop = File("src/main/java/com/reau/app/stream/VideoLoop.kt").readText()
        assertTrue("singleProfile = settings.raisedLimits," in loop)
        assertTrue("\"raised dash limits (the switch), one profile for everything\"" in loop)
    }

    @Test
    fun `the video's pace and the stronger video are locked on the screen with a line that says why, and the texts are there`() {
        fun ui(name: String) = File("src/main/java/com/reau/app/ui/$name").readText()
        val pace = ui("SettingsVideoPace.kt")
        assertTrue("val locked = s.raisedLimitsInUse()" in pace && "enabled = !locked," in pace && "R.string.raised_limits_locks" in pace)
        assertTrue("locked = s.raisedLimitsInUse()," in ui("SettingsNoDashStop.kt"))
        assertTrue("RaisedDashLimits(s, change, mode(Serves.DASH))" in ui("AdvancedSection.kt"))
        val row = ui("SettingsDebug.kt")
        assertTrue("if (locked) R.string.raised_limits_locks else sub" in row && "enabled = mode != ExperimentalMode.DASH_ONLY && !locked," in row)
        for (folder in listOf("values", "values-pt", "values-es", "values-hi", "values-it", "values-th", "values-de", "values-fr", "values-in", "values-ko")) {
            val xml = File("src/main/res/$folder/strings.xml").readText()
            for (name in listOf("raised_limits_title", "raised_limits_sub", "raised_limits", "raised_limits_locks")) {
                assertTrue("$folder/$name", Regex("""<string name="$name">[^<]+</string>""").containsMatchIn(xml))
            }
        }
    }
}
