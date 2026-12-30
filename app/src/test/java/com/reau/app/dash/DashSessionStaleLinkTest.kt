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
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList

/**
 * A real [DashSession] streaming to [FakeDashPeer] over the loopback, and the two ways it is lost with the dash still talking (ride log of
 * 14/11/2026): the dash's Wi-Fi back as another network ([NetworkSwitch]) and the video failing at every send ([RtpStall]). The network is a
 * number here: a JVM test has no Android `Network`, and the session only compares the two.
 */
class DashSessionStaleLinkTest {
    @get:Rule val phonePorts = PhonePortsRule()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var session: DashSession? = null
    private var fakeDash: FakeDashPeer? = null
    @Volatile private var socket: DashSocket? = null
    private val errors = CopyOnWriteArrayList<String>()
    private val down = IOException("sendto failed: ENETUNREACH (Network is unreachable)")
    private val logFile = java.nio.file.Files.createTempFile("stale-link", ".log").toFile()

    @After
    fun tearDown() {
        session?.disconnect()
        scope.cancel()
        fakeDash?.close()
        com.reau.app.data.RideDiagnostics.testOnlyReset()
        logFile.delete()
    }

    private fun await(what: String, timeoutMs: Long = 8_000, until: () -> Boolean) {
        val end = System.nanoTime() + timeoutMs * 1_000_000L
        while (!until()) {
            assertTrue("timed out waiting for $what (state ${session?.state?.value}, errors $errors)", System.nanoTime() < end)
            Thread.sleep(10)
        }
    }

    /** A session streaming to the fake dash, the watches' loop at 50 ms and the video's safety net at 400 ms. */
    private fun streaming(): DashSession {
        com.reau.app.data.RideDiagnostics.testOnlySetFile(logFile)
        val fake = FakeDashPeer(clock = { System.nanoTime() / 1_000_000L }).also { fakeDash = it }
        val s = DashSession(
            scope,
            socketFactory = { DashSocket(null, ctrlDest = fake.ctrlDest, rtpDest = fake.rtpDest).also { sock -> socket = sock } },
            timing = DashSession.Timing(watchdogTickMs = 50, rtpStallMs = 400),
        ).also { session = it }
        s.onError = { errors += it }
        s.connect("DashFake")
        await("the session to be ready") { s.state.value == DashState.READY || s.state.value == DashState.ERROR }
        assertEquals(DashState.READY, s.state.value)
        s.startStreaming()
        fake.ackIdrFrame()
        await("the dash's ack") { s.firstFrameConfirmed }
        return s
    }

    private fun logged(): List<String> {
        com.reau.app.data.RideDiagnostics.logAndWait("end", "marker", timeoutMs = 10_000)
        return logFile.readLines()
    }

    /** The video failing at every send for [forMs], a send every 10 ms, while the dash goes on talking. */
    private fun videoFailsFor(forMs: Long, s: DashSession) {
        val end = System.nanoTime() + forMs * 1_000_000L
        while (System.nanoTime() < end && s.state.value == DashState.STREAMING) {
            socket!!.testOnlyRtpSendFailed(down)
            fakeDash!!.ackPFrame()
            Thread.sleep(10)
        }
    }

    @Test
    fun `the dash's Wi-Fi back as another network loses the session, with its line in the ride log`() {
        val s = streaming()
        assertTrue(s.networkNow(now = 300, opened = 299))
        assertEquals(DashState.ERROR, s.state.value)
        assertEquals(listOf(NetworkSwitch.FAILURE), errors.toList())
        val lines = logged()
        assertTrue(lines.toString(), lines.any { it.endsWith("[session] W: " + NetworkSwitch.line(299, 300)) })
        assertTrue(lines.toString(), lines.any { it.contains("session fail: " + NetworkSwitch.FAILURE) })
    }

    @Test
    fun `a long stall of the video's way out with the dash alive is written down and leaves the session streaming`() {
        val s = streaming()
        var now = 10_000L
        val watch = com.reau.app.stream.OutputWatch(
            clockMs = { now }, panelHeardAgoMs = { 100L }, stacks = { "stacks" }, write = { com.reau.app.data.RideDiagnostics.log("video", it) },
        )
        watch.drawn()
        watch.emitStarted()
        watch.emitEnded()
        watch.emitStarted()
        while (now < 70_000L) {
            now += 500
            watch.drawn()
            watch.tick()
        }
        watch.close()
        Thread.sleep(200)
        assertEquals(DashState.STREAMING, s.state.value)
        assertTrue(errors.toString(), errors.isEmpty())
        val lines = logged()
        assertTrue(lines.toString(), lines.any { "output stalled" in it })
        assertTrue(lines.toString(), lines.any { "output still stalled when the stream ended, after 60.0 s" in it })
        assertFalse(lines.toString(), lines.any { "session fail" in it })
    }

    /**
     * A session whose [DashSession.testOnlyAfterSocketOpened] runs [inTheWindow] on the session's own thread, the moment the race can happen (the sockets are in place, the jobs
     * not launched yet), and which [openSockets] ends with [DashSession.testOnlyAfterJobs]: the jobs are looked at there, once the opening is over, not by waiting.
     */
    private fun endedInTheWindow(inTheWindow: (DashSession) -> Unit): DashSession {
        com.reau.app.data.RideDiagnostics.testOnlySetFile(logFile)
        val fake = FakeDashPeer(clock = { System.nanoTime() / 1_000_000L }).also { fakeDash = it }
        val s = DashSession(
            scope,
            socketFactory = { DashSocket(null, ctrlDest = fake.ctrlDest, rtpDest = fake.rtpDest).also { sock -> socket = sock } },
            timing = DashSession.Timing(watchdogTickMs = 50, rtpStallMs = 400),
        ).also { session = it }
        s.onError = { errors += it }
        val opened = java.util.concurrent.CountDownLatch(1)
        s.testOnlyAfterSocketOpened = { inTheWindow(s) }
        s.testOnlyAfterJobs = { opened.countDown() }
        s.connect("DashFake")
        assertTrue("the sockets' opening ended", opened.await(8, java.util.concurrent.TimeUnit.SECONDS))
        return s
    }

    /**
     * The jobs the opening of the sockets launches (the receive loop, the heartbeat, the stats line), not the session coroutine: it is the one running the hook and, ended by it, is
     * not what the test is about.
     */
    private fun launchedJobs(s: DashSession): Set<String> = s.testOnlyActiveJobs() - "session"

    @Test
    fun `a failure between the sockets being in place and the jobs being launched leaves no job of the failed session running`() {
        // The order of the race: the sockets are in place, [networkNow] (another thread in the app) fails the session, and only then are the jobs launched.
        val s = endedInTheWindow { assertTrue(it.networkNow(now = 300, opened = 299)) }
        assertEquals("a job of the failed session was launched", emptySet<String>(), launchedJobs(s))
        assertEquals(listOf(NetworkSwitch.FAILURE), errors.toList())
        assertEquals(DashState.ERROR, s.state.value)
    }

    @Test
    fun `a switch-off between the sockets being in place and the jobs being launched leaves no job of the ended session running`() {
        val s = endedInTheWindow { it.disconnect() }
        assertEquals("a job of the ended session was launched", emptySet<String>(), launchedJobs(s))
        assertEquals(DashState.IDLE, s.state.value)
        assertTrue(errors.toString(), errors.isEmpty())
    }

    @Test
    fun `a job launched late by a session that was replaced leaves the jobs of the session that came after it running`() {
        com.reau.app.data.RideDiagnostics.testOnlySetFile(logFile)
        val fake = FakeDashPeer(clock = { System.nanoTime() / 1_000_000L }).also { fakeDash = it }
        val s = DashSession(
            scope,
            socketFactory = { DashSocket(null, ctrlDest = fake.ctrlDest, rtpDest = fake.rtpDest).also { sock -> socket = sock } },
            timing = DashSession.Timing(watchdogTickMs = 50, rtpStallMs = 400),
        ).also { session = it }
        s.onError = { errors += it }
        val firstLink = java.util.concurrent.atomic.AtomicBoolean(true)
        val firstThread = java.util.concurrent.atomic.AtomicReference<Thread>()
        val nextLinkJobs = java.util.concurrent.atomic.AtomicReference<Set<String>>()
        val nextWindow = java.util.concurrent.atomic.AtomicLong()
        val windowAtEnd = java.util.concurrent.atomic.AtomicLong()
        val older = java.util.concurrent.CountDownLatch(1)
        // The first link is lost in the window and the next begins and launches its jobs, and only then does the first one launch its own (it was between two steps).
        s.testOnlyAfterSocketOpened = {
            if (firstLink.getAndSet(false)) {
                firstThread.set(Thread.currentThread())
                s.fail("the first link was lost")
                s.connect("DashFake")
                await("the next link's jobs") { s.testOnlyActiveJobs().containsAll(setOf("rx", "heartbeat", "stats")) }
                nextWindow.set(s.testOnlyStatsWindowStartMs())
                Thread.sleep(30) // the clock moves on, so a window started over by the late launcher would read later
            }
        }
        // Both sessions end their opening here: the one that counts is the first's (the thread that ran the hook above), when its own jobs were launched and, as the session is over, cancelled.
        s.testOnlyAfterJobs = { if (Thread.currentThread() === firstThread.get()) { nextLinkJobs.set(s.testOnlyActiveJobs()); windowAtEnd.set(s.testOnlyStatsWindowStartMs()); older.countDown() } }
        s.connect("DashFake")
        assertTrue("the first session's opening ended", older.await(8, java.util.concurrent.TimeUnit.SECONDS))
        assertTrue(
            "a late job of the replaced session cancelled or took the place of the next link's: ${nextLinkJobs.get()}",
            nextLinkJobs.get().containsAll(setOf("rx", "heartbeat", "stats")),
        )
        assertEquals("a stats line turned away started the next link's window over", nextWindow.get(), windowAtEnd.get())
    }

    @Test
    fun `every loop of a stream belongs to the session that started it`() {
        val s = streaming()
        val owners = s.testOnlySlotOwners()
        val current = owners.getValue("current")
        assertTrue(owners.toString(), current > 0)
        listOf("rx", "heartbeat", "stats", "projHb", "routeCard", "navInfo", "cards").forEach { name ->
            assertEquals("the $name loop does not carry its session's number: $owners", current, owners.getValue(name))
        }
    }

    @Test
    fun `the same network again leaves the session as it is`() {
        val s = streaming()
        assertFalse(s.networkNow(now = 299, opened = 299))
        assertFalse("a session bound to no network", s.networkNow(now = 300))
        Thread.sleep(200)
        assertEquals(DashState.STREAMING, s.state.value)
        assertTrue(errors.toString(), errors.isEmpty())
    }

    @Test
    fun `the same network handed back after its loss silenced the socket loses the session`() {
        val s = streaming()
        socket!!.openedOn = 299
        assertTrue(s.networkLost(299)) // the manager judged the network dead: the socket sends nothing more, though Android never lost it
        assertFalse("the manager asks for it again and Android hands the very same one", NetworkSwitch.changed(opened = 299, now = 299))
        assertTrue(s.networkNow(now = 299, opened = 299))
        assertEquals(DashState.ERROR, s.state.value)
        assertEquals(listOf(NetworkSwitch.SILENCED_FAILURE), errors.toList())
        val lines = logged()
        assertTrue(lines.toString(), lines.any { it.endsWith("[session] W: " + NetworkSwitch.silencedLine(299)) })
    }

    @Test
    fun `another network, and the socket silenced as well, is told as a switch of network`() {
        val s = streaming()
        socket!!.networkLost()
        assertTrue(s.networkNow(now = 300, opened = 299))
        assertEquals(listOf(NetworkSwitch.FAILURE), errors.toList())
        val lines = logged()
        assertTrue(lines.toString(), lines.any { it.endsWith("[session] W: " + NetworkSwitch.line(299, 300)) })
        assertFalse(lines.toString(), lines.any { it.contains(NetworkSwitch.silencedLine(300)) })
    }

    @Test
    fun `a silenced socket and no network known is not told apart from a session left alone`() {
        val s = streaming()
        socket!!.networkLost()
        assertFalse(s.networkNow(now = null, opened = 299))
        Thread.sleep(200)
        assertEquals(DashState.STREAMING, s.state.value)
        assertTrue(errors.toString(), errors.isEmpty())
    }

    @Test
    fun `the same network with the socket not silenced is still left alone`() {
        val s = streaming()
        socket!!.openedOn = 299
        assertFalse(s.networkLost(298)) // another network's loss
        assertFalse(s.networkNow(now = 299, opened = 299))
        Thread.sleep(200)
        assertEquals(DashState.STREAMING, s.state.value)
        assertTrue(errors.toString(), errors.isEmpty())
    }

    @Test
    fun `with no session open another network is nothing to lose`() {
        val s = DashSession(scope).also { session = it }
        assertFalse(s.networkNow(now = 300, opened = 299))
        assertEquals(DashState.IDLE, s.state.value)
    }

    @Test
    fun `after a session failed another network does not fail it again`() {
        val s = streaming()
        s.fail("Dash stopped responding — connection lost")
        assertFalse(s.networkNow(now = 300, opened = 299))
        assertEquals(listOf("Dash stopped responding — connection lost"), errors.toList())
    }

    @Test
    fun `the video failing past the limit loses the session with the dash still talking`() {
        val s = streaming()
        videoFailsFor(3_000, s)
        await("the session to be lost", timeoutMs = 2_000) { s.state.value == DashState.ERROR }
        assertEquals(listOf(RtpStall.FAILURE), errors.toList())
        val lines = logged()
        assertTrue(lines.toString(), lines.any { it.contains("[error] E: RTP watchdog: every video send failed for ") && it.endsWith("→ link lost") })
    }

    @Test
    fun `a short failure of the video that mends itself leaves the session streaming`() {
        val s = streaming()
        videoFailsFor(200, s) // suppressed (more than five failures), but well inside the 400 ms
        assertTrue(socket!!.testOnlyRtpSuppressed())
        repeat(20) { s.sendRtp(ByteArray(12)) } // the 20th is the probe, and the loopback takes it
        assertFalse(socket!!.testOnlyRtpSuppressed())
        Thread.sleep(800) // twice the limit, sixteen turns of the watch
        assertEquals(DashState.STREAMING, s.state.value)
        assertTrue(errors.toString(), errors.isEmpty())
    }

    @Test
    fun `a video that fails only now and then is never a stall`() {
        val s = streaming()
        val end = System.nanoTime() + 1_000_000_000L
        while (System.nanoTime() < end) {
            repeat(3) { socket!!.testOnlyRtpSendFailed(down) }
            s.sendRtp(ByteArray(12))
            Thread.sleep(20)
        }
        assertEquals(DashState.STREAMING, s.state.value)
        assertTrue(errors.toString(), errors.isEmpty())
    }
}
