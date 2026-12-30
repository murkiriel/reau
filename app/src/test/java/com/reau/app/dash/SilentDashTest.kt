package com.reau.app.dash

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.File

/**
 * The rider's notices for a dash that does not answer (ride log of 23/11/2026 08:05: 86 s of silence on a joined network). A silent dash is told after
 * three sessions within 5 minutes that end with no word from it while the phone's network to it is joined and the dash had spoken before in the projection,
 * or after two within a minute (ride log of 04/12/2026: two silences 14 s apart, 5 s of picture between them); the ordinary ignition (the Wi-Fi goes away)
 * and a dash still starting up are not it. And the notice that another app holds the dash's port comes once for an episode, not at every try.
 */
class SilentDashTest {
    @get:Rule val phonePorts = PhonePortsRule()

    private val told = mutableListOf<Boolean>()
    private var now = 0L
    private val silent = SilentDash(clock = { now }).also { it.notice = { tell -> told += tell } }

    /** A silent end 70 s after the last one: slower than the quick rule, so that only three within 5 minutes can tell. */
    private fun silentEnd(joined: Boolean = true, spoke: Boolean = true): SilentDash.Verdict {
        now += APART_MS
        return silent.silentEnd(wifiJoined = joined, dashSpoke = spoke)
    }

    /** A silent end at [atMs] of the test's clock. */
    private fun silentEndAt(atMs: Long): SilentDash.Verdict {
        now = atMs
        return silent.silentEnd(wifiJoined = true, dashSpoke = true)
    }

    private companion object {
        const val APART_MS = 70_000L
    }

    // ── The silent dash ─────────────────────────────────────────────────────────────────────────────────

    @Test
    fun `the third silent session in a row with the Wi-Fi joined tells the rider, the first two do not`() {
        assertEquals(SilentDash.Verdict.NONE, silentEnd())
        assertEquals(SilentDash.Verdict.NONE, silentEnd())
        assertTrue("nothing told yet", told.isEmpty())
        assertEquals(SilentDash.Verdict.TELL, silentEnd())
        assertEquals(listOf(true), told)
        assertEquals(3, SilentDash.TELL_AT)
    }

    @Test
    fun `an episode is told once, not at every session after the third`() {
        repeat(3) { silentEnd() }
        repeat(4) { assertEquals(SilentDash.Verdict.NONE, silentEnd()) }
        assertEquals(listOf(true), told)
    }

    @Test
    fun `the ordinary ignition, the dash's Wi-Fi gone when the session ends, never counts`() {
        repeat(10) { assertEquals(SilentDash.Verdict.NONE, silentEnd(joined = false)) }
        assertTrue(told.isEmpty())
        assertEquals(0, silent.silentRun())
    }

    @Test
    fun `a dash that has not spoken in this projection, still starting up, never counts`() {
        repeat(10) { assertEquals(SilentDash.Verdict.NONE, silentEnd(spoke = false)) }
        assertTrue(told.isEmpty())
    }

    @Test
    fun `a session that ends with the network gone breaks the run, the count starts again`() {
        silentEnd()
        silentEnd()
        silentEnd(joined = false)
        assertEquals(0, silent.silentRun())
        silentEnd()
        assertEquals("two more are not three in a row", SilentDash.Verdict.NONE, silentEnd())
        assertTrue(told.isEmpty())
    }

    @Test
    fun `the network falling or a new attempt ends the run and takes the notice away`() {
        repeat(3) { silentEnd() }
        silent.reset()
        assertEquals(listOf(true, false), told)
        assertEquals(0, silent.silentRun())
        // A new episode is told again.
        repeat(3) { silentEnd() }
        assertEquals(listOf(true, false, true), told)
    }

    @Test
    fun `a reset with no notice up says nothing`() {
        silentEnd()
        silent.reset()
        silent.reset()
        assertTrue(told.isEmpty())
    }

    @Test
    fun `the log line says the silence, the joined Wi-Fi and the count, with no name`() {
        assertEquals(
            "the dash has been silent 86 s while its Wi-Fi is still joined (session 2 of the run; the rider is told at 2 within 60 s or 3 within 5 min)",
            SilentDash.line(86, 2),
        )
    }

    // ── The run is counted in time, not by STREAMING (ride log of 04/12/2026) ───────────────────────────

    @Test
    fun `two silent sessions 14 s apart, with 5 s of picture between them, tell the rider at the second`() {
        assertEquals(SilentDash.Verdict.NONE, silentEndAt(0))
        silent.steady(5_400)
        assertEquals("5 s of STREAMING is not talking again", 1, silent.silentRun())
        assertEquals(SilentDash.Verdict.TELL, silentEndAt(14_000))
        assertEquals(listOf(true), told)
    }

    @Test
    fun `two within a minute tell, and the minute counts to the millisecond`() {
        silentEndAt(0)
        assertEquals(SilentDash.Verdict.TELL, silentEndAt(60_000))
        val late = SilentDash(clock = { now })
        now = 0
        late.silentEnd(wifiJoined = true, dashSpoke = true)
        now = 60_001
        assertEquals("a minute and a millisecond apart is not quick", SilentDash.Verdict.NONE, late.silentEnd(wifiJoined = true, dashSpoke = true))
    }

    @Test
    fun `three within five minutes tell, and the five minutes count to the millisecond`() {
        silentEndAt(0)
        assertEquals(SilentDash.Verdict.NONE, silentEndAt(120_000))
        assertEquals(SilentDash.Verdict.TELL, silentEndAt(300_000))
        val late = SilentDash(clock = { now })
        now = 0
        late.silentEnd(wifiJoined = true, dashSpoke = true)
        now = 120_000
        late.silentEnd(wifiJoined = true, dashSpoke = true)
        now = 300_001
        assertEquals("the first is 5 min and a millisecond old: gone", SilentDash.Verdict.NONE, late.silentEnd(wifiJoined = true, dashSpoke = true))
        assertEquals(2, late.silentRun())
    }

    @Test
    fun `silent sessions farther apart than the window never add up, hours of ride in between`() {
        repeat(20) { assertEquals(SilentDash.Verdict.NONE, silentEndAt(it * 400_000L)) }
        assertTrue(told.isEmpty())
        assertEquals(1, silent.silentRun())
    }

    @Test
    fun `a dash that streams for 30 s is talking again, the next silence is the first of a new run, and the notice goes`() {
        silentEndAt(0)
        silent.steady(29_999)
        assertEquals("29 s 999 ms is not yet", 1, silent.silentRun())
        silent.steady(30_000)
        assertEquals(0, silent.silentRun())
        assertEquals(SilentDash.Verdict.NONE, silentEndAt(10_000))
        assertTrue(told.isEmpty())
        // The notice told goes at the same moment.
        silentEndAt(20_000)
        assertEquals(listOf(true), told)
        silent.steady(30_000)
        assertEquals(listOf(true, false), told)
    }

    @Test
    fun `a notice told stays up while the dash streams for less than 30 s between silences`() {
        silentEndAt(0)
        silentEndAt(14_000)
        silent.steady(8_000)
        silentEndAt(40_000)
        assertEquals("told once for the run, not again at the third", listOf(true), told)
    }

    @Test
    fun `the numbers are the ones of the ride`() {
        assertEquals(3, SilentDash.TELL_AT)
        assertEquals(300_000L, SilentDash.WINDOW_MS)
        assertEquals(2, SilentDash.QUICK_TELL_AT)
        assertEquals(60_000L, SilentDash.QUICK_WINDOW_MS)
        assertEquals(30_000L, SilentDash.STEADY_MS)
    }

    // ── The rider's Desligar and Ligar with the dash still mute (ride of 05/12/2026) ─────────────────────

    /** The dash was told mute, then the rider's Desligar and Ligar: both reset the run, and the new projection has heard nothing from the dash. */
    private fun toldThenOffAndOn() {
        repeat(3) { silentEnd() }
        silent.reset() // Desligar
        silent.reset() // Ligar
        told.clear()
    }

    @Test
    fun `mute, off, on, still mute - told again by the same numbers, once in the projection`() {
        toldThenOffAndOn()
        assertEquals("one session is still a hiccup", SilentDash.Verdict.NONE, silentEnd(spoke = false))
        assertEquals(SilentDash.Verdict.NONE, silentEnd(spoke = false))
        assertEquals(SilentDash.Verdict.TELL, silentEnd(spoke = false))
        repeat(10) { assertEquals(SilentDash.Verdict.NONE, silentEnd(spoke = false)) }
        assertEquals(listOf(true), told)
        // And again after a second Desligar and Ligar (the ride had two).
        silent.reset()
        silent.reset()
        repeat(3) { silentEnd(spoke = false) }
        assertEquals(listOf(true, false, true), told)
    }

    @Test
    fun `a dash that answered in between is not warned about before it speaks in the new projection`() {
        repeat(3) { silentEnd() }
        silent.heard()
        silent.reset()
        told.clear()
        repeat(10) { assertEquals(SilentDash.Verdict.NONE, silentEnd(spoke = false)) }
        assertTrue(told.isEmpty())
    }

    @Test
    fun `a run that never told the rider leaves nothing for the next projection`() {
        silentEnd()
        silentEnd()
        silent.reset()
        repeat(10) { assertEquals(SilentDash.Verdict.NONE, silentEnd(spoke = false)) }
        assertTrue(told.isEmpty())
    }

    @Test
    fun `the bike off or the phone's Wi-Fi off after the notice forgets the mute dash`() {
        repeat(3) { silentEnd() }
        silent.lost()
        told.clear()
        repeat(10) { assertEquals(SilentDash.Verdict.NONE, silentEnd(spoke = false)) }
        assertTrue(told.isEmpty())
        toldThenOffAndOn()
        silentEnd(joined = false, spoke = false)
        repeat(10) { assertEquals(SilentDash.Verdict.NONE, silentEnd(spoke = false)) }
        assertTrue(told.isEmpty())
    }

    @Test
    fun `the mute dash is remembered for 30 min after its last silent session, to the millisecond`() {
        for ((later, verdict) in listOf(SilentDash.CARRY_MS to SilentDash.Verdict.TELL, SilentDash.CARRY_MS + 1 to SilentDash.Verdict.NONE)) {
            silent.lost()
            toldThenOffAndOn()
            now += later
            silent.silentEnd(wifiJoined = true, dashSpoke = false)
            assertEquals(verdict, silent.silentEnd(wifiJoined = true, dashSpoke = false))
        }
        assertEquals(1_800_000L, SilentDash.CARRY_MS)
    }

    @Test
    fun `each silent session of the new projection keeps the mute dash remembered`() {
        toldThenOffAndOn()
        now += SilentDash.CARRY_MS - APART_MS
        silentEnd(spoke = false)
        silent.reset()
        now += SilentDash.CARRY_MS - APART_MS
        silentEnd(spoke = false)
        assertEquals(1, silent.silentRun())
    }

    @Test
    fun `a datagram the session receives forgets the mute dash`() {
        val s = session(networkUp = true)
        toldThenOffAndOn()
        s.receivePacket(ByteArray(0), DashSocket())
        repeat(10) { now += APART_MS; s.noteSilentEnd(15, dashSpoke = false, generation = 0) }
        assertTrue(told.isEmpty())
    }

    // ── Another app holds the port ──────────────────────────────────────────────────────────────────────

    @Test
    fun `the port taken is told at the first try, and not at the retries 2 4 8 16 and 30 s apart`() {
        val notice = TakenNotice()
        assertEquals(TakenNotice.Edge.SHOW, notice.link(taken = true, ready = false))
        // The machine goes to CONNECTING and back to TAKEN at every retry: the other links leave the notice alone.
        repeat(5) {
            assertEquals(TakenNotice.Edge.NONE, notice.link(taken = false, ready = false))
            assertEquals(TakenNotice.Edge.NONE, notice.link(taken = true, ready = false))
        }
    }

    @Test
    fun `when REau connects the notice goes, and a later taking is a new episode`() {
        val notice = TakenNotice()
        notice.link(taken = true, ready = false)
        assertEquals(TakenNotice.Edge.CLEAR, notice.link(taken = false, ready = true))
        assertEquals("ready again: nothing to take away", TakenNotice.Edge.NONE, notice.link(taken = false, ready = true))
        assertEquals(TakenNotice.Edge.SHOW, notice.link(taken = true, ready = false))
    }

    @Test
    fun `a dash that connects without having been taken asks for nothing`() {
        assertEquals(TakenNotice.Edge.NONE, TakenNotice().link(taken = false, ready = true))
    }

    @Test
    fun `the end of the projection takes a notice away once, and only if one is up`() {
        val notice = TakenNotice()
        assertFalse(notice.end())
        notice.link(taken = true, ready = false)
        assertTrue(notice.end())
        assertFalse(notice.end())
        assertEquals("told again in the next projection", TakenNotice.Edge.SHOW, notice.link(taken = true, ready = false))
    }

    // ── In the session ──────────────────────────────────────────────────────────────────────────────────

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @After
    fun tearDown() = scope.cancel()

    private fun session(networkUp: Boolean) = DashSession(scope, networkUp = { networkUp }, silentDash = silent)

    @Test
    fun `the session counts a silent end only with the network joined, and tells at the third`() {
        val s = session(networkUp = true)
        s.noteSilentEnd(30, dashSpoke = true, generation = 0)
        now += APART_MS
        s.noteSilentEnd(30, dashSpoke = true, generation = 0)
        assertTrue(told.isEmpty())
        now += APART_MS
        s.noteSilentEnd(30, dashSpoke = true, generation = 0)
        assertEquals(listOf(true), told)
    }

    @Test
    fun `a session whose network is gone counts nothing`() {
        val gone = session(networkUp = false)
        repeat(5) { now += APART_MS; gone.noteSilentEnd(30, dashSpoke = true, generation = 0) }
        assertEquals(0, silent.silentRun())
        assertTrue(told.isEmpty())
    }

    @Test
    fun `a failure that is not a silent one ends the run, a silent one noted just before it does not`() {
        val other = session(networkUp = true)
        silentEnd()
        silentEnd()
        other.fail("Lost connection to dash — socket error: Socket closed")
        assertEquals("another kind of end: the run starts over", 0, silent.silentRun())

        val s = session(networkUp = true)
        s.noteSilentEnd(30, dashSpoke = true, generation = 0)
        s.fail("Dash stopped responding — connection lost")
        assertEquals("the silent end keeps its place in the run", 1, silent.silentRun())
    }

    // ── The wiring, read from the source ────────────────────────────────────────────────────────────────

    private val dir = "src/main/java/com/reau/app/"
    private val sessionSource = File(dir + "dash/DashSession.kt").readText()

    @Test
    fun `the RX watchdog and the auth wait with no packet note the silent end before they fail the session`() {
        val rx = sessionSource.substringAfter("if (rxSilenceFails(_state.value").substringBefore("break")
        assertTrue(rx.indexOf("noteSilentEnd(silent, dashSpoke = true, mine)") in 0 until rx.indexOf("fail(\"Dash stopped responding"))
        val auth = sessionSource.substringAfter("if (!authConfirmed) {").substringBefore("authTimeoutReason(")
        assertTrue(auth.contains("noteSilentAuthEnd(mine)"))
        val silentAuth = sessionSource.substringAfter("private fun noteSilentAuthEnd(mine: Int)").substringBefore("\n    }\n")
        assertTrue("only with not a single packet", silentAuth.contains("if (lastRxMs != 0L) return"))
        assertTrue("the dash must have spoken before in this projection", silentAuth.contains("dashSpoke = DashHeard.agoMs(now) != null"))
    }

    @Test
    fun `a steady stream, a new attempt and a loss of the network end the run, and reaching STREAMING alone does not`() {
        assertFalse(sessionSource.substringAfter("fun startStreaming()").substringBefore("TimeToPicture").contains("silentDash.reset()"))
        val heartbeat = sessionSource.substringAfter("private fun launchStatusHeartbeat(").substringBefore("rxSilenceFails(_state.value")
        assertTrue(heartbeat.contains("noteSteadyStream()"))
        val steady = sessionSource.substringAfter("private fun noteSteadyStream()").substringBefore("\n    }\n")
        assertTrue("only while STREAMING, with the dash heard now and the video not held, and it never throws into the heartbeat",
            steady.contains("val talking = heard && !silenceHold.paused") && steady.contains("if (_state.value == DashState.STREAMING && since > 0L && talking) runCatching { silentDash.steady(now - since) }"))
        val wifi = File(dir + "dash/DashWifiManager.kt").readText()
        assertTrue(wifi.substringAfter("fun connect(ssid: String").substringBefore("requestNetwork()").contains("SilentDash.shared.reset()"))
        assertTrue(wifi.substringAfter("private fun bikeLost(lost: Network)").substringBefore("scheduleReconnect()").contains("SilentDash.shared.lost()"))
    }

    @Test
    fun `the service tells in the alert channel and takes the notices away with the projection`() {
        val service = File(dir + "service/ProjectionService.kt").readText()
        assertTrue(service.contains("ProjectionNotification.showDashSilent(this)"))
        assertTrue(service.contains("ProjectionNotification.clearDashSilent(this)"))
        assertTrue(service.contains("ProjectionNotification.showDashTaken(this)"))
        val release = service.substringAfter("override fun release() {").substringBefore("deviceLook = null")
        assertTrue(release.contains("SilentDash.shared.reset()"))
        assertTrue(release.contains("if (taken.end()) ProjectionNotification.clearDashTaken(this@ProjectionService)"))
        val notification = File(dir + "service/ProjectionNotification.kt").readText()
        for (shown in listOf("ID_DASH_TAKEN, R.string.notif_title_dash_taken, R.string.notif_text_dash_taken_alert", "ID_DASH_SILENT, R.string.notif_title_dash_silent, R.string.notif_text_dash_silent")) {
            assertTrue(shown, notification.contains(shown))
        }
        assertTrue("the alert channel, with sound", notification.substringAfter("private fun showAlert(").contains("Notification.Builder(context, ALERT_CHANNEL_ID)"))
    }
}
