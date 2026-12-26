package com.reau.app.stream

import com.reau.app.dash.DashConfig
import com.reau.app.dash.video.KeyframeCap
import com.reau.app.settings.REauSettings
import com.reau.app.stream.StreamGovernor.Action
import com.reau.app.video.DashCompositor
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The lighter video in profile B (the owner's decision of 28/11/2026; the app's fixed behaviour, with no switch, since 01/12/2026): profile B, the navigation's reduced tier, at its own
 * bitrate (256 kbps, against A's 512) instead of A's. A governor with none of B's own is the 0.4.0's: no poll asks for a bitrate. What it does with the
 * keyframe's regulator ([KeyframeCap]: the base of B is 256 kbps) and with the rebuilt encoder is here too.
 */
class LighterProfileBTest {
    private var nowMs = 0L

    private fun governor(bBps: Int?, pace: Int = 6): StreamGovernor =
        StreamGovernor(pace, bitrateCeilingBps = DashConfig.STRONG_FULL_BPS, keyframeSec = 1, lightScreenFps = DashConfig.LIGHT_SCREEN_FPS, profileBBitrateBps = bBps)

    private fun StreamGovernor.poll(distance: Int, light: Boolean = false): List<Action> {
        nowMs += 250
        return onPoll(
            StreamGovernor.Poll(
                nowMs = nowMs,
                compositor = DashCompositor.Stats(sourceFrames = 2, drawn = 1, repeated = 0, composeNs = 2_000_000L, tickWaitsMs = emptyList()),
                framesOut = 1, bytesOut = 1_000L, lateFrames = 0, encodeNs = 8_000_000L, dashAcks = 0L, firstFrameConfirmed = true,
                navSample = StreamGovernor.NavSample(maneuverProfileEnabled = true, speedProfileEnabled = false, distanceToManeuverMeters = distance, speedKmh = null),
                lightScreen = light,
            ),
        ).filterNot { it is Action.Stats }
    }

    /** Started, one picture in, then 10 s of the maneuver profile far from the maneuver (PaceGovernorTest's start): the next change of tier is not held back. */
    private fun started(bBps: Int?, pace: Int = 6): Pair<StreamGovernor, List<Action>> {
        val g = governor(bBps, pace)
        val actions = g.start(nowMs) + (1..43).flatMap { g.poll(distance = 1_200) }
        return g to actions
    }

    private fun bitrates(actions: List<Action>) = actions.filterIsInstance<Action.SetBitrate>().map { it.bps }

    @Test
    fun `the value is 256 kbps`() {
        assertEquals(256_000, DashConfig.STRONG_REDUCED_BPS)
    }

    @Test
    fun `on, the encoder is asked for 256 kbps as the pace goes into B and for A's 512 again as it leaves`() {
        val (g, start) = started(DashConfig.STRONG_REDUCED_BPS)
        assertEquals("the stream starts at A's bitrate", listOf(512_000), bitrates(start))
        val intoB = (1..60).flatMap { g.poll(distance = 1_450) }
        assertEquals(3, g.fps)
        assertEquals("one ask, at B's own bitrate", listOf(256_000), bitrates(intoB))
        assertTrue("the ride log says the bitrate in force: $intoB", Action.Log("bitrate 512 -> 256 kbps (profile B, lighter)") in intoB)
        val back = (1..60).flatMap { g.poll(distance = 300) }
        assertEquals(6, g.fps)
        assertEquals("one ask, back to A's", listOf(512_000), bitrates(back))
        assertTrue(Action.Log("bitrate 256 -> 512 kbps (profile A)") in back)
    }

    @Test
    fun `on, the same in the Original pace, B at 2 fps`() {
        val (g, _) = started(DashConfig.STRONG_REDUCED_BPS, pace = 4)
        val intoB = (1..60).flatMap { g.poll(distance = 1_450) }
        assertEquals(2, g.fps)
        assertEquals(listOf(256_000), bitrates(intoB))
    }

    @Test
    fun `on, a light screen in B is not B's pace, so it gets A's bitrate back, and B's again after it`() {
        val (g, _) = started(DashConfig.STRONG_REDUCED_BPS)
        (1..60).forEach { _ -> g.poll(distance = 1_450) }
        val light = (1..20).flatMap { g.poll(distance = 1_450, light = true) }
        assertEquals(listOf(512_000), bitrates(light))
        val after = (1..40).flatMap { g.poll(distance = 1_450) }
        assertEquals(listOf(256_000), bitrates(after))
    }

    @Test
    fun `a governor with no bitrate of B's own (a test's, never the app's) is the 0_4_0's, B keeps A's 512 kbps and no poll asks for a bitrate`() {
        val (g, start) = started(null)
        assertEquals(listOf(512_000), bitrates(start))
        val all = (1..60).flatMap { g.poll(distance = 1_450) } + (1..60).flatMap { g.poll(distance = 300) } + (1..20).flatMap { g.poll(distance = 1_450, light = true) }
        assertEquals(emptyList<Int>(), bitrates(all))
        assertFalse(all.any { it is Action.Log && it.line.startsWith("bitrate ") })
        assertEquals("profile A 6 fps / 512 kbps, B 3 fps / 512 kbps", g.profilesText)
    }

    @Test
    fun `the start line of the ride log says B's bitrate in force`() {
        assertEquals("profile A 6 fps / 512 kbps, B 3 fps / 256 kbps (lighter B)", governor(DashConfig.STRONG_REDUCED_BPS).profilesText)
        assertEquals("profile A 4 fps / 512 kbps, B 2 fps / 256 kbps (lighter B)", governor(DashConfig.STRONG_REDUCED_BPS, pace = 4).profilesText)
    }

    @Test
    fun `an encoder rebuilt while in B is built at B's 256 kbps, and at A's out of it`() {
        val (g, _) = started(DashConfig.STRONG_REDUCED_BPS)
        (1..60).forEach { _ -> g.poll(distance = 1_450) }
        assertEquals(256_000, g.rebuildAction().bitrateBps)
        (1..60).forEach { _ -> g.poll(distance = 300) }
        assertEquals(512_000, g.rebuildAction().bitrateBps)
    }

    @Test
    fun `the keyframe's regulator scales B's 256 kbps as it scales A's, the base of B is 256`() {
        val cap = KeyframeCap(enabled = true, capBytes = 50_000)
        cap.onKeyframe(62_500) // a keyframe of 62.5 kB over the 50 kB cap: the factor goes to 0.72
        assertEquals(0.72, cap.factor, 1e-9)
        assertEquals("B, asked for 256 kbps, gets 256 x the factor", 184_320, cap.effective(DashConfig.STRONG_REDUCED_BPS))
        assertEquals("A, the same factor on its 512", 368_640, cap.effective(DashConfig.STRONG_FULL_BPS))
        assertEquals("off, exactly what it is asked", 256_000, KeyframeCap(enabled = false).effective(DashConfig.STRONG_REDUCED_BPS))
    }

    @Test
    fun `the encoder takes the governor's bitrate as the base the regulator scales, whatever the encoder chosen`() {
        val encoder = File("src/main/java/com/reau/app/dash/video/DashEncoder.kt").readText()
        val request = encoder.substringAfter("fun requestBitrate(bps: Int) {").substringBefore("}")
        assertTrue(request, "baseBps = bps" in request && "applyBitrate()" in request)
        assertTrue(encoder, "val bps = keyframeCap.effective(baseBps)" in encoder)
        assertTrue("the first ask too", "val ask = Ask(fpsHint, keyframeCap.effective(bitrateBps), iFrameIntervalSec, frame)" in encoder)
        val loop = File("src/main/java/com/reau/app/stream/VideoLoop.kt").readText()
        assertTrue(loop, "is StreamGovernor.Action.SetBitrate -> {\n                    encoder?.requestBitrate(action.bps)" in loop)
        // The one regulator of the stream goes to every encoder the loop builds, the phone's own or Android's software one ([VideoLoop.Settings.videoEncoder]).
        val build = loop.substringAfter("private fun buildEncoder(").substringBefore("return null")
        assertTrue(build, "DashEncoder(settings.frame, keyframeCap, transitions)" in build && "created.preference = settings.videoEncoder" in build)
    }

    @Test
    fun `every stream of the app has B at 256 kbps, whatever the rider's settings, and the governor gets it`() {
        assertEquals(256_000, VideoLoop.Settings().withRider(REauSettings.defaultsOf(debugBuild = false)).profileBBps)
        assertEquals(256_000, VideoLoop.Settings().withRider(REauSettings.defaultsOf(debugBuild = false).copy(streamBitrateBps = 300_000, fpsCeiling = 4)).profileBBps)
        val loop = File("src/main/java/com/reau/app/stream/VideoLoop.kt").readText()
        assertTrue("fixed, with no switch of its own", "profileBBps = profiles.reducedBps," in loop)
        assertTrue("the profiles say it", "DashConfig.STRONG_REDUCED_BPS" in File("src/main/java/com/reau/app/settings/VideoProfiles.kt").readText())
        assertTrue("the governor gets it", "profileBBitrateBps = settings.profileBBps" in loop)
    }
}
