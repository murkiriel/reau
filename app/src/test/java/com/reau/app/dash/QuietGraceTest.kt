package com.reau.app.dash

import com.reau.app.aa.AaLinkState
import com.reau.app.service.DashLink
import com.reau.app.service.Phase
import com.reau.app.service.ProjectionController
import com.reau.app.service.ProjectionEvent
import com.reau.app.service.WifiDashLinkUp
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
    private var joins = 0L
    private val grace = QuietGrace({ now }, { joins }).also { it.reactionOn = { true } }

    /** The dash last spoke at 10 000 ms of the clock (any origin). */
    private val lastRx = 10_000L

    private fun at(afterLastDatagramMs: Long) {
        now = lastRx + afterLastDatagramMs
    }

    @Test
    fun `the afternoon of 04 12 the wait holds the connection, the Wi-Fi's loss and its return, ignores the jump of the USB at 16 22 39, and ends 80 s after the last datagram`() {
        at(10_700) // 16:22:15,03: the watchdog ended the session
        assertEquals(QuietGrace.Begin.WAIT, grace.begin(lastRx))
        assertEquals(69_300L, grace.remainingMs())
        at(12_950) // 16:22:17,25: the connection the app made then, with the burst of authentication that was not answered
        assertEquals("held: no connect", 67_050L, grace.remainingMs())
        at(26_000) // 16:22:30,29: the Wi-Fi of the dash goes away
        assertEquals("the request for the network that follows is held", 54_000L, grace.remainingMs())
        // 16:22:39,463 charger in, 39,466 charger out, 40,070 charger in (ac): the jump of the bike's USB, the ignition untouched (the rider says so): the wait goes on.
        at(35_130)
        grace.powerBack()
        at(35_133)
        grace.powerLost()
        at(35_737)
        grace.powerBack()
        at(35_800)
        assertTrue("0.6 s out is a jump, not the ignition", grace.remainingMs() > 0)
        at(45_000)
        assertTrue(grace.remainingMs() > 0)
        at(56_000) // the dash restarts itself, about 16:23:00
        assertTrue(grace.remainingMs() > 0)
        at(79_999)
        assertEquals(1L, grace.remainingMs())
        assertNull("not over yet: nothing to say", grace.takeEnded())
        at(80_000)
        assertEquals(0L, grace.remainingMs())
        assertEquals("the wait lasted from the end of the session to the 80th second, with no association counted", QuietGrace.Ended(69_300L, 0L), grace.takeEnded())
        assertNull("said once", grace.takeEnded())
    }

    @Test
    fun `the morning of 04 12 the dash's Wi-Fi back at 49 s, refusing, is no end of the wait, and the associations that began meanwhile are counted`() {
        at(10_500) // the session ends at the watchdog
        joins = 7
        assertEquals(QuietGrace.Begin.WAIT, grace.begin(lastRx))
        at(17_800) // 08:57:17: its Wi-Fi goes away
        assertTrue(grace.remainingMs() > 0)
        joins = 9 // 08:57:41 and 08:57:51 began while the app asked for nothing (Android's own)
        at(49_000) // 08:57:48: its Wi-Fi is on the air again (and was to refuse 30 joins in 3 min 50 s)
        assertEquals("a Wi-Fi back is no sign of a dash that restarted: still out of its way", 31_000L, grace.remainingMs())
        at(80_001)
        assertEquals(0L, grace.remainingMs())
        assertEquals(QuietGrace.Ended(69_500L, 2L), grace.takeEnded())
    }

    @Test
    fun `the USB power out for good around the last datagram is the ignition, there is no wait, but not before the three seconds are over`() {
        now = lastRx + 400 // 17:44:03: the charger out 0.4 s after the last datagram, as at the end of the ride, and it does not come back
        grace.powerLost()
        at(10_700)
        assertEquals(QuietGrace.Begin.IGNITION, grace.begin(lastRx))
        assertEquals(0L, grace.remainingMs())

        val before = QuietGrace({ now }).also { it.reactionOn = { true } }
        now = lastRx - 5_000
        before.powerLost()
        at(10_700)
        assertEquals("5 s before the last datagram still counts", QuietGrace.Begin.IGNITION, before.begin(lastRx))

        val long = QuietGrace({ now }).also { it.reactionOn = { true } }
        now = lastRx - 5_001
        long.powerLost()
        at(10_700)
        assertEquals("a second earlier it is another power loss", QuietGrace.Begin.WAIT, long.begin(lastRx))

        val fresh = QuietGrace({ now }).also { it.reactionOn = { true } }
        at(9_000)
        fresh.powerLost() // 1.7 s before the watchdog: a jump that is still under way is not the ignition yet
        at(10_700)
        assertEquals(QuietGrace.Begin.WAIT, fresh.begin(lastRx))
        at(11_999)
        assertTrue(fresh.remainingMs() > 0)
        at(12_000)
        assertEquals("three seconds without the power coming back: the ignition, the wait ends", 0L, fresh.remainingMs())
    }

    @Test
    fun `a USB that comes back within three seconds is a jump, and one that comes back later is an ignition switched off and on`() {
        at(10_700)
        grace.begin(lastRx)
        at(20_000)
        grace.powerLost()
        at(23_000)
        grace.powerBack() // 3.0 s out, back: the limit is still a jump
        at(26_100)
        assertTrue("exactly 3 s out and back: a jump", grace.remainingMs() > 0)
        val cycle = QuietGrace({ now }).also { it.reactionOn = { true } }
        at(10_700)
        cycle.begin(lastRx)
        at(20_000)
        cycle.powerLost()
        at(23_001)
        cycle.powerBack() // 3.001 s out: the ignition was off
        at(30_000)
        assertEquals(0L, cycle.remainingMs())
    }

    @Test
    fun `the ignition switched off during the wait ends it, and the end is told with what the wait was until then`() {
        at(10_700)
        assertEquals(QuietGrace.Begin.WAIT, grace.begin(lastRx))
        at(30_000)
        assertTrue(grace.remainingMs() > 0)
        grace.powerLost()
        at(33_000)
        assertEquals("the dash is off, not hung", 0L, grace.remainingMs())
        assertEquals(QuietGrace.Ended(22_300L, 0L), grace.takeEnded())
    }

    @Test
    fun `a wait that would be over already, the rider's end and the switch off all end up with no wait, and the reaction is off until the live sides say so`() {
        now = lastRx + 80_000
        assertEquals("exactly 80 s after the last datagram it is over", QuietGrace.Begin.OVER, grace.begin(lastRx))
        now = lastRx + 79_999
        assertEquals(QuietGrace.Begin.WAIT, grace.begin(lastRx))
        now = lastRx + 90_000
        assertEquals(QuietGrace.Begin.OVER, grace.begin(lastRx))
        assertEquals(0L, grace.remainingMs())
        at(10_700)
        grace.begin(lastRx)
        grace.clear()
        assertEquals("the projection ended: none is left", 0L, grace.remainingMs())
        assertEquals("but how it ended is still told, once", QuietGrace.Ended(0L, 0L, byStop = true), grace.takeEnded())
        assertNull(grace.takeEnded())
        grace.begin(lastRx)
        grace.reactionOn = { false }
        assertEquals("the switch off: no wait whatever was begun", 0L, grace.remainingMs())
        grace.reactionOn = { true }
        assertTrue(grace.remainingMs() > 0)
        assertFalse("a quiet grace nobody switched on waits for nothing", QuietGrace({ now }).also { it.begin(lastRx) }.remainingMs() > 0)
    }

    @Test
    fun `the rider's stop in the middle of the wait is told with what the wait was until then, once, even when the clear comes twice`() {
        at(10_700)
        joins = 4
        assertEquals(QuietGrace.Begin.WAIT, grace.begin(lastRx))
        joins = 6
        at(40_000)
        grace.clear() // the service's and the live sides' clears both come
        grace.clear()
        assertEquals(0L, grace.remainingMs())
        assertEquals("30 s from the end of the session to the Desligar, 2 associations meanwhile", QuietGrace.Ended(29_300L, 2L, byStop = true), grace.takeEnded())
        assertNull("said once", grace.takeEnded())
        // A wait that ended by itself was told by the end: the clear that follows tells nothing more.
        at(10_700)
        grace.begin(lastRx)
        at(80_000)
        assertEquals(QuietGrace.Ended(69_300L, 0L), grace.takeEnded())
        grace.clear()
        assertNull("no second line for the same wait", grace.takeEnded())
        // Nothing waited, nothing to say; and a wait begun afterwards forgets a stop nobody took.
        assertNull(QuietGrace({ now }).also { it.clear() }.takeEnded())
        // A wait that was already over when the clear came is no stop: the clear only ends what had ended.
        at(10_700)
        grace.begin(lastRx)
        at(80_000)
        grace.clear()
        assertEquals(QuietGrace.Ended(69_300L, 0L), grace.takeEnded())
        // A stop nobody took is forgotten by the next begin, whatever it decides.
        at(10_700)
        grace.begin(lastRx)
        grace.clear()
        at(90_000)
        assertEquals(QuietGrace.Begin.OVER, grace.begin(lastRx))
        assertNull("the old stop is not told for a wait that never began", grace.takeEnded())
    }

    @Test
    fun `a new wait forgets the old one`() {
        at(10_700)
        grace.begin(lastRx)
        at(90_000)
        assertEquals(QuietGrace.Ended(69_300L, 0L), grace.takeEnded())
        val second = lastRx + 100_000
        now = second + 10_000
        assertEquals(QuietGrace.Begin.WAIT, grace.begin(second))
        assertEquals(70_000L, grace.remainingMs())
    }

    @Test
    fun `the numbers and the lines of the ride log`() {
        assertEquals(80_000L, QuietGrace.GRACE_MS)
        assertEquals(5_000L, QuietGrace.POWER_WINDOW_MS)
        assertEquals(3_000L, QuietGrace.POWER_DEBOUNCE_MS)
        assertEquals(5_000L, QuietGrace.POLL_MS)
        assertEquals(
            "dash quiet: staying out of its way 80 s so it can restart itself (no connection and no request of the app for its Wi-Fi until 80 s after its last datagram, 69 s left)",
            QuietGrace.beginLine(69_300),
        )
        assertEquals("dash quiet: the phone's USB power went out around its last datagram (the ignition): no wait, it is off and not hung", QuietGrace.IGNITION_LINE)
        assertEquals("dash quiet: the connection held back, 50 s left of the wait for the dash to restart itself", QuietGrace.heldLine("the connection", 49_001))
        assertEquals("dash quiet: waited 69 s out of its way, the dash is tried again", QuietGrace.endLine(69_300))
        assertEquals("dash quiet: waited 12 s out of its way, ended by the rider's stop", QuietGrace.stoppedLine(12_300))
        assertEquals("dash quiet: 2 associations started while waiting", QuietGrace.joinsLine(2))
        assertEquals("dash quiet: 1 association started while waiting", QuietGrace.joinsLine(1))
        assertEquals("dash quiet: 0 associations started while waiting", QuietGrace.joinsLine(0))
    }

    @Test
    fun `the joins of the phone's Wi-Fi are counted from the supplicant, whatever cleared the list`() {
        var clock = 0L
        val tries = JoinTries { clock }
        for (s in listOf("ASSOCIATING", "DISCONNECTED", "ASSOCIATING", "COMPLETED", "ASSOCIATING")) tries.state(s)
        assertEquals("three began, the handshake in the middle cleared the list but not the total", 3L, tries.totalStarted())
        assertEquals(1, tries.unfinished(10_000))
        tries.clear()
        assertEquals(3L, tries.totalStarted())
        clock = 1
    }

    @Test
    fun `the notice of a hung dash counts from the first try after the wait, not from the loss, whatever the phone joined by itself meanwhile`() {
        // The afternoon: the wait ends at +80 s, the first try with the dash in sight is at +89 s (its Wi-Fi back in the list). Android's own auto-join may have made many associations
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

    private fun runningWithAReadyDash(): ProjectionController {
        val c = ProjectionController(Ports(), { log += it }, {}, clock = { now }, quietGraceMs = { graceMs })
        c.submit(ProjectionEvent.Start)
        c.submit(ProjectionEvent.AndroidAutoChanged(AaLinkState.ACTIVE))
        c.submit(ProjectionEvent.DashChanged(DashLink.READY))
        calls.clear()
        return c
    }

    /** Runs the retry that is due now: the latest one scheduled. */
    private fun dueNow() = scheduled.removeLast().second()

    @Test
    fun `the retry after the watchdog is taken in steps of 5 s until the wait is over, and falls due at its end and not before`() {
        // The afternoon: the session ended at +10,7 s with 69,3 s of the wait left.
        val c = runningWithAReadyDash()
        graceMs = 69_300L
        c.submit(ProjectionEvent.DashChanged(DashLink.DROPPED))
        assertEquals("schedule 5000", calls.last())
        assertTrue(log.toString(), "projection: the dash is tried again in 69s (it is given time to restart itself)" in log)
        var steps = 0
        while (graceMs > 0L) {
            graceMs = (graceMs - 5_000L).coerceAtLeast(0L)
            dueNow()
            steps++
            if (graceMs > 0L) assertFalse("not tried before the wait is over (step $steps)", "startDash" in calls)
        }
        assertEquals("69.3 s in steps of 5 s", 14, steps)
        assertEquals("the retry fell due when the wait ended: the dash is tried then", "startDash", calls.last())
    }

    @Test
    fun `a wait that ends early, the ignition, the rider's end or the switch, is noticed within one step`() {
        val c = runningWithAReadyDash()
        graceMs = 60_000L
        c.submit(ProjectionEvent.DashChanged(DashLink.DROPPED))
        dueNow() // 5 s: the wait goes on
        assertFalse("startDash" in calls)
        graceMs = 0L // the ignition went off for good
        dueNow() // the next look, at most 5 s later
        assertEquals("tried at the next look, not at the 60 s", "startDash", calls.last())
    }

    @Test
    fun `an ordinary drop keeps the machine's own waits, 2 s and then 4 s`() {
        val c = runningWithAReadyDash()
        c.submit(ProjectionEvent.DashChanged(DashLink.DROPPED))
        assertEquals("schedule 2000", calls.last())
        c.submit(ProjectionEvent.DashChanged(DashLink.CONNECTING))
        c.submit(ProjectionEvent.DashChanged(DashLink.DROPPED))
        assertEquals("schedule 4000", calls.last())
    }

    @Test
    fun `each sighting of the dash during the wait is a try held back and not a try that failed, so the next wait does not grow`() {
        now = 3_600_000L // a phone on for an hour: how long the dash is gone counts from its drop, not from the clock's start
        val c = runningWithAReadyDash()
        graceMs = 60_000L
        c.submit(ProjectionEvent.DashChanged(DashLink.DROPPED))
        val retriesAfterTheDrop = c.state.dashRetries
        repeat(6) {
            calls.clear()
            c.submit(ProjectionEvent.DashSighted) // a sighting in the scan: the machine asks for the dash at once...
            assertEquals("startDash", calls.first())
            c.submit(ProjectionEvent.DashHeld) // ...and the live sides hold it back
            assertEquals(DashLink.DROPPED, c.state.dash)
            assertEquals("no try counted", retriesAfterTheDrop, c.state.dashRetries)
            assertEquals("the retry is in steps of the wait", "schedule 5000", calls.last())
        }
        // Whatever the wait, the machine's own wait stays the first one: with the wait over the retry is asked for in 2 s, not in a longer one.
        graceMs = 0L
        c.submit(ProjectionEvent.DashSighted)
        c.submit(ProjectionEvent.DashHeld)
        assertEquals("schedule 2000", calls.last())
        // The old way, a drop reported for each held try, would have counted six more tries and pushed the wait to 64 s.
        val old = runningWithAReadyDash()
        old.submit(ProjectionEvent.DashChanged(DashLink.DROPPED))
        repeat(6) { old.submit(ProjectionEvent.DashSighted); old.submit(ProjectionEvent.DashChanged(DashLink.DROPPED)) }
        assertTrue(old.state.dashRetries > retriesAfterTheDrop)
    }

    @Test
    fun `a held try outside a running projection, or of a dash that is not being connected, changes nothing`() {
        val c = ProjectionController(Ports(), { log += it }, {}, clock = { now }, quietGraceMs = { graceMs })
        c.submit(ProjectionEvent.DashHeld)
        assertEquals(Phase.STOPPED, c.state.phase)
        val running = runningWithAReadyDash()
        running.submit(ProjectionEvent.DashHeld)
        assertEquals("a ready dash is not dropped by a held try that nobody asked for", DashLink.READY, running.state.dash)
    }

    // ── The wiring, read from the source ────────────────────────────────────────────────────────────────

    private val dir = "src/main/java/com/reau/app/"

    @Test
    fun `the wait begins only when the failure of the quiet watchdog goes through, with the reaction on and the Wi-Fi not lost before, and the USB power is told to it both ways`() {
        val session = File(dir + "dash/DashSession.kt").readText()
        val begin = session.substringAfter("private fun beginQuietGrace(").substringBefore("\n    }\n")
        assertTrue(begin, "QuietGrace.shared.begin(lastRxMs)" in begin && "runCatching { QuietGrace.shared.onBegan?.invoke(remaining) }" in begin)
        val watchdog = session.substringAfter("if (rxSilenceFails(").substringBefore("break")
        assertTrue(watchdog, "lastRxMs.takeIf { quietNow() && silenceIsTheWatchdogs(wifiLostAgoMs) }" in watchdog)
        assertTrue(watchdog, "fail(\"Dash stopped responding — connection lost\", mine, quietLastRx)" in watchdog)
        assertFalse("not before the failure is let through", "beginQuietGrace" in watchdog)
        val fail = session.substringAfter("internal fun fail(msg: String").substringBefore("ImageGap.clock.lost(")
        // After the guards (the session replaced, the teardown by disconnect, the failure already claimed): a failure that is ignored begins nothing.
        assertTrue(fail, fail.indexOf("if (_state.value == DashState.ERROR || !claimFailure(generation)) {") in 0 until fail.indexOf("quietLastRxMs?.let(::beginQuietGrace)"))
        assertTrue(fail, fail.indexOf("if (disconnecting) {") in 0 until fail.indexOf("quietLastRxMs?.let(::beginQuietGrace)"))
        val events = File(dir + "service/SystemEvents.kt").readText()
        assertTrue("if (action == Intent.ACTION_POWER_DISCONNECTED) QuietGrace.shared.powerLost()" in events)
        assertTrue("the power coming back is told too: a jump is no ignition", "if (action == Intent.ACTION_POWER_CONNECTED) QuietGrace.shared.powerBack()" in events)
    }

    @Test
    fun `the connection is held with no try counted, the request is let go and made again at the end by one job, and the suggestion goes and comes back`() {
        val live = File(dir + "service/LiveSides.kt").readText()
        val start = live.substringAfter("override fun startDash() {").substringBefore("when (setup.dashPort())")
        assertTrue(start, "val grace = com.reau.app.dash.QuietGrace.shared.remainingMs()\n        if (grace > 0L) {" in start && "report(ProjectionEvent.DashHeld)\n            return" in start)
        assertTrue("QuietGrace.shared.reactionOn = { tuned?.quietReactionInUse() == true }" in live)
        assertTrue("com.reau.app.dash.QuietGrace.shared.onBegan = { remaining -> quietWaitBegan(remaining) }" in live)
        val began = live.substringAfter("private fun quietWaitBegan(remainingMs: Long) {").substringBefore("\n    }\n")
        assertTrue(began, began.indexOf("linkUp.stepAside()") in 0 until began.indexOf("DashWifiSuggestions.hold(appContext, true)"))
        assertTrue(began, "delay(minOf(left, com.reau.app.dash.QuietGrace.POLL_MS))" in began && "quietWaitEnded()" in began)
        val ended = live.substringAfter("private fun quietWaitEnded() {").substringBefore("\n    }\n")
        assertTrue(ended, "DashWifiSuggestions.hold(appContext, false)" in ended && "QuietGrace.endLine(it.waitedMs)" in ended && "QuietGrace.joinsLine(it.joins)" in ended)
        assertTrue(ended, "                if (it.byStop) com.reau.app.dash.QuietGrace.stoppedLine(it.waitedMs) else com.reau.app.dash.QuietGrace.endLine(it.waitedMs),\n" in ended)
        val stopped = live.substringAfter("private fun quietWaitStopped() {").substringBefore("\n    }\n")
        assertTrue("the Desligar cancels the keeper, clears the wait and says how it went", stopped.indexOf("quietKeeper?.cancel()") in 0 until stopped.indexOf("QuietGrace.shared.clear()") && stopped.indexOf("QuietGrace.shared.clear()") in 0 until stopped.indexOf("quietWaitEnded()"))
        assertTrue("every way out: the release ends the wait and puts the suggestion back", "\"quiet dash wait\" to { quietWaitStopped() }" in live)
        assertTrue("stepAsideFor = wifi::stepAsideForQuietDash" in live)
        val suggestions = File(dir + "dash/DashWifiSuggestions.kt").readText()
        assertTrue("held: the suggestion is not in effect, and the next sync of the app's start puts it back", "autoJoinWifi == true && !held" in suggestions && "@Volatile private var held = false" in suggestions)
        assertTrue("the hold keeps its state before it syncs", "        held = on\n        if (step == SuggestionHold.Step.STATE_ONLY) return\n        val what" in suggestions && "        sync(context)\n    }" in suggestions)
        val manager = File(dir + "dash/DashWifiManager.kt").readText()
        assertTrue("ladder.pauseMs(), QuietGrace.shared.remainingMs())" in manager)
        val request = manager.substringAfter("private fun requestNetwork()").substringBefore("private fun heldForQuietDash")
        assertTrue(request, "if (wantConnected && !heldForQuietDash() && !heldForTheWindow()) {" in request)
        val job = manager.substringAfter("private fun holdUntilTheWaitEnds() {").substringBefore("\n    }\n")
        assertTrue("it begins under way", "val scheduledAt = requests\n        reconnectActedMs = MonotonicClock.nowMs()\n        reconnectJob = scope.launch {" in job)
        assertTrue("it looks at the wait every few seconds and stays under way at each look", "while (QuietGrace.shared.remainingMs() > 0L) {\n                delay(minOf(QuietGrace.shared.remainingMs(), QuietGrace.POLL_MS))\n                reconnectActedMs = MonotonicClock.nowMs()\n            }" in job)
        assertTrue(job, "if (reconnectDue(wantConnected, scheduledAt, requests)) requestNetwork()" in job)
        val aside = manager.substringAfter("fun stepAsideForQuietDash() {").substringBefore("\n    }\n")
        assertTrue(aside, aside.indexOf("release()") in 0 until aside.indexOf("holdUntilTheWaitEnds()"))
        val refile = manager.substringAfter("private fun refileForSighting(").substringBefore("return decision == DashJoin.LossRefile.REFILE")
        assertTrue(refile, "if (QuietGrace.shared.remainingMs() > 0L || !ladder.allowsRefile(sightingUs)) return false" in refile)
        val service = File(dir + "service/ProjectionService.kt").readText()
        assertTrue("quietGraceMs = { com.reau.app.dash.QuietGrace.shared.remainingMs() }," in service)
        assertTrue(service.substringAfter("override fun release() {").substringBefore("deviceLook = null").contains("QuietGrace.shared.clear()"))
        val controller = File(dir + "service/ProjectionController.kt").readText()
        assertTrue("if (grace > 0L) scheduleRetry(mine, minOf(grace, QUIET_POLL_MS)) else submit(ProjectionEvent.DashRetryDue)" in controller)
    }

    @Test
    fun `a process that dies during the wait gets the suggestion back at the next start of the app, which syncs it once`() {
        // The hold is only in memory: the app's start is what brings the suggestion back if the process died with it taken away (REauApp calls sync off the main thread).
        val app = File(dir + "REauApp.kt").readText()
        assertEquals(1, Regex("""DashWifiSuggestions\.syncSoon\(this\)""").findAll(app).count())
        val onCreate = app.substringAfter("override fun onCreate()")
        assertTrue("the sync is in onCreate", "DashWifiSuggestions.syncSoon(this)" in onCreate)
        assertFalse("outside the main-process-only block: every process of the app syncs", onCreate.substringAfter("Application.getProcessName() == packageName) {").substringBefore("\n        }\n").contains("syncSoon"))
        val suggestions = File(dir + "dash/DashWifiSuggestions.kt").readText()
        assertTrue("a new process starts with nothing held", "@Volatile private var held = false" in suggestions)
        assertTrue("syncSoon runs sync on a thread of its own", "fun syncSoon(context: Context) {\n        kotlin.concurrent.thread(name = \"wifi-suggestion\") { sync(context) }" in suggestions)
    }

    @Test
    fun `at the end of the wait the projection's retry joins the reconnection the manager has under way instead of connecting anew`() {
        // The manager's job refreshes the moment it acted at every look, so for the whole wait its reconnection is "under way" (the window is one request, its pause and 2 s); the retry
        // of the controller that falls due at the same millisecond finds the manager asking and waits for it (WifiDashLinkUp.joinsReconnection): one owner, no second request.
        val asking = WifiState(status = WifiConnStatus.REQUESTING, ssid = "RE_AB12_345678")
        assertTrue(WifiDashLinkUp.joinsReconnection(asking, "RE_AB12_345678", underWay = reconnectUnderWay(true, true, WifiConnStatus.REQUESTING, sinceMs = 4_999, pauseMs = RECONNECT_DELAY)))
        assertFalse("the old way: a request made at the start of the wait is long past its window at the end of it", reconnectUnderWay(true, true, WifiConnStatus.REQUESTING, sinceMs = 69_000, pauseMs = RECONNECT_DELAY))
        assertTrue("with the held pause counted, as currentPauseMs does", reconnectUnderWay(true, true, WifiConnStatus.REQUESTING, sinceMs = 20_000, pauseMs = 69_000))
    }
}
