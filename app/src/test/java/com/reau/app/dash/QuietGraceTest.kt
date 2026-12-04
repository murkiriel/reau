package com.reau.app.dash

import com.reau.app.aa.AaLinkState
import com.reau.app.service.DashLink
import com.reau.app.service.ProjectionController
import com.reau.app.service.ProjectionEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The wait that follows the loss of a dash that went quiet with its Wi-Fi joined ([QuietGrace]), over the two real sequences of 04/12/2026: the afternoon (last datagram 16:22:04,3, the
 * session ended by the watchdog at +10,7 s, its Wi-Fi gone at +26 s, the dash restarted itself about +56 s and its Wi-Fi was back in the list at +89 s, joined at the first request) and the
 * morning (last datagram 08:56:59,3, the Wi-Fi gone at +17,8 s and back at +49 s, refusing every join until the ignition).
 */
class QuietGraceTest {
    private var now = 0L
    private val grace = QuietGrace { now }

    /** The dash last spoke at 10 000 ms of the clock (any origin). */
    private val lastRx = 10_000L

    private fun at(afterLastDatagramMs: Long) {
        now = lastRx + afterLastDatagramMs
    }

    @Test
    fun `the afternoon of 04 12 the wait holds the connection, the Wi-Fi's loss and its return, and ends 75 s after the last datagram`() {
        at(10_700) // 16:22:15,03: the watchdog ended the session
        assertEquals(QuietGrace.Begin.WAIT, grace.begin(lastRx))
        assertEquals(64_300L, grace.remainingMs())
        at(12_950) // 16:22:17,25: the connection the app made then, with the burst of authentication that was not answered
        assertEquals("held: no connect", 62_050L, grace.remainingMs())
        at(26_000) // 16:22:30,29: the Wi-Fi of the dash goes away
        assertEquals("the request for the network that follows is held", 49_000L, grace.remainingMs())
        at(56_000) // the dash restarts itself, about 16:23:00
        assertTrue(grace.remainingMs() > 0)
        at(74_999)
        assertEquals(1L, grace.remainingMs())
        assertNull("not over yet: nothing to say", grace.takeEnded())
        at(75_000)
        assertEquals(0L, grace.remainingMs())
        assertEquals("the wait lasted from the end of the session to the 75th second", 64_300L, grace.takeEnded())
        assertNull("said once", grace.takeEnded())
    }

    @Test
    fun `the morning of 04 12 the dash's Wi-Fi back at 49 s, refusing, is no end of the wait`() {
        at(10_500) // the session ends at the watchdog
        assertEquals(QuietGrace.Begin.WAIT, grace.begin(lastRx))
        at(17_800) // 08:57:17: its Wi-Fi goes away
        assertTrue(grace.remainingMs() > 0)
        at(49_000) // 08:57:48: its Wi-Fi is on the air again (and was to refuse 30 joins in 3 min 50 s)
        assertEquals("a Wi-Fi back is no sign of a dash that restarted: still out of its way", 26_000L, grace.remainingMs())
        at(75_001)
        assertEquals(0L, grace.remainingMs())
    }

    @Test
    fun `the USB power going out around the last datagram is the ignition, there is no wait`() {
        now = lastRx + 400 // 17:44:03: the charger out 0.4 s after the last datagram, as at the end of the ride
        grace.powerLost()
        at(10_700)
        assertEquals(QuietGrace.Begin.IGNITION, grace.begin(lastRx))
        assertEquals(0L, grace.remainingMs())

        val before = QuietGrace { now }
        now = lastRx - 5_000
        before.powerLost()
        at(10_700)
        assertEquals("5 s before the last datagram still counts", QuietGrace.Begin.IGNITION, before.begin(lastRx))

        val long = QuietGrace { now }
        now = lastRx - 5_001
        long.powerLost()
        at(10_700)
        assertEquals("a second earlier it is another power loss", QuietGrace.Begin.WAIT, long.begin(lastRx))
    }

    @Test
    fun `the ignition switched off during the wait ends it, the charger coming in does not`() {
        at(10_700)
        assertEquals(QuietGrace.Begin.WAIT, grace.begin(lastRx))
        at(30_000)
        assertTrue(grace.remainingMs() > 0)
        grace.powerLost()
        assertEquals("the dash is off, not hung", 0L, grace.remainingMs())
        assertEquals("said once, with what the wait was until then", 19_300L, grace.takeEnded())
    }

    @Test
    fun `a wait that would be over already, the rider's end and the switch off all end up with no wait`() {
        now = lastRx + 75_000
        assertEquals("exactly 75 s after the last datagram it is over", QuietGrace.Begin.OVER, grace.begin(lastRx))
        now = lastRx + 74_999
        assertEquals(QuietGrace.Begin.WAIT, grace.begin(lastRx))
        now = lastRx + 80_000
        assertEquals(QuietGrace.Begin.OVER, grace.begin(lastRx))
        assertEquals(0L, grace.remainingMs())
        at(10_700)
        grace.begin(lastRx)
        grace.clear()
        assertEquals("the projection ended: none is left", 0L, grace.remainingMs())
        assertNull(grace.takeEnded())
        grace.begin(lastRx)
        grace.reactionOn = { false }
        assertEquals("the switch off: no wait whatever was begun", 0L, grace.remainingMs())
        grace.reactionOn = { true }
        assertTrue(grace.remainingMs() > 0)
    }

    @Test
    fun `a new wait forgets the old one`() {
        at(10_700)
        grace.begin(lastRx)
        at(90_000)
        assertEquals(64_300L, grace.takeEnded())
        val second = lastRx + 100_000
        now = second + 10_000
        assertEquals(QuietGrace.Begin.WAIT, grace.begin(second))
        assertEquals(65_000L, grace.remainingMs())
    }

    @Test
    fun `the numbers and the lines of the ride log`() {
        assertEquals(75_000L, QuietGrace.GRACE_MS)
        assertEquals(5_000L, QuietGrace.POWER_WINDOW_MS)
        assertEquals(
            "dash quiet: staying out of its way 75 s so it can restart itself (no connection and no Wi-Fi request until 75 s after its last datagram, 64 s left)",
            QuietGrace.beginLine(64_300),
        )
        assertEquals("dash quiet: the phone's USB power went out around its last datagram (the ignition): no wait, it is off and not hung", QuietGrace.IGNITION_LINE)
        assertEquals("dash quiet: the connection held back, 50 s left of the wait for the dash to restart itself", QuietGrace.heldLine("the connection", 49_001))
        assertEquals("dash quiet: waited 64 s out of its way, the dash is tried again", QuietGrace.endLine(64_300))
    }

    @Test
    fun `the notice of a hung dash counts from the first try after the wait, not from the loss, whatever the phone joined by itself meanwhile`() {
        // The afternoon: the wait ends at +75 s, the first try with the dash in sight is at +89 s (its Wi-Fi back in the list). Android's own auto-join may have made many associations
        // during the wait (nothing REau asked for); they are in the count of JoinTries but the sighting clock starts at the first try.
        val watch = StuckDashWatch()
        watch.lost(0L, dashSpoke = true)
        assertNull("no try was made during the wait: nothing to judge", watch.failedTry(89_000L, DashStuck.Sighting.GOOD, unfinishedJoins = 20))
        assertNull("59 s of sight: not yet, whatever the joins", watch.failedTry(148_000L, DashStuck.Sighting.GOOD, unfinishedJoins = 20))
        assertEquals("a minute of sight and the joins that never reached the handshake: the notice", 20, watch.failedTry(149_000L, DashStuck.Sighting.GOOD, unfinishedJoins = 20)!!.joins)
    }

    // ── What the projection's retries do with it ────────────────────────────────────────────────────────

    private val calls = mutableListOf<String>()
    private val log = mutableListOf<String>()
    private val scheduled = mutableListOf<Pair<Long, () -> Unit>>()
    private var graceMs = 0L

    private inner class Ports : ProjectionController.Ports {
        override fun prepare(): String? = null
        override fun release() = Unit
        override fun startAndroidAuto() = Unit
        override fun stopAndroidAuto() = Unit
        override fun startDash() { calls += "startDash" }
        override fun stopDash() = Unit
        override fun startVideo() = Unit
        override fun stopVideo() = Unit
        override fun schedule(delayMs: Long, action: () -> Unit): () -> Unit {
            calls += "schedule $delayMs"
            scheduled += delayMs to action
            return {}
        }
    }

    @Test
    fun `the retry after the watchdog waits for the end of the wait, not the 2 s the machine asks for, and an ordinary drop keeps its 2 s`() {
        val c = ProjectionController(Ports(), { log += it }, {}, clock = { now }, quietGraceMs = { graceMs })
        c.submit(ProjectionEvent.Start)
        c.submit(ProjectionEvent.AndroidAutoChanged(AaLinkState.ACTIVE))
        c.submit(ProjectionEvent.DashChanged(DashLink.READY))
        // The afternoon: the session ended at +10,7 s with 64,3 s of the wait left.
        graceMs = 64_300L
        c.submit(ProjectionEvent.DashChanged(DashLink.DROPPED))
        assertEquals("schedule 64300", calls.last())
        assertTrue(log.toString(), "projection: the dash is tried again in 64s (it is given time to restart itself)" in log)
        // The wait over, the next drop is the usual one.
        graceMs = 0L
        scheduled.clear()
        c.submit(ProjectionEvent.DashChanged(DashLink.CONNECTING))
        c.submit(ProjectionEvent.DashChanged(DashLink.DROPPED))
        assertEquals("the machine's own wait: 4 s for the second try", "schedule 4000", calls.last())
    }

    // ── The wiring, read from the source ────────────────────────────────────────────────────────────────

    private val dir = "src/main/java/com/reau/app/"

    @Test
    fun `the quiet watchdog begins the wait only with the reaction on and the Wi-Fi not lost before, and the USB power out is told to it`() {
        val session = File(dir + "dash/DashSession.kt").readText()
        val begin = session.substringAfter("private fun beginQuietGrace(").substringBefore("\n    }\n")
        assertTrue(begin, "if (!quietNow() || !silenceIsTheWatchdogs(wifiLostAgoMs)) return" in begin && "QuietGrace.shared.begin(lastRxMs)" in begin)
        val watchdog = session.substringAfter("if (rxSilenceFails(").substringBefore("break")
        assertTrue(watchdog, watchdog.indexOf("beginQuietGrace(wifiLostAgoMs)") in 0 until watchdog.indexOf("fail(\"Dash stopped responding"))
        val events = File(dir + "service/SystemEvents.kt").readText()
        assertTrue("if (action == Intent.ACTION_POWER_DISCONNECTED) QuietGrace.shared.powerLost()" in events)
        assertFalse("only the power going OUT is the ignition", "POWER_CONNECTED) QuietGrace" in events)
    }

    @Test
    fun `the connection, the request for the Wi-Fi, its pause and the refiling at a sighting all wait`() {
        val live = File(dir + "service/LiveSides.kt").readText()
        val start = live.substringAfter("override fun startDash() {").substringBefore("when (setup.dashPort())")
        assertTrue(start, "val grace = com.reau.app.dash.QuietGrace.shared.remainingMs()\n        if (grace > 0L) {" in start && "report(ProjectionEvent.DashChanged(DashLink.DROPPED))\n            return" in start)
        assertTrue("the end of the wait is told once, at the first connection after it", "QuietGrace.shared.takeEnded()?.let { RideDiagnostics.log(\"projection\", com.reau.app.dash.QuietGrace.endLine(it)) }" in live)
        assertTrue("QuietGrace.shared.reactionOn = { tuned?.quietReactionInUse() == true }" in live)
        val manager = File(dir + "dash/DashWifiManager.kt").readText()
        assertTrue("ladder.pauseMs(), QuietGrace.shared.remainingMs())" in manager)
        val held = manager.substringAfter("private fun heldForQuietDash(): Boolean {").substringBefore("\n    }\n")
        assertTrue("the request is made again when the wait ends, and its end is told once", "delay(remaining)" in held && "if (reconnectDue(wantConnected, scheduledAt, requests)) requestNetwork()" in held)
        assertTrue(held, "QuietGrace.shared.takeEnded()?.let { com.reau.app.data.RideDiagnostics.log(\"wifi\", QuietGrace.endLine(it)) }" in held)
        val request = manager.substringAfter("private fun requestNetwork()").substringBefore("private fun heldForQuietDash")
        assertTrue(request, "if (wantConnected && !heldForQuietDash()) {" in request)
        val refile = manager.substringAfter("private fun refileForSighting(").substringBefore("return decision == DashJoin.LossRefile.REFILE")
        assertTrue(refile, "if (QuietGrace.shared.remainingMs() > 0L || !ladder.allowsRefile(sightingUs)) return false" in refile)
        val service = File(dir + "service/ProjectionService.kt").readText()
        assertTrue("quietGraceMs = { com.reau.app.dash.QuietGrace.shared.remainingMs() }," in service)
        assertTrue(service.substringAfter("override fun release() {").substringBefore("deviceLook = null").contains("QuietGrace.shared.clear()"))
        val controller = File(dir + "service/ProjectionController.kt").readText()
        assertTrue("val wait = maxOf(paced, grace)" in controller)
    }
}
