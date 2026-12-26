package com.reau.app.stream

import com.reau.app.dash.DashConfig
import com.reau.app.settings.REauSettings
import com.reau.app.settings.VideoPace
import com.reau.app.stream.StreamGovernor.Action
import com.reau.app.video.DashCompositor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The faster pace while Android Auto's app menu is in front: only the pace, with a hold, never over the dash's limit. */
class LightScreenTest {
    // ── the rule ───────────────────────────────────────────────────────────────────────────────────────────

    @Test
    fun `the pace goes up at once on a light screen and comes back after the hold when it stops being one`() {
        val light = LightScreen(holdMs = 500)
        assertFalse(light.update(light = false, nowMs = 0))
        assertTrue(light.update(light = true, nowMs = 1_000))
        assertTrue("held for the flicker of a read", light.update(light = false, nowMs = 1_499))
        assertFalse(light.update(light = false, nowMs = 1_500))
    }

    @Test
    fun `the menu and the other apps ask for the faster pace, the navigation and a screen not known follow the profile`() {
        assertTrue(LightScreen.wanted(com.reau.app.aa.AaScreen.MENU))
        assertTrue(LightScreen.wanted(com.reau.app.aa.AaScreen.APPS))
        assertFalse("the navigation follows the profiles", LightScreen.wanted(com.reau.app.aa.AaScreen.NAV))
        assertFalse(LightScreen.wanted(com.reau.app.aa.AaScreen.UNKNOWN))
    }

    @Test
    fun `a light screen seen again restarts the hold`() {
        val light = LightScreen(holdMs = 500)
        light.update(true, 0)
        light.update(false, 400)
        light.update(true, 450)
        assertTrue(light.update(false, 900))
        assertFalse(light.update(false, 950))
    }

    @Test
    fun `outside the navigation the pace is 6 whatever is asked above it`() {
        assertEquals(6, LightScreen.fps(light = 6))
        assertEquals("asked for more, it stays at 6", 6, LightScreen.fps(light = 8))
        assertEquals(6, LightScreen.fps(light = 30))
        assertEquals("what the heat of the start left of it", 4, LightScreen.fps(light = 4))
    }

    // ── in the governor ────────────────────────────────────────────────────────────────────────────────────

    private var nowMs = 0L
    private var acks = 0L

    private fun governor(lightFps: Int) =
        StreamGovernor(6, lightScreenFps = lightFps).also { it.start(nowMs) }

    private fun far(distance: Int) = StreamGovernor.NavSample(
        maneuverProfileEnabled = true, speedProfileEnabled = false, distanceToManeuverMeters = distance, speedKmh = null,
    )

    /** A governor in the reduced profile B (3 fps): the first verdict, the dwell after it (10 s), then a far maneuver. */
    private fun inProfileB(lightFps: Int = 6): StreamGovernor = governor(lightFps).also {
        repeat(41) { _ -> it.poll(light = false, navSample = far(1_200)) }
        it.poll(light = false, navSample = far(1_450))
    }

    private fun StreamGovernor.poll(light: Boolean, hot: Boolean = false, confirmed: Boolean = true, navSample: StreamGovernor.NavSample? = null, frames: Int = 1): List<Action> {
        nowMs += 250
        acks += frames
        return onPoll(
            StreamGovernor.Poll(
                nowMs = nowMs, compositor = DashCompositor.Stats(frames * 2, frames, 0, 0L), framesOut = frames, bytesOut = 1_000L * frames,
                lateFrames = 0, encodeNs = 0L,
                dashAcks = acks, firstFrameConfirmed = confirmed, thermalOk = !hot, lightScreen = light, navSample = navSample,
            ),
        )
    }

    private fun List<Action>.pace() = filterIsInstance<Action.SetPace>().map { it.pace.activeMs }

    @Test
    fun `on the app menu in profile B the tick goes from 333 ms to 167 ms, and back after the hold, with a line each way and no new encoder`() {
        val g = inProfileB()
        assertEquals(3, g.fps)
        val up = g.poll(light = true, navSample = far(1_450))
        assertEquals(listOf(167L), up.pace())
        assertEquals(6, g.fps)
        assertEquals(6, g.encoderFps)
        assertTrue(up.filterIsInstance<Action.Log>().any { "light screen: pace up to 6 fps" in it.line })
        var back = emptyList<Action>()
        repeat(12) { back = back + g.poll(light = false, navSample = far(1_450)) }
        assertEquals(listOf(333L), back.pace())
        assertEquals(3, g.fps)
        assertTrue(back.filterIsInstance<Action.Log>().any { "light screen: pace back to the profile's 3 fps" in it.line })
        assertTrue("the encoder is never replaced for this", (up + back).none { it is Action.Rebuild })
    }

    @Test
    fun `on the app menu in profile A nothing changes, the pace is already the 6 fps that is the most`() {
        val g = governor(lightFps = 6)
        g.poll(light = false)
        assertEquals(6, g.fps)
        val up = g.poll(light = true)
        assertEquals(6, g.fps)
        assertTrue("no new pace: $up", up.pace().isEmpty())
    }

    @Test
    fun `a light pace asked above 6 is held at 6 in the governor too, on every profile`() {
        for (asked in listOf(8, 10, 12, 30)) {
            val b = inProfileB(lightFps = asked)
            b.poll(light = true, navSample = far(1_450))
            assertEquals("asked $asked, profile B", 6, b.fps)
            val a = governor(lightFps = asked)
            a.poll(light = false)
            a.poll(light = true)
            assertEquals("asked $asked, profile A", 6, a.fps)
        }
    }

    @Test
    fun `with the option off the menu changes nothing`() {
        val g = inProfileB(lightFps = 0)
        val all = (1..8).flatMap { g.poll(light = true, navSample = far(1_450)) }
        assertEquals(3, g.fps)
        assertTrue(all.none { it is Action.Log && "light screen" in it.line })
    }

    @Test
    fun `a phone that heats up with the stream on the air keeps the menu at 6, at profile A's bitrate and never at profile B's pace`() {
        val g = StreamGovernor(6, lightScreenFps = 6, profileBBitrateBps = 256_000, bitrateCeilingBps = 512_000).also { it.start(nowMs) }
        repeat(41) { g.poll(light = false, navSample = far(1_200)) }
        val down = g.poll(light = false, navSample = far(1_450))
        assertEquals(listOf(256_000), down.filterIsInstance<Action.SetBitrate>().map { it.bps })
        val menu = g.poll(light = true, hot = true, navSample = far(1_450))
        assertEquals(6, g.fps)
        assertEquals("profile B is still 3 fps", 3, g.profileFps)
        assertEquals(listOf(512_000), menu.filterIsInstance<Action.SetBitrate>().map { it.bps })
        assertTrue(menu.filterIsInstance<Action.Log>().any { "light screen: pace up to 6 fps" in it.line })
        repeat(8) { g.poll(light = true, hot = true, navSample = far(1_450)) }
        assertEquals(6, g.fps)
    }

    @Test
    fun `the heat at the start of the stream holds the menu as it holds profile A, and no heat after it moves either`() {
        for (pace in VideoPace.entries) for (status in 0..6) {
            val settings = VideoLoop.Settings().withRider(REauSettings(videoPace = pace).sanitized(debugBuild = false))
            val g = VideoLoop.governorFor(settings, status).also { it.start(nowMs) }
            val a = ThermalCeiling.capFor(status, pace.fullFps)
            val menu = if (status >= 2) 4 else 6
            g.poll(light = false)
            assertEquals("$pace $status: the map", a, g.fps)
            g.poll(light = true, hot = true)
            assertEquals("$pace $status: the menu", menu, g.fps)
            assertTrue("never under profile A", g.fps >= g.profileFps)
        }
        val reau = REauSettings(videoPace = VideoPace.REAU).sanitized(debugBuild = false)
        val off = VideoLoop.governorFor(VideoLoop.Settings().withRider(reau).copy(lightScreenFps = 0), 0)
        off.start(nowMs)
        off.poll(light = false)
        off.poll(light = true)
        assertEquals("off stays off: the menu is the profile's 6, not the least pace", 6, off.fps)
    }

    @Test
    fun `the keyframe is every second on the map and on the menu, in both paces, started cool or hot`() {
        for (pace in VideoPace.entries) for (status in listOf(0, 2, 3)) {
            val g = VideoLoop.governorFor(VideoLoop.Settings().withRider(REauSettings(videoPace = pace).sanitized(debugBuild = false)), status).also { it.start(nowMs) }
            val stretched = pace == VideoPace.ORIGINAL && status == 0
            assertEquals("$pace $status", if (stretched) 6 else g.encoderFps, g.gopFps)
            assertEquals("$pace $status", if (stretched) 2 else 1, g.encoderKeyframeSec)
            for (light in listOf(false, true)) {
                repeat(8) { g.poll(light = light, frames = 1) }
                // A keyframe a second: asked by the clock (ten polls are 2.5 s) where the encoder's own count is not for the pace, else left to the encoder.
                val asked = (1..40).flatMap { g.poll(light = light) }.filterIsInstance<Action.RequestSync>()
                if (DashLogic.paceSyncNeeded(g.fps, g.encoderFps, g.gopFps)) {
                    assertTrue("$pace $status light=$light: $asked", asked.size in 9..10)
                } else {
                    assertTrue("$pace $status light=$light: $asked", asked.isEmpty())
                }
            }
        }
    }

    @Test
    fun `a stream built for 4 fps, the Original's, runs the menu at 6`() {
        val g = StreamGovernor(4, lightScreenFps = DashConfig.LIGHT_SCREEN_FPS).also { it.start(nowMs) }
        g.poll(light = false)
        assertEquals(4, g.fps)
        val up = g.poll(light = true)
        assertEquals(6, g.fps)
        assertEquals("the encoder stays built for 4", 4, g.encoderFps)
        assertTrue(up.none { it is Action.Rebuild || it is Action.SetBitrate })
    }

    @Test
    fun `before the dash confirms the picture the pace is the profile's whatever the screen`() {
        val g = governor(lightFps = 6)
        g.poll(light = true, confirmed = false)
        assertEquals("the start ramp: the profile's pace", 6, g.profileFps)
        val b = inProfileB()
        b.poll(light = true, confirmed = false, navSample = far(1_450))
        assertEquals("the menu does not raise B before the dash has shown a frame", 3, b.fps)
        // the light pace needs the dash to have shown a frame; once it has, the menu raises B
        b.poll(light = true, confirmed = true, navSample = far(1_450))
        assertEquals(6, b.fps)
        assertEquals(3, b.profileFps)
    }

    @Test
    fun `in profile B the menu raises the pace and leaves the bitrate alone, and profile B comes back after it`() {
        // 21/10/2026: far from the next maneuver the profile is REDUCED and the rider's menu was a 2 fps picture. Now B is 3 fps at the same 400 kbps.
        val g = inProfileB()
        assertEquals("profile B", 3, g.profileFps)
        assertEquals(3, g.fps)

        val on = g.poll(light = true, navSample = far(1_450))
        assertEquals("the menu leaves profile B's 3 fps behind", 6, g.fps)
        assertEquals(listOf(167L), on.pace())
        assertTrue("and the bitrate is not touched: $on", on.none { it is Action.SetBitrate })

        var back = emptyList<Action>()
        repeat(4) { back = back + g.poll(light = false, navSample = far(1_450)) }
        assertEquals("profile B comes back when the menu is left", 3, g.fps)
        assertEquals(listOf(333L), back.pace())
        assertTrue("with the same bitrate, and never a new encoder: $back", (on + back).none { it is Action.SetBitrate || it is Action.Rebuild })
    }

    @Test
    fun `the heat is judged against the profile's pace, never the faster one that the menu raised`() {
        // The window's thermal flag is judged against profileFps, the profile's own pace: the menu's pace took the heat at the start of the stream ([VideoLoop.governorFor]).
        val g = inProfileB()
        g.poll(light = true, navSample = far(1_450))
        assertEquals(6, g.fps)
        assertEquals(3, g.profileFps)
        assertTrue(com.reau.app.stream.ThermalCeiling.allows(status = 0, fps = g.profileFps, ceiling = 6))
        assertFalse("a moderate heat allows 4 of 6, not the 6 of the menu", com.reau.app.stream.ThermalCeiling.allows(status = 2, fps = g.fps, ceiling = 6))
        assertTrue(java.io.File("src/main/java/com/reau/app/stream/VideoLoop.kt").readText().contains("ThermalCeiling.allows(status, g.profileFps, settings.ceilingFps)"))
    }

    @Test
    fun `a window at the boosted pace is read against the boosted pace, and the stream's full pace stays 6`() {
        val g = inProfileB()
        g.poll(light = true, navSample = far(1_450))
        // One frame and a half in each 250 ms poll is too fine for the bench, so 3 frames every second poll: 6 fps sent and drawn, every window a whole one at the boosted pace.
        val all = (1..120).flatMap { i -> g.poll(light = true, frames = if (i % 2 == 0) 3 else 0, navSample = far(1_450)) }
        val lines = all.filterIsInstance<Action.Log>().map { it.line }.filter { it.startsWith("video fps") }
        assertTrue("windows at the boosted pace: $lines", lines.isNotEmpty() && lines.all { "target=6" in it && "full=true" in it })
        assertTrue("the full pace stays 6, and the window is judged at 6: $lines", lines.all { "auto=6fps [ok]" in it })
        assertTrue("and the encoder stays as built", all.none { it is Action.Rebuild } && g.encoderFps == 6 && g.profileFps == 3)
    }
}
