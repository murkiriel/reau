package com.reau.app.stream

import com.reau.app.dash.DashConfig
import com.reau.app.dash.video.KeyframeCap
import com.reau.app.data.KeystoreBackedPrefsTest
import com.reau.app.service.LiveTuning
import com.reau.app.settings.REauSettings
import com.reau.app.settings.SettingsInUse
import com.reau.app.settings.SettingsStore
import com.reau.app.stream.StreamGovernor.Action
import com.reau.app.video.DashCompositor
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * "Vídeo mais leve no perfil B (experimental)" ([REauSettings.lighterProfileB], the owner's decision of 28/11/2026): profile B, the navigation's reduced tier, at its own
 * 200 kbps instead of A's bitrate, behind a switch that is on by default. With it off, the governor is the 0.4.0's: no poll asks for a bitrate. What it does with the
 * keyframe's regulator ([KeyframeCap]: the base of B is 200 kbps) and with the rebuilt encoder is here too.
 */
class LighterProfileBTest {
    private var nowMs = 0L

    private fun governor(bBps: Int?, pace: Int = 6): StreamGovernor =
        StreamGovernor(pace, bitrateCeilingBps = DashConfig.PROFILE_FULL_BPS, keyframeSec = 1, lightScreenFps = DashConfig.LIGHT_SCREEN_FPS, profileBBitrateBps = bBps)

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
    fun `the value is 200 kbps`() {
        assertEquals(200_000, DashConfig.PROFILE_REDUCED_LIGHT_BPS)
    }

    @Test
    fun `on, the encoder is asked for 200 kbps as the pace goes into B and for A's 400 again as it leaves`() {
        val (g, start) = started(DashConfig.PROFILE_REDUCED_LIGHT_BPS)
        assertEquals("the stream starts at A's bitrate", listOf(400_000), bitrates(start))
        val intoB = (1..60).flatMap { g.poll(distance = 1_450) }
        assertEquals(3, g.fps)
        assertEquals("one ask, at B's own bitrate", listOf(200_000), bitrates(intoB))
        assertTrue("the ride log says the bitrate in force: $intoB", Action.Log("bitrate 400 -> 200 kbps (profile B, lighter)") in intoB)
        val back = (1..60).flatMap { g.poll(distance = 300) }
        assertEquals(6, g.fps)
        assertEquals("one ask, back to A's", listOf(400_000), bitrates(back))
        assertTrue(Action.Log("bitrate 200 -> 400 kbps (profile A)") in back)
    }

    @Test
    fun `on, the same in the Original pace, B at 2 fps`() {
        val (g, _) = started(DashConfig.PROFILE_REDUCED_LIGHT_BPS, pace = 4)
        val intoB = (1..60).flatMap { g.poll(distance = 1_450) }
        assertEquals(2, g.fps)
        assertEquals(listOf(200_000), bitrates(intoB))
    }

    @Test
    fun `on, a light screen in B is not B's pace, so it gets A's bitrate back, and B's again after it`() {
        val (g, _) = started(DashConfig.PROFILE_REDUCED_LIGHT_BPS)
        (1..60).forEach { _ -> g.poll(distance = 1_450) }
        val light = (1..20).flatMap { g.poll(distance = 1_450, light = true) }
        assertEquals(listOf(400_000), bitrates(light))
        val after = (1..40).flatMap { g.poll(distance = 1_450) }
        assertEquals(listOf(200_000), bitrates(after))
    }

    @Test
    fun `off, the governor is the 0_4_0's, B keeps A's 400 kbps and no poll asks for a bitrate`() {
        val (g, start) = started(null)
        assertEquals(listOf(400_000), bitrates(start))
        val all = (1..60).flatMap { g.poll(distance = 1_450) } + (1..60).flatMap { g.poll(distance = 300) } + (1..20).flatMap { g.poll(distance = 1_450, light = true) }
        assertEquals(emptyList<Int>(), bitrates(all))
        assertFalse(all.any { it is Action.Log && it.line.startsWith("bitrate ") })
        assertEquals("profile A 6 fps / 400 kbps, B 3 fps / 400 kbps", g.profilesText)
    }

    @Test
    fun `the start line of the ride log says B's bitrate in force`() {
        assertEquals("profile A 6 fps / 400 kbps, B 3 fps / 200 kbps (lighter B)", governor(DashConfig.PROFILE_REDUCED_LIGHT_BPS).profilesText)
        assertEquals("profile A 4 fps / 400 kbps, B 2 fps / 200 kbps (lighter B)", governor(DashConfig.PROFILE_REDUCED_LIGHT_BPS, pace = 4).profilesText)
    }

    @Test
    fun `an encoder rebuilt while in B is built at B's 200 kbps, and at A's out of it`() {
        val (g, _) = started(DashConfig.PROFILE_REDUCED_LIGHT_BPS)
        (1..60).forEach { _ -> g.poll(distance = 1_450) }
        assertEquals(200_000, g.rebuildAction().bitrateBps)
        (1..60).forEach { _ -> g.poll(distance = 300) }
        assertEquals(400_000, g.rebuildAction().bitrateBps)
    }

    @Test
    fun `the keyframe's regulator scales B's 200 kbps as it scales A's, the base of B is 200`() {
        val cap = KeyframeCap(enabled = true)
        cap.onKeyframe(62_500) // a keyframe of 62.5 kB over the 50 kB cap: the factor goes to 0.72
        assertEquals(0.72, cap.factor, 1e-9)
        assertEquals("B, asked for 200 kbps, gets 200 x the factor", 144_000, cap.effective(DashConfig.PROFILE_REDUCED_LIGHT_BPS))
        assertEquals("A, the same factor on its 400", 288_000, cap.effective(DashConfig.PROFILE_FULL_BPS))
        assertEquals("off, exactly what it is asked", 200_000, KeyframeCap(enabled = false).effective(DashConfig.PROFILE_REDUCED_LIGHT_BPS))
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
        assertTrue(build, "DashEncoder(settings.frame, keyframeCap)" in build && "created.preference = settings.videoEncoder" in build)
    }

    @Test
    fun `the switch is on by default, stored under its own key, in the settings line, read when the stream starts`() {
        assertTrue(REauSettings().lighterProfileB)
        assertTrue(SettingsStore(KeystoreBackedPrefsTest.FakePrefs()).load().lighterProfileB)
        val prefs = KeystoreBackedPrefsTest.FakePrefs()
        SettingsStore(prefs).save(REauSettings(lighterProfileB = false))
        assertEquals(false, prefs.map["lighter_profile_b"])
        assertFalse(SettingsStore(prefs).load().lighterProfileB)
        assertTrue("lighterProfileB=true" in SettingsInUse.line(REauSettings()))
        assertTrue("lighterProfileB" in SettingsInUse.LOGGED)
        assertEquals(emptySet<LiveTuning.Step>(), LiveTuning.steps(REauSettings(), REauSettings(lighterProfileB = false)))
        assertEquals(200_000, VideoLoop.Settings().withRider(REauSettings()).profileBBps)
        assertNull(VideoLoop.Settings().withRider(REauSettings(lighterProfileB = false)).profileBBps)
        val loop = File("src/main/java/com/reau/app/stream/VideoLoop.kt").readText()
        assertTrue("the governor gets it", "profileBBitrateBps = settings.profileBBps" in loop)
    }

    @Test
    fun `the switch is on the settings screen with no now chip, in the four languages, red as an experiment`() {
        val row = File("src/main/java/com/reau/app/ui/SettingsNoDashStop.kt").readText().substringAfter("internal fun LighterProfileBSwitch(").substringBefore("/** 2 ms")
        assertTrue(row, "R.string.lighter_profile_b_title, R.string.lighter_profile_b_sub, R.string.lighter_profile_b, s.lighterProfileB, \"lighter_profile_b\") {" in row)
        assertFalse("it does not apply at once", "now = true" in row)
        assertTrue("it changes its own setting: $row", "change(s.copy(lighterProfileB = it))" in row)
        assertTrue(File("src/main/java/com/reau/app/ui/SettingsScreen.kt").readText().contains("{ LighterProfileBSwitch(s, change) },"))
        for (folder in listOf("values", "values-pt", "values-es", "values-hi")) {
            val xml = File("src/main/res/$folder/strings.xml").readText()
            val title = Regex("""<string name="lighter_profile_b_title">(.*?)</string>""").find(xml)!!.groupValues[1]
            assertTrue("$folder: $title", com.reau.app.ui.ExperimentalMark.marks(title))
            assertTrue(folder, "200 kbps" in Regex("""<string name="lighter_profile_b">(.*?)</string>""").find(xml)!!.groupValues[1])
        }
        assertEquals("Vídeo mais leve no perfil B (experimental)", Regex("""<string name="lighter_profile_b_title">(.*?)</string>""").find(File("src/main/res/values-pt/strings.xml").readText())!!.groupValues[1])
    }
}
