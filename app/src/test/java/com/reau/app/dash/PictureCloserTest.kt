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
    private var boot = 900_000L
    private val lines = mutableListOf<String>()
    private val prefs = KeystoreBackedPrefsTest.FakePrefs()

    private fun closer() = PictureCloser(wallMs = { wall }, clockMs = { clock }, bootMs = { boot }, log = { lines += it }).also { it.attach(prefs) }

    private fun pass(ms: Long) {
        wall += ms
        clock += ms
        boot += ms
    }

    /** A packet goes out, and the dash says nothing for 10 s with its Wi-Fi joined. */
    private fun PictureCloser.goQuiet(pace: VideoPace = VideoPace.ORIGINAL) {
        wantsPacket(pace, 4)
        pass(10_000)
        silentOnJoinedWifi(10_000)
    }

    private fun PictureCloser.refused(times: Int, sighting: DashStuck.Sighting = DashStuck.Sighting.GOOD, everyMs: Long = 60_000) = repeat(times) {
        pass(everyMs)
        failedTry(sighting)
    }

    /** A try at each of [seconds] after the silence, which was at [start] on the wall clock. */
    private fun PictureCloser.triesAt(start: Long, sighting: DashStuck.Sighting, vararg seconds: Int) = seconds.forEach {
        pass(start + it * 1_000L - wall)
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
    fun `three tries refused with the dash in sight over two minutes switch it off for good, and the log says why`() {
        val closer = closer()
        closer.goQuiet()
        closer.refused(2)
        assertFalse(closer.switchedOff)
        closer.refused(1)
        assertTrue(closer.switchedOff)
        assertFalse(inUse(closer))
        val last = lines.last()
        assertTrue(last, last.startsWith("picture closer: switched off for good: ") && "3 tries refused with the dash in sight over 120 s" in last)
    }

    @Test
    fun `refused for less than two minutes is not enough, however many times`() {
        val closer = closer()
        closer.goQuiet()
        closer.refused(1)
        closer.refused(8, everyMs = 1_000)
        closer.refused(1, everyMs = 60_000)
        closer.refused(1, everyMs = PictureCloser.REFUSED_OVER_MS - 68_001)
        assertFalse(closer.switchedOff)
        closer.refused(1, everyMs = 1)
        assertTrue(closer.switchedOff)
    }

    @Test
    fun `a try refused more than a minute after the last one starts the count over`() {
        val near = closer()
        near.goQuiet()
        near.refused(3, everyMs = PictureWatch.GAP_MS)
        assertTrue(near.switchedOff)

        prefs.map.clear()
        val apart = closer()
        apart.goQuiet()
        apart.refused(5, everyMs = PictureWatch.GAP_MS + 1)
        assertFalse(apart.switchedOff)
    }

    @Test
    fun `the bike off and nobody asking - refused at 8 s, the projection off, back after three minutes`() {
        val closer = closer()
        closer.goQuiet()
        val start = wall
        closer.triesAt(start, DashStuck.Sighting.GOOD, 8)
        val again = closer()
        again.triesAt(start, DashStuck.Sighting.GOOD, 185, 191, 230)
        assertFalse(again.switchedOff)
    }

    @Test
    fun `30-12, the hang - refused from 76 s on, the projection switched off and on at 158 s, off for good at 198 s`() {
        val first = closer()
        first.goQuiet()
        val start = wall
        first.triesAt(start, DashStuck.Sighting.GOOD, 76, 86, 96, 106, 116, 130, 152)
        val again = closer()
        again.triesAt(start, DashStuck.Sighting.GOOD, 166)
        again.triesAt(start, DashStuck.Sighting.UNKNOWN, 174)
        again.triesAt(start, DashStuck.Sighting.GOOD, 184)
        assertFalse(again.switchedOff)
        again.triesAt(start, DashStuck.Sighting.GOOD, 198)
        assertTrue(again.switchedOff)
    }

    @Test
    fun `29-11, nine minutes away, back, refused for 96 s and then joined`() {
        val closer = closer()
        closer.goQuiet()
        val start = wall
        closer.triesAt(start, DashStuck.Sighting.GONE, 14, 32, 46, 60, 70, 88, 102, 116, 130, 140, 159, 173, 218, 263, 273, 353, 398, 443, 488, 498)
        closer.triesAt(start, DashStuck.Sighting.GOOD, 543, 555, 565, 581, 596, 611, 639)
        closer.joined()
        assertFalse(closer.switchedOff)
    }

    @Test
    fun `28-12, three requests refused at once and the dash joined at 43 s`() {
        val closer = closer()
        closer.goQuiet()
        val start = wall
        closer.triesAt(start, DashStuck.Sighting.GOOD, 10, 14, 18)
        pass(start + 43_000 - wall)
        closer.joined()
        closer.triesAt(start, DashStuck.Sighting.GOOD, 140, 150)
        assertFalse(closer.switchedOff)
    }

    @Test
    fun `filling up - the bike off for minutes, then three tries refused in 40 s`() {
        val closer = closer()
        closer.goQuiet()
        val start = wall
        closer.triesAt(start, DashStuck.Sighting.GOOD, 8)
        closer.triesAt(start, DashStuck.Sighting.GONE, 20, 35, 50, 90, 150, 240, 300)
        closer.triesAt(start, DashStuck.Sighting.GOOD, 310, 325, 350)
        assertFalse(closer.switchedOff)
    }

    @Test
    fun `04-12, the list loses the dash for short spells - the count does not reach two minutes, the verdict by the joins confirms`() {
        val closer = closer()
        closer.goQuiet()
        val start = wall
        val good = DashStuck.Sighting.GOOD
        val gone = DashStuck.Sighting.GONE
        closer.triesAt(start, good, 45)
        closer.triesAt(start, gone, 54, 73, 83)
        closer.triesAt(start, good, 89, 99, 116, 130)
        closer.triesAt(start, gone, 144, 158)
        closer.triesAt(start, good, 166, 182, 192, 227, 251, 266, 273)
        assertFalse(closer.switchedOff)
        closer.judgedHung()
        assertTrue(closer.switchedOff)
    }

    @Test
    fun `a dash gone for 20 s starts the count and its clock over, and keeps the suspicion`() {
        val closer = closer()
        closer.goQuiet()
        closer.refused(2)
        closer.refused(1, DashStuck.Sighting.GONE, everyMs = DashStuck.GONE_AFTER_MS)
        closer.refused(1)
        closer.refused(1)
        assertFalse("the count and its clock are new", closer.switchedOff)
        closer.refused(1)
        assertTrue(closer.switchedOff)
    }

    @Test
    fun `a scan that misses the dash for less than that, or says nothing, keeps the count`() {
        val closer = closer()
        closer.goQuiet()
        closer.refused(2)
        closer.refused(1, DashStuck.Sighting.GONE, everyMs = DashStuck.GONE_AFTER_MS - 1)
        closer.failedTry(DashStuck.Sighting.UNKNOWN)
        closer.refused(1, everyMs = PictureCloser.REFUSED_OVER_MS - 60_000 - DashStuck.GONE_AFTER_MS + 1)
        assertTrue(closer.switchedOff)
    }

    @Test
    fun `the dash's network got starts the count over`() {
        val closer = closer()
        closer.goQuiet()
        closer.refused(2)
        closer.joined()
        closer.refused(2)
        assertFalse(closer.switchedOff)
        closer.refused(1)
        assertTrue(closer.switchedOff)
    }

    @Test
    fun `a phone that started again or a clock that was set starts the count over`() {
        fun after(change: () -> Unit): PictureCloser {
            prefs.map.clear()
            val before = closer()
            before.goQuiet()
            before.refused(2)
            change()
            return closer().also { it.refused(1) }
        }
        assertTrue("nothing changed", after { }.switchedOff)
        assertFalse("the phone started again", after { boot = 30_000 }.switchedOff)
        assertFalse("started again, its clock past the old one", after { boot += 500_000 }.switchedOff)
        assertFalse("the clock set ahead", after { wall += 60_000 }.switchedOff)
        assertFalse("the clock set back", after { wall -= 60_000 }.switchedOff)
        assertTrue("a small correction of the clock", after { wall += PictureWatch.CLOCKS_APART_MS }.switchedOff)
    }

    @Test
    fun `a try the rider's side ended counts only as the dash gone`() {
        val good = DashStuck.Sighting.GOOD
        val gone = DashStuck.Sighting.GONE
        val unknown = DashStuck.Sighting.UNKNOWN
        assertEquals(listOf(good, gone, unknown), listOf(good, gone, unknown).map { sightingForCloser(it, riderSide = false) })
        assertEquals(listOf(null, gone, null), listOf(good, gone, unknown).map { sightingForCloser(it, riderSide = true) })
    }

    @Test
    fun `the projection switched off and on, or a new process - the suspicion and the count are on disk`() {
        closer().apply {
            goQuiet()
            refused(2)
        }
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
        pass(PictureCloser.SUSPICION_MS - 180_000)
        inTime.refused(3)
        assertTrue(inTime.switchedOff)

        prefs.map.clear()
        val late = closer()
        late.goQuiet()
        pass(PictureCloser.SUSPICION_MS - 180_000 + 1)
        late.refused(3)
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
        val told = "sightingForCloser(look.sighting, riderSide = neverBeganToJoin())?.let(PictureCloser.shared::failedTry)"
        assertTrue(tries, tries.indexOf("DashStuck.refusalCounts(") in 0 until tries.indexOf(told))
        val first = wifi.substringAfter("private fun stuckAtFirstTry(").substringBefore("\n    }\n")
        assertTrue(first, "PictureCloser.shared.failedTry(sighting)" in first)
        val verdict = wifi.substringAfter("private fun judgeStuck(").substringBefore("\n    }\n")
        assertTrue(verdict, "if (!verdict.remembered && verdict.joins > 0) PictureCloser.shared.judgedHung()" in verdict)
        assertEquals("a verdict of now, on the joins, is the one thing that confirms by itself", 1, Regex("""PictureCloser\.shared\.judgedHung\(\)""").findAll(wifi).count())
        assertTrue("if (!byTheWindow) noteFailedTry() else noteDashGone()" in wifi)
        assertTrue("if (awaitsRider()) noteDashGone()\n" in wifi)
        val gone = wifi.substringAfter("private fun noteDashGone()").substringBefore("\n    }\n")
        assertTrue(gone, "riderSide = true)?.let(PictureCloser.shared::failedTry)" in gone)
        val up = wifi.substringAfter("private fun tellTheDashIsUp(").substringBefore("\n    }\n")
        assertTrue(up, "PictureCloser.shared.joined()" in up)
        val away = wifi.substringAfter("private fun forgetRefusals()").substringBefore("\n    }\n")
        assertTrue(away, "PictureCloser.shared.failedTry(DashStuck.Sighting.GONE)" in away)
        assertTrue("PictureCloser.shared.attach(getSharedPreferences(com.reau.app.dash.PictureCloser.FILE, MODE_PRIVATE))" in source("REauApp.kt"))
        // Switched off for good is written at once: the process may not last.
        assertTrue("prefs?.edit(commit = true) {" in source("dash/PictureCloser.kt"))
    }
}
