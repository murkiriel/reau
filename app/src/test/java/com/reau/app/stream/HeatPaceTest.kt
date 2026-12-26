package com.reau.app.stream

import com.reau.app.settings.REauSettings
import com.reau.app.video.DashCompositor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The heat on a RUNNING stream: above 6 frames a second (a moving wallpaper, the raised limits) the governor the loop makes follows the status poll by poll; at 6 or below nothing of it exists, and
 * the stream is the one of always, action by action.
 */
class HeatPaceTest {
    private val raised = VideoLoop.Settings().withRider(REauSettings(raisedLimits = true).sanitized(debugBuild = true))
    private val plain = VideoLoop.Settings().withRider(REauSettings().sanitized(debugBuild = true))

    /** A stream of [settings] started at [status], polled every 250 ms with the picture moving. */
    private class Running(val g: StreamGovernor) {
        var now = 0L
        private var acks = 0L
        val actions = ArrayList<StreamGovernor.Action>().apply { addAll(g.start(0)) }

        fun run(forMs: Long, status: (Long) -> Int): List<StreamGovernor.Action> {
            val from = actions.size
            val until = now + forMs
            while (now < until) {
                now += 250
                acks++
                actions += g.onPoll(
                    StreamGovernor.Poll(
                        now, DashCompositor.Stats(3, 3, 0, 0L), framesOut = 3, bytesOut = 20_000, lateFrames = 0, encodeNs = 0, dashAcks = acks,
                        firstFrameConfirmed = true, thermalStatus = status(now),
                    ),
                )
            }
            return actions.drop(from)
        }

        fun run(forMs: Long, status: Int) = run(forMs) { status }
    }

    private fun running(settings: VideoLoop.Settings, status: Int = 0) = Running(VideoLoop.governorFor(settings, status))

    private fun List<StreamGovernor.Action>.paces() = filterIsInstance<StreamGovernor.Action.SetPace>().map { it.pace.activeMs }

    private fun List<StreamGovernor.Action>.noEncoderTouched() = none { it is StreamGovernor.Action.Rebuild || it is StreamGovernor.Action.SetBitrate }

    @Test
    fun `a running stream of 12 comes down at once as the phone heats, on the same encoder and bitrate, and says so`() {
        val s = running(raised)
        s.run(5_000, 0)
        assertEquals(listOf(12, 12), listOf(s.g.fps, s.g.airFps))
        val moderate = s.run(250, 2)
        assertEquals(listOf(8, 8, 12), listOf(s.g.fps, s.g.airFps, s.g.encoderFps))
        assertEquals(listOf(125L), moderate.paces())
        assertTrue(moderate.any { it is StreamGovernor.Action.Log && it.line == "thermal moderate: pace of the running stream 12 -> 8 fps" })
        val severe = s.run(250, 3)
        assertEquals(6, s.g.fps)
        assertEquals(listOf(167L), severe.paces())
        assertTrue(moderate.noEncoderTouched() && severe.noEncoderTouched())
        assertEquals(1_024_000, s.g.activeBitrateBps)
    }

    @Test
    fun `below the encoder's rate the keyframe is still asked for every second, and the window's line says the pace on the air`() {
        val s = running(raised)
        s.run(2_000, 3)
        val minute = s.run(20_000, 3)
        assertEquals(20, minute.count { it is StreamGovernor.Action.RequestSync && it.reason == "pace" })
        val line = minute.filterIsInstance<StreamGovernor.Action.Log>().last { it.line.startsWith("video fps") }.line
        assertTrue(line, "target=6 " in line && "auto=6fps" in line)
        assertEquals("one profile 6 fps / 1024 kbps", s.g.profilesText)
    }

    @Test
    fun `it goes up only after a minute cooler, and a flickering status does not move it back and forth`() {
        val s = running(raised)
        s.run(1_000, 3)
        assertEquals(6, s.g.fps)
        assertEquals(emptyList<Long>(), s.run(HeatPace.CALM_MS, 0).paces())
        assertEquals(6, s.g.fps)
        assertEquals(listOf(83L), s.run(250, 0).paces())
        assertEquals(12, s.g.fps)
        // Between moderate and severe every 5 s, for five minutes: down once, and never up.
        val flicker = s.run(300_000) { if (it / 5_000 % 2 == 0L) 3 else 2 }
        assertEquals(listOf(167L), flicker.paces())
        // A minute of moderate after it: up to what the hottest of that minute allowed.
        s.run(HeatPace.CALM_MS + 500, 2)
        assertEquals(8, s.g.fps)
        s.run(HeatPace.CALM_MS / 2, 0)
        s.run(HeatPace.CALM_MS, 2)
        assertEquals("the calm was all above 8, so nothing more", 8, s.g.fps)
    }

    @Test
    fun `the minute's rise is to the least the status asked for in it`() {
        val heat = checkNotNull(HeatPace.of(12, 3))
        assertEquals(false, heat.update(0, 0))
        assertEquals(false, heat.update(2, 30_000))
        assertTrue(heat.update(0, HeatPace.CALM_MS))
        assertEquals(8, heat.cap)
    }

    @Test
    fun `a stream that starts hot goes up when the phone cools`() {
        val s = running(raised, status = 2)
        assertEquals(listOf(8, 8, 12), listOf(s.g.fps, s.g.airFps, s.g.encoderFps))
        s.run(HeatPace.CALM_MS + 500, 0)
        assertEquals(12, s.g.fps)
        assertEquals(listOf(6, 12), running(raised, status = 3).g.let { listOf(it.fps, it.encoderFps) })
    }

    @Test
    fun `a moving wallpaper's stream follows the heat too, profile B under it`() {
        val moving = plain.forMovingWallpaper(12, contain = true)
        val s = running(moving)
        s.run(1_000, 0)
        assertEquals(12, s.g.fps)
        s.run(250, 3)
        assertEquals(6, s.g.fps)
        assertEquals("profile A 6 fps / 1024 kbps, B ${moving.profileBFps} fps / 1024 kbps (lighter B)", s.g.profilesText)
    }

    @Test
    fun `at 6 frames a second or below nothing follows the heat - the same pace and the same actions as before, frame for frame`() {
        for (ceiling in listOf(2, 4, 6)) {
            for (base in listOf(plain.copy(ceilingFps = ceiling), raised.copy(ceilingFps = ceiling))) {
                for (start in 0..6) {
                    assertNull(HeatPace.of(ceiling, start))
                    // The governor as the loop made it before the heat was followed: the start's ceiling and no status in the polls.
                    val before = Running(
                        StreamGovernor(
                            ThermalCeiling.capFor(start, ceiling), base.clockSlowPercent, base.windowMs, base.bitrateBps, base.keyframeSec,
                            singleProfile = base.raisedLimits, lightScreenFps = base.lightScreenFps, profileBBitrateBps = base.profileBBps, reducedFpsOverride = base.profileBFps,
                        ),
                    )
                    val now = running(base, start)
                    before.run(150_000, 0)
                    now.run(150_000) { (it / 10_000 % 7).toInt() }
                    assertEquals("ceiling $ceiling, start $start", before.actions, now.actions)
                    assertEquals(before.g.fps, now.g.fps)
                    assertEquals(now.g.encoderFps, now.g.airFps)
                }
            }
        }
        assertNotNull(HeatPace.of(8, 0))
    }

    @Test
    fun `the loop gives each poll's status to its governor and paces the compositor and its line by the pace on the air`() {
        val loop = File("src/main/java/com/reau/app/stream/VideoLoop.kt").readText()
        assertTrue("val g = governorFor(settings, status)" in loop)
        assertTrue("thermalStatus = status,\n" in loop)
        assertTrue("get() = paceOnAir ?: ThermalCeiling.capFor(lastThermal, settings.ceilingFps)" in loop)
        assertTrue("burstGap(status, g.airFps)" in loop)
        assertEquals("told at the start and at every poll, gone with the stream", 3, Regex("""paceOnAir = (g\.airFps|null)\n""").findAll(loop).count())
        assertEquals(2, Regex("""compositor\.frameGapFloorMs = InputBurst\.gapMs\(g\.airFps\)""").findAll(loop).count())
    }
}
