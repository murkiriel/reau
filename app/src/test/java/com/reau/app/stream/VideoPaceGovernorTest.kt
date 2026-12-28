package com.reau.app.stream

import com.reau.app.dash.DashConfig
import com.reau.app.dash.video.DashEncoder
import com.reau.app.settings.REauSettings
import com.reau.app.settings.VideoPace
import com.reau.app.stream.StreamGovernor.Action
import com.reau.app.video.DashCompositor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The two paces of the video (plan 32, 20/11/2026) as the stream governor lives them: REau (A 6 fps, B 4 since 16/12/2026, it was 3) and Original (A 4, B 2), both at the same 512 kbps
 * ceiling, with a second as the keyframe's interval, the light screens at 6 fps, and the encoder built once for A's pace. The governor is built as the video
 * loop builds it ([VideoLoop.Settings.withRider]): the pace of A as the ceiling, the pace of B of the rider's pace ([VideoLoop.Settings.profileBFps]) and [VideoPace.lightScreenFps]. The REau pace is what PaceGovernorTest and
 * GovernadorOuroTest lock; this one adds the Original and the comparison between them.
 */
class VideoPaceGovernorTest {
    private var nowMs = 0L

    private fun governor(pace: VideoPace): StreamGovernor {
        val s = VideoLoop.Settings().withRider(REauSettings(videoPace = pace).sanitized(false))
        return StreamGovernor(s.ceilingFps, s.clockSlowPercent, s.windowMs, s.bitrateBps, s.keyframeSec, lightScreenFps = s.lightScreenFps, reducedFpsOverride = s.profileBFps)
    }

    private fun StreamGovernor.poll(drawn: Int = 1, navSample: StreamGovernor.NavSample? = null, light: Boolean = false): List<Action> {
        nowMs += POLL_MS
        return onPoll(
            StreamGovernor.Poll(
                nowMs = nowMs,
                compositor = DashCompositor.Stats(sourceFrames = drawn * 2, drawn = drawn, repeated = 0, composeNs = drawn * 2_000_000L, tickWaitsMs = emptyList()),
                framesOut = drawn, bytesOut = drawn * 1_000L, lateFrames = 0, encodeNs = drawn * 8_000_000L,
                dashAcks = 0L, firstFrameConfirmed = true, navSample = navSample, lightScreen = light,
            ),
        ).filterNot { it is Action.Stats }
    }

    private fun maneuver(distance: Int?) = StreamGovernor.NavSample(
        maneuverProfileEnabled = true, speedProfileEnabled = false, distanceToManeuverMeters = distance, speedKmh = null,
    )

    private fun started(pace: VideoPace): StreamGovernor = governor(pace).also {
        it.start(nowMs)
        it.poll(1)
        repeat(41) { _ -> it.poll(1, maneuver(distance = 1200)) }
        it.poll(1, maneuver(distance = 1200))
    }

    private fun StreamGovernor.reduce(light: Boolean = false) = poll(1, maneuver(distance = 1450), light)

    @Test
    fun `A and B run at 6 and 4 in the REau pace and at 4 and 2 in the Original, B the pace's own and never above A's`() {
        for ((pace, ab) in listOf(VideoPace.REAU to (6 to 4), VideoPace.ORIGINAL to (4 to 2))) {
            val g = started(pace)
            assertEquals("$pace A", ab.first, g.fps)
            assertEquals("$pace encoder built for A", ab.first, g.encoderFps)
            g.reduce()
            assertEquals("$pace B", ab.second, g.fps)
            assertEquals("$pace B is the pace's own", ab.second, g.profileFps)
            assertEquals("$pace the encoder stays A's", ab.first, g.encoderFps)
            assertEquals("$pace back to A", ab.first, (1..60).map { _ -> g.poll(1, maneuver(distance = 300)); g.fps }.last())
        }
    }

    @Test
    fun `the Original's clock ticks at 4 fps in A and 2 in B, with the idle tick twice that`() {
        val g = governor(VideoPace.ORIGINAL).also { it.start(nowMs) }
        assertEquals(listOf(Action.SetPace(DashCompositor.Pace(250, 500, 0))), g.poll(drawn = 0))
        repeat(41) { _ -> g.poll(0, maneuver(distance = 1200)) }
        val reduced = g.reduce()
        assertTrue("got $reduced", Action.SetPace(DashCompositor.Pace(500, 1000, 0)) in reduced)
    }

    @Test
    fun `the REau pace ticks at 6 and 4 (B was 3 until 16-12-2026, as the golden traces of the plain governor still have it)`() {
        val g = governor(VideoPace.REAU).also { it.start(nowMs) }
        assertEquals(listOf(Action.SetPace(DashCompositor.Pace(167, 334, 0))), g.poll(drawn = 0))
        repeat(41) { _ -> g.poll(0, maneuver(distance = 1200)) }
        assertTrue(Action.SetPace(DashCompositor.Pace(250, 500, 0)) in g.reduce())
    }

    @Test
    fun `the floor of the navigation profile does not hold the Original's B above 2`() {
        assertTrue(StreamGovernor.NAV_MIN_FPS <= VideoPace.ORIGINAL.reducedFps)
        assertEquals(2, StreamGovernor.NAV_MIN_FPS)
        val g = started(VideoPace.ORIGINAL).also { it.reduce() }
        assertEquals(2, g.fps)
    }

    @Test
    fun `both paces have the same 512 kbps ceiling in A, in B, at the start and on a still picture`() {
        for (pace in VideoPace.entries) {
            val g = governor(pace)
            val start = g.start(nowMs)
            assertTrue("$pace: got $start", Action.SetBitrate(512_000) in start)
            assertEquals(512_000, g.activeBitrateBps)
            val all = (1..80).flatMap { _ -> g.poll(1, maneuver(distance = 1450)) } + (1..80).flatMap { _ -> g.poll(0) }
            assertTrue("$pace: no change of the bitrate: got ${all.filterIsInstance<Action.SetBitrate>()}", all.none { it is Action.SetBitrate || it is Action.Rebuild })
            assertEquals(512_000, g.activeBitrateBps)
            assertEquals(512_000, g.rebuildAction().bitrateBps)
        }
        assertEquals(512_000, DashConfig.STRONG_FULL_BPS)
    }

    @Test
    fun `the keyframe's interval is a second in both paces, and in the Original the clock asks for it at 4 fps too`() {
        for (pace in VideoPace.entries) {
            val g = started(pace)
            // the Original's stream is built for 4 and reaches 6 outside the navigation: the encoder is asked for 2 s (8 frames) and the loop asks by the clock
            val asked = if (pace == VideoPace.ORIGINAL) 2 else 1
            assertEquals(6, g.gopFps)
            assertEquals("$pace: asked of the encoder", asked, g.encoderKeyframeSec)
            assertEquals(1, g.keyframeSec)
            assertEquals(1, g.rebuildAction().keyframeSec)
            assertEquals("$pace", asked, g.rebuildAction().encoderKeyframeSec)
        }
        assertEquals(1, DashLogic.encoderKeyframeSec(keyframeSec = 1, gopFps = 4, encoderFps = 4))
        assertEquals("the log line of the encoder: 4 frames at the hint", "1 (every 4 frames at the hint)", DashEncoder.iFrameIntervalText(1, 4))
        // the Original's stream reaches 6 (the screens that are not the navigation's), so the loop asks by the clock at A's 4 too, and at B's 2
        val g = started(VideoPace.ORIGINAL)
        assertEquals(6, g.gopFps)
        assertTrue(DashLogic.paceSyncNeeded(g.fps, g.encoderFps, g.gopFps))
        val atA = (1..40).flatMap { _ -> g.poll() }.filterIsInstance<Action.RequestSync>()
        assertTrue("got ${atA.size}: $atA", atA.size in 9..10)
        g.reduce()
        assertTrue(DashLogic.paceSyncNeeded(g.fps, g.encoderFps, g.gopFps))
        val asked = (1..40).flatMap { _ -> g.poll(1, maneuver(distance = 1450)) }.filterIsInstance<Action.RequestSync>()
        assertTrue("got ${asked.size}: $asked", asked.size in 9..10)
    }

    @Test
    fun `a still picture in the Original does not ask for the idle keyframes the encoder already makes`() {
        assertFalse(DashLogic.idleSyncNeeded(hintFps = 4, keyframeIntervalSec = 1, idleFrameMs = 500))
        val g = started(VideoPace.ORIGINAL)
        val still = (1..160).flatMap { _ -> g.poll(drawn = 0) }
        assertTrue("got $still", still.none { it is Action.SetPace || it is Action.Rebuild })
    }

    @Test
    fun `a light screen is 6 fps in both paces, and the navigation comes back to its profile`() {
        for (pace in VideoPace.entries) {
            val g = started(pace)
            g.poll(light = true)
            assertEquals("$pace on A", 6, g.fps)
            repeat(4) { _ -> g.poll(light = false) }
            g.reduce()
            assertEquals("$pace B", pace.reducedFps, g.fps)
            g.reduce(light = true)
            assertEquals("$pace: the menu in B goes to 6", 6, g.fps)
            assertEquals("the Original's encoder, built for 4, is asked for a longer interval", if (pace == VideoPace.ORIGINAL) 2 else 1, g.encoderKeyframeSec)
            repeat(60) { _ -> g.reduce(light = false) }
            assertEquals(pace.reducedFps, g.fps)
        }
        for (pace in VideoPace.entries) assertEquals("$pace", 6, pace.lightScreenFps)
    }

    @Test
    fun `the heat ceiling never takes the Original under its 4 fps, and takes the REau down to it at the worst`() {
        for (status in listOf(0, 1, 2, 3, 4, 5)) {
            assertEquals("Original under heat $status", 4, ThermalCeiling.capFor(status, VideoPace.ORIGINAL.fullFps))
            assertTrue("REau under heat $status", ThermalCeiling.capFor(status, VideoPace.REAU.fullFps) in 4..6)
        }
        assertEquals(6, ThermalCeiling.capFor(0, VideoPace.REAU.fullFps))
        assertEquals(4, ThermalCeiling.capFor(3, VideoPace.REAU.fullFps))
    }

    @Test
    fun `the profiles text says the pace of each profile`() {
        assertEquals("profile A 6 fps / 512 kbps, B 4 fps / 512 kbps", governor(VideoPace.REAU).profilesText)
        assertEquals("profile A 4 fps / 512 kbps, B 2 fps / 512 kbps", governor(VideoPace.ORIGINAL).profilesText)
    }

    @Test
    fun `the input burst is a light screen's business and never goes above the pace of the profile`() {
        val original = VideoLoop.burstGapFor(VideoPace.ORIGINAL.lightScreenFps, thermalStatus = 0, firstFrameConfirmed = true, profileFps = VideoPace.ORIGINAL.fullFps)
        val reau = VideoLoop.burstGapFor(VideoPace.REAU.lightScreenFps, thermalStatus = 0, firstFrameConfirmed = true, profileFps = VideoPace.REAU.fullFps)
        assertTrue("Original (4 fps): $original", original >= 250L)
        assertTrue("REau (6 fps): $reau", reau >= 167L)
        assertEquals(0L, VideoLoop.burstGapFor(0, thermalStatus = 0, firstFrameConfirmed = true, profileFps = VideoPace.REAU.fullFps))
    }

    private companion object {
        const val POLL_MS = 250L
    }
}
