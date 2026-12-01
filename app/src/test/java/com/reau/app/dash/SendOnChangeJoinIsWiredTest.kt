package com.reau.app.dash

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The junction of 0.4.1 (28/11/2026), point by point, where the proof is how the code is put together: what the 0.4.0 sends or does that the 0.3.100's "send only what changed"
 * ([SendOnChange]) did not know, and the 0.4.0's resume after the system closed REau against the 0.3.100's lock mode. The behaviour on the wire is
 * [DashSessionSendOnChangeJoinTest]'s and DashSessionSendOnChangeTest's.
 */
class SendOnChangeJoinIsWiredTest {
    private fun code(path: String) = File("src/main/java/com/reau/app/$path").readText()

    private fun String.between(start: String, end: String): String {
        assertTrue("the anchor '$start' is gone", contains(start))
        val rest = substringAfter(start)
        assertTrue("the end anchor is gone after '$start': $end", rest.contains(end))
        return rest.substringBefore(end)
    }

    @Test
    fun `the battery pill that alternates every minute is drawn on the video, never a command, so the filter has nothing to hold`() {
        val pill = code("dash/BatteryPill.kt")
        assertFalse("the pill sends nothing to the dash itself", "DashCommands" in pill || "DashSession" in pill || "DashSocket" in pill)
        val sides = code("service/LiveSides.kt").between("private val batteryPill = com.reau.app.dash.BatteryPill(", "override fun stopBatteryLow()")
        assertTrue("it is the compositor's, in the call card's place: $sides", "show = compositor::setCallCard," in sides)
        assertFalse(sides, "session." in sides)
    }

    @Test
    fun `the low battery's notice is the phone's notification and the pill and the ride log, nothing goes to the dash on its own`() {
        val warn = code("service/ProjectionService.kt").between("private fun warnIfBatteryLow(", "private fun endBatteryPill()")
        assertTrue(warn, "ProjectionNotification.showBatteryLow(this, pct)" in warn && "sides?.showBatteryLow(pct)" in warn)
        assertFalse("no command of the dash: $warn", "DashCommands" in warn || "session" in warn)
    }

    @Test
    fun `the hint of the destination is a tip of the app, not a dash command`() {
        val users = File("src/main/java/com/reau/app").walkTopDown().filter { it.isFile && it.name.endsWith(".kt") && "tip_destination" in it.readText() }.map { it.name }.toList()
        assertEquals(listOf("TipsScreen.kt"), users)
    }

    @Test
    fun `the arrival time and the time left go to the dash smoothed, in the nav packet the filter holds by its content`() {
        val session = code("dash/DashSession.kt")
        val update = session.between("fun updateNavInfo(", "nav = NavFigures(")
        assertTrue(update, "val shownEta = arrival.arrival(etaHHMM, nowMs)" in update && "arrival.remaining(remainingSeconds, nowMs)" in update)
        assertTrue("the nav packet is filtered by its whole content", "change.attempt(SendOnChange.NAV, packet) { sock.send(packet) }" in session)
    }

    @Test
    fun `the music card goes through the filter by the key of its first TLV and its whole content, the 0_4_0's transliteration included`() {
        val session = code("dash/DashSession.kt")
        assertTrue(session, "change.attempt(DashStats.sentKey(packet) ?: SendOnChange.MUSIC, packet) { runCatching { sock.send(packet) }.getOrDefault(false) }" in session)
        assertTrue("the text is the 0.4.0's", "DashCommands.nowPlaying(title, album, artist)," in session)
    }

    @Test
    fun `a resume after the system closed REau is a new process and a new session, and every link begins the filter from nothing`() {
        val session = code("dash/DashSession.kt")
        assertTrue("one filter per session object", "internal val change = SendOnChange(refreshMs = timing.reaffirmMs, keepAliveMs = timing.keepAliveMs)" in session)
        val open = session.between("sock.stats = stats", "auth = DashAuth(ssid)")
        assertTrue("each link says everything again: $open", "change.begin(runCatching(sendOnChange).getOrDefault(false))" in open)
        val streaming = session.between("→ STREAMING", "launchProjectionHeartbeat()")
        assertTrue("and the dash that starts to show is told everything again", "change.reset()" in streaming)
    }

    @Test
    fun `a resume takes the lock mode up again, the resume goes through the same start, whose housekeeping and RUNNING sync the screen keeper`() {
        val service = code("service/ProjectionService.kt")
        val resume = service.between("private fun resumeNow(verdict: ProjectionResume.Verdict.Resume, startId: Int): Boolean {", "return true")
        assertTrue(resume, "handle(startId, if (verdict.card) ProjectionEvent.StartCard else ProjectionEvent.Start, sidesFor = verdict.card, fresh = false)" in resume)
        val housekeeping = service.between("private fun housekeeping() {", "lookAtTheDevice()")
        assertTrue(housekeeping, "screenKeeper.sync()" in housekeeping)
        assertTrue("the switch is read again as the projection runs", "if (lastReported.phase != Phase.RUNNING && state.phase == Phase.RUNNING) screenKeeper.sync()" in service)
        val keeper = code("service/ScreenKeeper.kt").between("fun sync() {", "fun stop()")
        assertTrue("it reads the switch from the settings, as stored", "if (settings().lockMode) turnOn() else turnOff()" in keeper)
    }

    @Test
    fun `the 0_4_0's notice for Xiaomi and realme and the lock mode stay side by side, each its own state (the next step joins them)`() {
        val state = File("src/main/java/com/reau/app/ui/UiState.kt").readText()
        assertTrue("val keepAliveDue: Boolean = false," in state && "val lockModeOn: Boolean = false," in state)
        val activity = code("MainActivity.kt")
        assertTrue("keepAliveEligible" in activity && "lockModeOn = settings.lockMode," in activity)
    }
}
