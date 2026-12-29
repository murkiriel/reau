package com.reau.app.stream

import com.reau.app.card.motion.MotionLimits
import com.reau.app.card.motion.MotionPace
import com.reau.app.dash.DashTrial
import com.reau.app.dash.DashTrials
import com.reau.app.dash.NoTimeTrial
import com.reau.app.service.LiveTuning
import com.reau.app.settings.REauSettings
import com.reau.app.settings.TrialSet
import com.reau.app.settings.VideoPace
import com.reau.app.settings.VideoProfiles
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Dev build's switch that takes all that runs at 6 frames a second to 8: those numbers alone, off as it comes, and never in a release. */
class Fps8TrialTest {
    private val on = TrialSet(setOf(DashTrial.FPS_8))

    @After
    fun off() = DashTrials.apply(emptySet(), NoTimeTrial.AS_NOW, debugBuild = true)

    private fun rider(pace: VideoPace, trials: TrialSet = TrialSet(), debug: Boolean = true) =
        REauSettings(videoPace = pace, dashTrials = trials).sanitized(debugBuild = debug)

    private fun stream(pace: VideoPace, trials: TrialSet = TrialSet()) = VideoLoop.Settings().withRider(rider(pace, trials))

    @Test
    fun `on, every 6 of the stream is an 8 and nothing else changes`() {
        assertEquals(VideoProfiles(6, 512_000, 4, 256_000), rider(VideoPace.REAU).videoProfiles(debugBuild = true))
        assertEquals(VideoProfiles(8, 512_000, 4, 256_000), rider(VideoPace.REAU, on).videoProfiles(debugBuild = true))
        assertEquals(stream(VideoPace.REAU).copy(ceilingFps = 8, lightScreenFps = 8, topFps = 8), stream(VideoPace.REAU, on))
        assertEquals("the map keeps the Original's 4 and 2", stream(VideoPace.ORIGINAL).copy(lightScreenFps = 8, topFps = 8), stream(VideoPace.ORIGINAL, on))
        assertEquals(listOf(6, 4), listOf(stream(VideoPace.REAU).ceilingFps, stream(VideoPace.ORIGINAL).ceilingFps))
    }

    @Test
    fun `the wallpaper, still or moving, runs at 8 in either pace, and at 6 with it off`() {
        for (pace in VideoPace.entries) {
            for ((trials, fps) in listOf(on to 8, TrialSet() to 6)) {
                val still = stream(pace, trials).withoutAndroidAuto()
                for (s in listOf(still, still.forMovingWallpaper(true))) {
                    assertEquals("$pace", fps, s.ceilingFps)
                    assertEquals("$pace", fps, VideoLoop.governorFor(s, status = 0).fps)
                }
            }
        }
    }

    @Test
    fun `the menu and the other apps run at 8 in either pace, with a keyframe a second`() {
        for (pace in VideoPace.entries) {
            val governor = VideoLoop.governorFor(stream(pace, on), status = 0)
            governor.start(0L)
            assertEquals(if (pace == VideoPace.REAU) 8 else 4, governor.fps)
            assertEquals(8, governor.gopFps)
            assertEquals(8, LightScreen.fps(stream(pace, on).lightScreenFps, stream(pace, on).topFps))
            assertEquals("$pace", pace == VideoPace.ORIGINAL, DashLogic.paceSyncNeeded(8, governor.encoderFps, governor.gopFps))
        }
    }

    @Test
    fun `the log says the pace in force`() {
        assertEquals("video pace: REAU (A 8 fps / B 4 fps)", VideoPace.REAU.logLine(rider(VideoPace.REAU, on).fpsCeiling))
        assertTrue("settings.videoPace.logLine(settings.fpsCeiling)" in java.io.File("src/main/java/com/reau/app/service/LiveSides.kt").readText())
    }

    @Test
    fun `a hot phone brings it back to 6`() {
        val governor = VideoLoop.governorFor(stream(VideoPace.REAU, on), status = 2)
        assertEquals(listOf(6, 6), listOf(governor.fps, governor.gopFps))
    }

    @Test
    fun `a release stays at 6, whatever is stored`() {
        val stored = REauSettings(videoPace = VideoPace.REAU, dashTrials = on)
        assertEquals(6, stored.sanitized(debugBuild = false).fpsCeiling)
        assertEquals(listOf(6, 6), listOf(stored.topFps(debugBuild = false), stored.videoProfiles(debugBuild = false).fullFps))
    }

    @Test
    fun `turned on with the projection up, the stream starts again in either pace`() {
        for (pace in VideoPace.entries) assertTrue("$pace", LiveTuning.Step.NEW_STREAM in LiveTuning.steps(rider(pace), rider(pace, on)))
    }

    @Test
    fun `a moving wallpaper is kept and shown at 8 with it on, a whole minute of it`() {
        val thirty = 33_333L
        assertEquals(166, MotionPace.frameMs(thirty))
        assertEquals(361, MotionLimits.maxFrames(166))
        assertEquals("a slow one as ever", 361, MotionLimits.maxFrames(200))
        DashTrials.apply(setOf(DashTrial.FPS_8), NoTimeTrial.AS_NOW, debugBuild = true)
        assertEquals(125, MotionPace.frameMs(thirty))
        assertEquals(480, MotionLimits.maxFrames(125))
        assertEquals("a slower source keeps its own", 200, MotionPace.frameMs(200_000L))
    }
}
