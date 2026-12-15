package com.reau.app.service

import com.reau.app.aa.AaLinkState
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A Ligar right after a Desligar waits for the release of the service before it, and the leftovers of that release do no harm (report of 02/12/2026: the dash's
 * port "held by another app" that was REau's own last link, a start refused with `IllegalStateException`, a report to an executor already gone). The service needs
 * Android, so the places are read from the source, as the other "...IsWired" tests do; what the gate does is [ReleaseGateTest]'s, what the port check says is
 * [com.reau.app.dash.DashPortsOwnTest]'s.
 */
class ReleaseGateIsWiredTest {
    private val main = File("src/main/java/com/reau/app")
    private fun code(text: String): String =
        text.replace(Regex("/\\*.*?\\*/", RegexOption.DOT_MATCHES_ALL), "").replace(Regex("(?m)(^|\\s)//.*$"), "")

    private val service = code(File(main, "service/ProjectionService.kt").readText())
    private val live = code(File(main, "service/LiveSides.kt").readText())
    private val socket = code(File(main, "dash/DashSocket.kt").readText())

    private fun String.between(start: String, end: String): String {
        assertTrue("the anchor is gone: $start", contains(start))
        val rest = substringAfter(start)
        assertTrue("the end anchor is gone after '$start': $end", rest.contains(end))
        return rest.substringBefore(end)
    }

    // ── the gate ────────────────────────────────────────────────────────────────────────────────────

    @Test
    fun `the release is told to the gate on the main thread, before it is handed to its own thread, and ended however it ends`() {
        val destroy = service.between("override fun onDestroy() {", "private fun releaseAll(")
        val begin = destroy.indexOf("ReleaseGate.shared.begin(this)")
        assertTrue(destroy, begin >= 0)
        assertTrue("before the thread", begin < destroy.indexOf("BackgroundRelease.run("))
        assertTrue("a thread that cannot be started is caught", destroy.substring(begin, destroy.indexOf("BackgroundRelease.run(")).contains("runCatching {"))
        val run = destroy.substringAfter("BackgroundRelease.run(").substringBefore(".onFailure {")
        assertTrue(run, "try {" in run && "releaseAll(stopping, begun)" in run && "} finally {" in run && "ReleaseGate.shared.end(this)" in run)
        val failed = destroy.substringAfter(".onFailure {")
        assertTrue("the release that never started is ended and told: $failed", "ReleaseGate.shared.end(this)" in failed && "the release thread could not be started" in failed)
        assertEquals("one place begins, two end (the thread's finally, and the thread that never started)", 1, Regex("ReleaseGate\\.shared\\.begin\\(").findAll(service).count())
        assertEquals(2, Regex("ReleaseGate\\.shared\\.end\\(").findAll(service).count())
    }

    @Test
    fun `a start waits for the earlier release before it builds the sides, and only then`() {
        val handle = service.between("private fun handle(", "private fun awaitEarlierRelease")
        val wait = handle.indexOf("awaitEarlierRelease()")
        assertTrue(handle, wait >= 0)
        assertTrue("the wait comes before the mark of the resume, which the earlier release forgets", wait < handle.indexOf("resumeBook.begin("))
        assertTrue("the wait comes before the sides are built", wait < handle.indexOf("buildSides(card, pod)"))
        assertTrue("and before the machine takes the start", wait < handle.indexOf("controller.submit(event)"))
        val await = service.between("private fun awaitEarlierRelease() {", "private fun buildSides")
        assertTrue(await, "ReleaseGate.shared.await(RELEASE_WAIT_MS, ignoring = this)" in await && "releaseWaitLine(waited)" in await)
    }

    @Test
    fun `the wait is longer than a stop's own wait, and shorter than a start that is given up`() {
        assertTrue(ProjectionService.RELEASE_WAIT_MS > 5_000L)
        assertTrue(ProjectionService.RELEASE_WAIT_MS <= 10_000L)
    }

    @Test
    fun `the log says a wait that was felt, and one that ran out, and nothing for no wait`() {
        assertNull(ProjectionService.releaseWaitLine(ReleaseGate.Waited(ms = 0, idle = true)))
        assertNull(ProjectionService.releaseWaitLine(ReleaseGate.Waited(ms = 5, idle = true)))
        val waited = ProjectionService.releaseWaitLine(ReleaseGate.Waited(ms = 140, idle = true))!!
        assertTrue(waited, waited.contains("140 ms") && waited.contains("waited"))
        val gaveUp = ProjectionService.releaseWaitLine(ReleaseGate.Waited(ms = 7_000, idle = false))!!
        assertTrue(gaveUp, gaveUp.contains("still going") && gaveUp.contains("7000 ms"))
    }

    // ── what the old release leaves behind ─────────────────────────────────────────────────────────

    @Test
    fun `a report of the sides to a worker that is gone is dropped with a line that names no executor, and not counted for the next projection`() {
        val report = service.between("val report: (ProjectionEvent) -> Unit = { event ->", "sides = SidesChoice.factory(")
        assertTrue(report, report.indexOf("worker.isShutdown") in 0 until report.indexOf("worker.execute"))
        assertTrue("counted only for the sides that are current", "if (built == sidesBuilt) countDrop(event)" in report)
        assertEquals("both ways to a dropped report say the same line", 2, Regex("lateReportLine\\(event\\)").findAll(report).count())
        val line = ProjectionService.lateReportLine(ProjectionEvent.AndroidAutoChanged(AaLinkState.DROPPED))
        assertTrue(line, line.contains("dropped") && line.contains("DROPPED"))
        assertFalse(line, line.contains("Executor") || line.contains("rejected") || line.contains("Task"))
        assertTrue("the counter of the sides built is seen by the reports' threads", "@Volatile private var sidesBuilt" in service)
    }

    @Test
    fun `the release of a service that goes late takes away its own notice of the silent dash, not the next one's`() {
        val release = service.between("private fun releaseAll(", "private fun noteTapDuringStop")
        assertTrue(release, "if (com.reau.app.dash.SilentDash.shared.notice === silentNoticeMine) com.reau.app.dash.SilentDash.shared.notice = null" in release)
        assertTrue(service, "silentNoticeMine = silentNotice" in service)
    }

    // ── the dash's port ─────────────────────────────────────────────────────────────────────────────

    @Test
    fun `the dash is tried with the port's state, and REau's own last link is a failed try and not another app`() {
        val start = live.between("override fun startDash() {", "override fun stopDash()")
        assertTrue(start, "when (setup.dashPort())" in start)
        val taken = start.between("DashPorts.PortState.TAKEN ->", "DashPorts.PortState.OWN ->")
        assertTrue(taken, "held by another app" in taken && "DashLink.TAKEN" in taken)
        val own = start.between("DashPorts.PortState.OWN ->", "DashPorts.PortState.FREE ->")
        assertTrue(own, "DashLink.DROPPED" in own && "DashLink.TAKEN" !in own && "another app" !in own)
        assertTrue(live, "val dashPort: () -> DashPorts.PortState = { DashPorts.receivePortState(say = {" in live)
    }

    @Test
    fun `the sockets count themselves once, when they open and when they close`() {
        assertEquals(1, Regex("openNow\\.incrementAndGet\\(\\)").findAll(socket).count())
        val close = socket.between("override fun close() {", "\n    }\n")
        assertTrue(close, "if (closed.compareAndSet(false, true)) {" in close && "openNow.decrementAndGet()" in close && "lastClosedMs = MonotonicClock.nowMs()" in close)
        assertTrue("a socket that failed to open is not counted: the count goes up after the three are in place", socket.indexOf("openNow.incrementAndGet()") > socket.indexOf("rtpSocket = rtp"))
    }
}
