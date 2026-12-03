package com.reau.app.stream

import com.reau.app.dash.DashConfig
import com.reau.app.dash.video.KeyframeCap
import com.reau.app.dash.video.LightVideo
import com.reau.app.data.KeystoreBackedPrefsTest
import com.reau.app.settings.REauSettings
import com.reau.app.settings.SettingsInUse
import com.reau.app.settings.SettingsStore
import com.reau.app.stream.StreamGovernor.Action
import com.reau.app.video.DashCompositor
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The debug build's test "Lighter video: 200/100 kbps" (the owner's decision of 02/12/2026): with the switch on the encoder is asked for 200 kbps in profile A and 100 kbps in B, in
 * place of 400 and 200, at the start, at the change between A and B while the stream runs and under the keyframe's regulator, for either encoder; the floor of bits a frame does not raise
 * it; a release ignores whatever is stored; the ride log says it. With the switch off nothing changes.
 */
class LightVideoTest {
    private var nowMs = 0L

    private fun governor(light: Boolean, pace: Int = 6): StreamGovernor {
        val settings = VideoLoop.Settings().withRider(REauSettings(lightVideo = light, fpsCeiling = pace))
        return StreamGovernor(
            pace, bitrateCeilingBps = settings.bitrateBps, keyframeSec = 1, lightScreenFps = DashConfig.LIGHT_SCREEN_FPS,
            profileBBitrateBps = settings.profileBBps, lightVideo = settings.lightVideo,
        )
    }

    private fun StreamGovernor.poll(distance: Int): List<Action> {
        nowMs += 250
        return onPoll(
            StreamGovernor.Poll(
                nowMs = nowMs,
                compositor = DashCompositor.Stats(sourceFrames = 2, drawn = 1, repeated = 0, composeNs = 2_000_000L, tickWaitsMs = emptyList()),
                framesOut = 1, bytesOut = 1_000L, lateFrames = 0, encodeNs = 8_000_000L, dashAcks = 0L, firstFrameConfirmed = true,
                navSample = StreamGovernor.NavSample(maneuverProfileEnabled = true, speedProfileEnabled = false, distanceToManeuverMeters = distance, speedKmh = null),
                lightScreen = false,
            ),
        ).filterNot { it is Action.Stats }
    }

    private fun started(light: Boolean, pace: Int = 6): Pair<StreamGovernor, List<Action>> {
        val g = governor(light, pace)
        return g to (g.start(nowMs) + (1..43).flatMap { g.poll(distance = 1_200) })
    }

    private fun bitrates(actions: List<Action>) = actions.filterIsInstance<Action.SetBitrate>().map { it.bps }

    // ── the effective rate ─────────────────────────────────────────────────────────────────────────────

    @Test
    fun `on, the stream's settings ask 200 kbps in A and 100 in B, off they ask 400 and 200`() {
        val on = VideoLoop.Settings().withRider(REauSettings(lightVideo = true))
        assertEquals(listOf(200_000, 100_000, true), listOf(on.bitrateBps, on.profileBBps, on.lightVideo))
        val off = VideoLoop.Settings().withRider(REauSettings(lightVideo = false))
        assertEquals(listOf(400_000, 200_000, false), listOf(off.bitrateBps, off.profileBBps, off.lightVideo))
        assertEquals(listOf(200_000, 100_000), listOf(LightVideo.FULL_BPS, LightVideo.REDUCED_BPS))
    }

    @Test
    fun `on, profile A is asked 200 kbps even where the floor of bits a frame would raise it, off the floor holds`() {
        val floor = DashLogic.effectiveActiveBitrate(LightVideo.FULL_BPS, 6)
        assertTrue("the floor alone raises 200 kbps at 6 fps: $floor", floor > LightVideo.FULL_BPS)
        assertEquals(200_000, governor(light = true).activeBitrateBps)
        assertEquals(200_000, governor(light = true, pace = 4).activeBitrateBps)
        assertEquals("the floor of the same ceiling, with the test off", floor, StreamGovernor(6, bitrateCeilingBps = LightVideo.FULL_BPS).activeBitrateBps)
        assertEquals(400_000, governor(light = false).activeBitrateBps)
    }

    @Test
    fun `on, the stream starts at 200 kbps and the encoder is asked 100 as the pace goes into B and 200 again as it leaves`() {
        val (g, start) = started(light = true)
        assertEquals("the stream starts at A's 200", listOf(200_000), bitrates(start))
        val intoB = (1..60).flatMap { g.poll(distance = 1_450) }
        assertEquals(3, g.fps)
        assertEquals("one ask, at B's 100", listOf(100_000), bitrates(intoB))
        assertTrue("the ride log says it: $intoB", Action.Log("bitrate 200 -> 100 kbps (profile B, lighter)") in intoB)
        val back = (1..60).flatMap { g.poll(distance = 300) }
        assertEquals(6, g.fps)
        assertEquals(listOf(200_000), bitrates(back))
    }

    @Test
    fun `off, the same stream is the one it was, 400 kbps and 200 in B`() {
        val (g, start) = started(light = false)
        assertEquals(listOf(400_000), bitrates(start))
        assertEquals(listOf(200_000), bitrates((1..60).flatMap { g.poll(distance = 1_450) }))
    }

    @Test
    fun `the keyframe's regulator multiplies on top of the 200 and the 100`() {
        val cap = KeyframeCap(enabled = true)
        assertEquals("at 1.0 the rates are exactly the ones asked", 200_000, cap.effective(LightVideo.FULL_BPS))
        assertEquals(100_000, cap.effective(LightVideo.REDUCED_BPS))
        // A keyframe of 73 kB, over the 50 kB cap: the factor goes to 0.9 x 50 / 73 = 0.6164 and the rates asked are the 200 and the 100 times it, rounded as the code does.
        val change = cap.onKeyframe(73_000)
        assertNotNull(change)
        assertEquals(0.9 * 50_000 / 73_000, cap.factor, 1e-9)
        assertEquals("200 kbps x 0.6164 = 123287.67, rounded", 123_288, cap.effective(LightVideo.FULL_BPS))
        assertEquals("100 kbps x 0.6164 = 61643.84, rounded", 61_644, cap.effective(LightVideo.REDUCED_BPS))
        assertEquals("keyframe cap: IDR of 73000 B over the 50000 B cap -> bitrate 123 kbps (idrcap=0.62)", KeyframeCap.changeLine(change!!, cap.effective(LightVideo.FULL_BPS)))
        val src = File("src/main/java/com/reau/app/dash/video/DashEncoder.kt").readText()
        assertTrue("the encoder is built from the regulator's effective rate of what it is given", src.contains("keyframeCap.effective(bitrateBps)"))
        // The path of the live asks: the profile's change (requestBitrate) and the regulator's both go through applyBitrate, which multiplies the base by the factor in force.
        val request = src.substringAfter("fun requestBitrate(bps: Int) {").substringBefore("}")
        assertTrue(request, "baseBps = bps" in request && "applyBitrate()" in request)
        assertTrue("the regulator's change goes through applyBitrate", src.substringAfter("private fun regulateKeyframe(").substringBefore("\n    }").contains("applyBitrate()"))
        assertTrue("applyBitrate asks the base times the factor", src.substringAfter("private fun applyBitrate(): Int {").substringBefore("return bps").contains("val bps = keyframeCap.effective(baseBps)"))
        assertTrue("and the rate asked again after the start is the one in force then, not the one configured", src.substringAfter("private fun askRateAgain(").substringBefore(".onSuccess").contains("val bps = keyframeCap.effective(baseBps)"))
    }

    @Test
    fun `a rebuilt encoder is given the rate in force, and the profiles' text says the light video`() {
        val (g, _) = started(light = true)
        val rebuild = g.rebuildAction()
        assertEquals(200_000, rebuild.bitrateBps)
        assertEquals("profile A 6 fps / 200 kbps, B 3 fps / 100 kbps (lighter B), ${LightVideo.TEXT}", g.profilesText)
        assertEquals("profile A 6 fps / 400 kbps, B 3 fps / 200 kbps (lighter B)", governor(light = false).profilesText)
    }

    // ── the setting and the build ──────────────────────────────────────────────────────────────────────

    @Test
    fun `it is off from the factory, kept in the store, and a release ignores whatever is stored`() {
        assertFalse(REauSettings().lightVideo)
        val prefs = KeystoreBackedPrefsTest.FakePrefs()
        SettingsStore(prefs).save(REauSettings(lightVideo = true))
        assertTrue(SettingsStore(prefs).load().lightVideo)
        assertFalse(SettingsStore(KeystoreBackedPrefsTest.FakePrefs()).load().lightVideo)
        val on = REauSettings(lightVideo = true)
        assertTrue(on.lightVideoInUse(debugBuild = true))
        assertFalse("a release does not take it", on.lightVideoInUse(debugBuild = false))
        assertTrue(on.sanitized(debugBuild = true).lightVideo)
        assertFalse("a release stores and uses false", on.sanitized(debugBuild = false).lightVideo)
        // The stream a release builds from the stored on value asks for the rates of the app.
        val release = VideoLoop.Settings().withRider(on.sanitized(debugBuild = false))
        assertEquals(listOf(400_000, 200_000, false), listOf(release.bitrateBps, release.profileBBps, release.lightVideo))
    }

    @Test
    fun `the row is only in a debug build, and the settings line of the ride log carries its name`() {
        assertNull(lightRow(debugBuild = false))
        assertNotNull(lightRow(debugBuild = true))
        assertTrue("lightVideo" in SettingsInUse.LOGGED)
        assertTrue(" lightVideo=false " in SettingsInUse.line(REauSettings()))
        assertEquals(listOf("lightVideo: false -> true"), REauSettings().changesTo(REauSettings(lightVideo = true)))
        val screen = File("src/main/java/com/reau/app/ui/SettingsScreen.kt").readText()
        assertTrue(screen.indexOf("videoEncoderRow(s, change),") in 0 until screen.indexOf("lightVideoRow(s, change),"))
        val row = File("src/main/java/com/reau/app/ui/SettingsNoDashStop.kt").readText().substringAfter("internal fun LightVideoSwitch(")
        assertTrue(row, "R.string.light_video_title, R.string.light_video_sub, R.string.light_video, s.lightVideo, \"light_video\"" in row)
        assertTrue(row, "change(s.copy(lightVideo = it))" in row)
        assertFalse("not an immediate change: it counts from the next stream", "now = true" in row.substringBefore("internal fun lightVideoRow"))
    }

    private fun lightRow(debugBuild: Boolean) = com.reau.app.ui.lightVideoRow(REauSettings(), {}, debugBuild)

    // ── the ride log ───────────────────────────────────────────────────────────────────────────────────

    @Test
    fun `the lines say light video 200 over 100 kbps, debug switch, only when it is on`() {
        assertEquals("light video 200/100 kbps (debug switch)", LightVideo.TEXT)
        assertEquals(", light video 200/100 kbps (debug switch)", LightVideo.suffix(true))
        assertEquals("", LightVideo.suffix(false))
        assertEquals("encoder rate asked again after start: 200 kbps (light video 200/100 kbps (debug switch))", LightVideo.reaskLine(200_000))
        val encoder = File("src/main/java/com/reau/app/dash/video/DashEncoder.kt").readText()
        assertTrue(encoder.contains("+ LightVideo.suffix(lightVideo)"))
        val loop = File("src/main/java/com/reau/app/stream/VideoLoop.kt").readText()
        assertTrue(loop.contains("clock \${settings.clockSlowPercent}% slow\${LightVideo.suffix(settings.lightVideo)}"))
        assertTrue(loop.contains("created.lightVideo = settings.lightVideo"))
        assertTrue("the stream takes the switch as the build allows it, never the stored value", loop.contains("val light = rider.lightVideoInUse()"))
        assertTrue("the governor of the stream is given the switch", loop.contains("profileBBitrateBps = settings.profileBBps, lightVideo = settings.lightVideo,"))
    }

    @Test
    fun `with the test on the rate is asked again right after the codec starts, after the output is being drained`() {
        val encoder = File("src/main/java/com/reau/app/dash/video/DashEncoder.kt").readText()
        val start = encoder.substringAfter("private fun startCodec(").substringBefore("/** With the light video test on")
        assertTrue(start, start.indexOf("c.start()") in 0 until start.indexOf("if (lightVideo) askRateAgain(c)"))
        assertTrue(start, start.indexOf(".also { it.start() }") in 0 until start.indexOf("if (lightVideo) askRateAgain(c)"))
        assertTrue("the rate asked again is the one the codec was configured with, not a number", encoder.contains("putInt(MediaCodec.PARAMETER_KEY_VIDEO_BITRATE, bps) }) }\n            .onSuccess"))
    }
}
