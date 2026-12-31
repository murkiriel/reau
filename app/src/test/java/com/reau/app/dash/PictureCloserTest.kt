package com.reau.app.dash

import com.reau.app.data.KeystoreBackedPrefsTest
import com.reau.app.settings.VideoPace
import com.reau.app.stream.VideoLoop
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** When the packet after each picture goes, and how it is switched off for good when the dash hangs with it in use. */
class PictureCloserTest {
    private var wall = 1_000_000L
    private var clock = 50_000L
    private val lines = mutableListOf<String>()
    private val prefs = KeystoreBackedPrefsTest.FakePrefs()

    private fun closer() = PictureCloser(wallMs = { wall }, clockMs = { clock }, log = { lines += it }).also { it.attach(prefs) }

    private fun pass(ms: Long) {
        wall += ms
        clock += ms
    }

    /** A packet goes out, and the dash says nothing for 10 s with its Wi-Fi joined. */
    private fun PictureCloser.goQuiet(pace: VideoPace = VideoPace.ORIGINAL) {
        wantsPacket(pace, 4)
        pass(10_000)
        silentOnJoinedWifi(10_000)
    }

    private fun PictureCloser.refused(times: Int, sighting: DashStuck.Sighting = DashStuck.Sighting.GOOD) = repeat(times) {
        pass(10_000)
        failedTry(sighting)
    }

    private fun inUse(closer: PictureCloser) = closer.wantsPacket(VideoPace.ORIGINAL, 4)

    @Test
    fun `only the Original pace, only up to 4 fps, and never once switched off`() {
        for (fps in 1..DashConfig.ORIGINAL_FULL_FPS) assertEquals(CloserState.IN_USE, CloserState.of(VideoPace.ORIGINAL, fps, false))
        for (fps in listOf(5, 6, 12)) assertEquals(CloserState.PACE_TOO_HIGH, CloserState.of(VideoPace.ORIGINAL, fps, false))
        for (fps in listOf(2, 4, 6)) assertEquals(CloserState.OTHER_PACE_PROFILE, CloserState.of(VideoPace.REAU, fps, false))
        for (pace in VideoPace.entries) assertEquals(CloserState.SWITCHED_OFF, CloserState.of(pace, 4, true))
        val closer = closer()
        assertTrue(closer.wantsPacket(VideoPace.ORIGINAL, 4))
        assertFalse(closer.wantsPacket(VideoPace.ORIGINAL, 6))
        assertFalse(closer.wantsPacket(VideoPace.REAU, 4))
    }

    @Test
    fun `a moving wallpaper and no Android Auto are at 6 fps, with no packet`() {
        val original = VideoLoop.Settings(videoPace = VideoPace.ORIGINAL, ceilingFps = 4)
        for (s in listOf(original.forMovingWallpaper(true), original.withoutAndroidAuto())) {
            assertEquals(CloserState.PACE_TOO_HIGH, CloserState.of(s.videoPace, s.ceilingFps, false))
        }
    }

    @Test
    fun `a silence with no tries refused switches nothing off`() {
        val closer = closer()
        closer.goQuiet()
        assertTrue(inUse(closer))
        assertFalse(closer.switchedOff)
    }

    @Test
    fun `the third try refused with the dash in sight switches it off for good, and the log says why`() {
        val closer = closer()
        closer.goQuiet()
        closer.refused(2)
        assertFalse(closer.switchedOff)
        closer.refused(1)
        assertTrue(closer.switchedOff)
        assertFalse(inUse(closer))
        val last = lines.last()
        assertTrue(last, last.startsWith("picture closer: switched off for good: ") && "3 tries refused with the dash in sight" in last)
    }

    @Test
    fun `the ride of the hang - a silence, a wait, tries, the projection switched off and on, more tries`() {
        val first = closer()
        first.goQuiet()
        pass(80_000)
        first.refused(2)
        assertFalse(first.switchedOff)
        // The projection off and on, or a new process: the suspicion and the count are on disk.
        val again = closer()
        again.refused(1)
        assertTrue(again.switchedOff)
        assertFalse(inUse(again))
    }

    @Test
    fun `it stays off in a new object, whatever happens then`() {
        closer().apply {
            goQuiet()
            judgedHung()
        }
        val next = closer()
        assertTrue(next.switchedOff)
        next.heard()
        next.failedTry(DashStuck.Sighting.GONE)
        assertFalse(inUse(next))
        assertTrue(closer().switchedOff)
    }

    @Test
    fun `a verdict of a hung dash confirms a suspicion, and says nothing without one`() {
        val closer = closer()
        closer.judgedHung()
        assertFalse(closer.switchedOff)
        closer.goQuiet()
        closer.judgedHung()
        assertTrue(closer.switchedOff)
    }

    @Test
    fun `a silence with no packet in use raises no suspicion`() {
        val reauPace = closer()
        reauPace.goQuiet(VideoPace.REAU)
        reauPace.refused(5)
        reauPace.judgedHung()
        assertFalse(reauPace.switchedOff)

        val longBefore = closer()
        longBefore.wantsPacket(VideoPace.ORIGINAL, 4)
        pass(10_000 + PictureCloser.USED_BEFORE_MS + 1)
        longBefore.silentOnJoinedWifi(10_000)
        longBefore.refused(5)
        assertFalse(longBefore.switchedOff)
    }

    @Test
    fun `the video held a while before the watchdog still counts as in use`() {
        val closer = closer()
        closer.wantsPacket(VideoPace.ORIGINAL, 4)
        pass(10_000 + PictureCloser.USED_BEFORE_MS)
        closer.silentOnJoinedWifi(10_000)
        closer.refused(3)
        assertTrue(closer.switchedOff)
    }

    @Test
    fun `the dash speaking again drops the suspicion`() {
        val closer = closer()
        closer.goQuiet()
        closer.refused(2)
        closer.heard()
        closer.refused(3)
        closer.judgedHung()
        assertFalse(closer.switchedOff)
        assertFalse(closer().also { it.refused(3) }.switchedOff)
    }

    @Test
    fun `the bike switched off drops it - gone from the scan as long as that takes`() {
        val closer = closer()
        closer.goQuiet()
        closer.refused(1, DashStuck.Sighting.GONE)
        pass(10_000)
        closer.failedTry(DashStuck.Sighting.GONE)
        closer.refused(3)
        assertFalse(closer.switchedOff)
    }

    @Test
    fun `a scan that misses the dash for less than that, or says nothing, keeps the count`() {
        val closer = closer()
        closer.goQuiet()
        closer.refused(2)
        pass(DashStuck.GONE_AFTER_MS - 1)
        closer.failedTry(DashStuck.Sighting.GONE)
        closer.failedTry(DashStuck.Sighting.UNKNOWN)
        assertFalse(closer.switchedOff)
        closer.refused(1)
        assertTrue(closer.switchedOff)
    }

    @Test
    fun `a try with the dash not seen at a good signal is not one of the three`() {
        val closer = closer()
        closer.goQuiet()
        closer.refused(5, DashStuck.Sighting.UNKNOWN)
        closer.refused(2)
        assertFalse(closer.switchedOff)
    }

    @Test
    fun `the suspicion lasts ten minutes`() {
        val inTime = closer()
        inTime.goQuiet()
        inTime.refused(2)
        pass(PictureCloser.SUSPICION_MS - 30_000)
        inTime.refused(1)
        assertTrue(inTime.switchedOff)

        prefs.map.clear()
        val late = closer()
        late.goQuiet()
        late.refused(2)
        pass(PictureCloser.SUSPICION_MS)
        late.refused(1)
        late.judgedHung()
        assertFalse(late.switchedOff)
    }

    @Test
    fun `the session tells it of a silence only with the Wi-Fi joined and a dash that had spoken`() {
        fun quiet(joined: Boolean, spoke: Boolean): Boolean {
            prefs.map.clear()
            val closer = closer()
            closer.wantsPacket(VideoPace.ORIGINAL, 4)
            pass(10_000)
            val session = DashSession(CoroutineScope(Dispatchers.Unconfined), networkUp = { joined }, silentDash = SilentDash(), closer = closer)
            session.noteSilentEnd(10, dashSpoke = spoke, generation = 0)
            closer.judgedHung()
            return closer.switchedOff
        }
        assertTrue(quiet(joined = true, spoke = true))
        assertFalse(quiet(joined = false, spoke = true))
        assertFalse(quiet(joined = true, spoke = false))
    }

    private fun source(path: String) = File("src/main/java/com/reau/app/$path").readText()

    @Test
    fun `it is fed by the datagrams, by the tries the app counts as the dash's and by the verdicts, and kept from the start of the process`() {
        assertTrue("silentDash.heard()\n        closer.heard()\n" in source("dash/DashSession.kt"))
        val wifi = source("dash/DashWifiManager.kt")
        val tries = wifi.substringAfter("private fun noteFailedTry(").substringBefore("\n    }\n")
        assertTrue(tries, tries.indexOf("DashStuck.refusalCounts(") in 0 until tries.indexOf("PictureCloser.shared.failedTry(look.sighting)"))
        assertTrue(tries, "if (!neverBeganToJoin()) PictureCloser.shared.failedTry(look.sighting)" in tries)
        val first = wifi.substringAfter("private fun stuckAtFirstTry(").substringBefore("\n    }\n")
        assertTrue(first, "PictureCloser.shared.failedTry(sighting)" in first)
        assertEquals(first, 2, Regex("""PictureCloser\.shared\.judgedHung\(\)""").findAll(first).count())
        val verdict = wifi.substringAfter("private fun judgeStuck(").substringBefore("\n    }\n")
        assertTrue(verdict, "PictureCloser.shared.judgedHung()" in verdict)
        val away = wifi.substringAfter("private fun forgetRefusals()").substringBefore("\n    }\n")
        assertTrue(away, "PictureCloser.shared.failedTry(DashStuck.Sighting.GONE)" in away)
        assertTrue("PictureCloser.shared.attach(getSharedPreferences(com.reau.app.dash.PictureCloser.FILE, MODE_PRIVATE))" in source("REauApp.kt"))
    }
}
