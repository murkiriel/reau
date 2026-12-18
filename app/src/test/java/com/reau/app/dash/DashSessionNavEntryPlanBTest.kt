package com.reau.app.dash

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicLong

/**
 * The plan B of the quick map-mode entry in a real [DashSession] against [FakeDashPeer]: one session of the process, the connections one after the other. A quick entry's session that fails in its first seconds
 * makes the next entry the old pace (100, 500, 500, 500 ms) once, with the line in the ride log; sessions that hold, or that end by the rider's switch-off, leave every entry at 4×100 ms. The pauses are read
 * through [DashSession.navEntryDelay] (no clock) and the time of the session's own clock is moved by [skew], so no test waits.
 */
class DashSessionNavEntryPlanBTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var fakeDash: FakeDashPeer? = null
    private val skew = AtomicLong(0)
    private val logFile = java.nio.file.Files.createTempFile("plan-b", ".log").toFile()
    private var session: DashSession? = null

    private fun nowMs() = System.nanoTime() / 1_000_000L

    @After
    fun tearDown() {
        session?.disconnect()
        scope.cancel()
        fakeDash?.close()
        com.reau.app.data.RideDiagnostics.testOnlyReset()
        logFile.delete()
    }

    private fun session(): DashSession = session ?: DashSession(
        scope,
        socketFactory = { DashSocket(null, ctrlDest = fakeDash!!.ctrlDest, rtpDest = fakeDash!!.rtpDest) },
        clockMs = { nowMs() + skew.get() },
    ).also { session = it; com.reau.app.data.RideDiagnostics.testOnlySetFile(logFile) }

    private fun await(what: String, until: () -> Boolean) {
        val end = nowMs() + 15_000
        while (!until()) {
            assertTrue("timed out waiting for $what (state ${session?.state?.value})", nowMs() < end)
            Thread.sleep(10)
        }
    }

    /** One connection of the session: its entry's pauses, with the session READY (and STREAMING when [stream]). */
    private fun connection(stream: Boolean): List<Long> {
        val s = session()
        fakeDash?.close()
        fakeDash = FakeDashPeer(clock = ::nowMs)
        val pauses = mutableListOf<Long>()
        s.navEntryDelay = { pauses += it }
        s.connect("DashFake")
        await("READY") { s.state.value == DashState.READY || s.state.value == DashState.ERROR }
        assertEquals(DashState.READY, s.state.value)
        if (stream) {
            s.startStreaming()
            assertEquals(DashState.STREAMING, s.state.value)
        }
        return pauses
    }

    private fun falls(s: DashSession) {
        s.fail("Dash stopped responding — connection lost")
        await("ERROR") { s.state.value == DashState.ERROR }
    }

    private fun ends(s: DashSession) {
        s.disconnect()
        await("IDLE") { s.state.value == DashState.IDLE }
    }

    private fun logged(): List<String> {
        com.reau.app.data.RideDiagnostics.logAndWait("end", "marker", timeoutMs = 10_000)
        return logFile.readLines()
    }

    private val quick = listOf(100L, 100L, 100L, 100L)
    private val old = listOf(100L, 500L, 500L, 500L)

    @Test
    fun `a quick entry's session that falls in STREAMING makes the next entry the old pace, once, and the third is quick again`() {
        assertEquals(quick, connection(stream = true))
        falls(session!!)
        assertEquals(old, connection(stream = true))
        ends(session!!)
        assertEquals(quick, connection(stream = true))
        val lines = logged()
        assertEquals(2, lines.count { DashSession.NAV_ENTRY_LINE in it })
        assertEquals(1, lines.count { DashSession.NAV_ENTRY_OLD_LINE in it })
        val fell = lines.single { "the quick entry's session fell" in it && "next connection enters at the old pace (100/500/500/500 ms)" in it }
        assertTrue(fell, "in STREAMING (Dash stopped responding — connection lost)" in fell)
        assertTrue(lines.indexOfFirst { "the quick entry's session fell" in it } < lines.indexOfFirst { DashSession.NAV_ENTRY_OLD_LINE in it })
    }

    @Test
    fun `a quick entry's session that falls before STREAMING does the same`() {
        assertEquals(quick, connection(stream = false))
        falls(session!!)
        assertEquals(old, connection(stream = false))
        assertTrue(logged().any { "before STREAMING" in it && "the quick entry's session fell" in it })
    }

    @Test
    fun `a session that falls at the old pace changes nothing, and neither does one that falls after 20 s`() {
        connection(stream = true)
        falls(session!!)
        assertEquals(old, connection(stream = true))
        falls(session!!)
        assertEquals(quick, connection(stream = true))
        skew.addAndGet(NavEntryPace.TRIAL_MS + 1_000)
        falls(session!!)
        assertEquals(quick, connection(stream = true))
        assertEquals(1, logged().count { "the quick entry's session fell" in it })
    }

    @Test
    fun `sessions that hold or end by the rider's switch-off leave every entry at 4 times 100 ms, with no old line`() {
        repeat(3) {
            assertEquals(quick, connection(stream = true))
            ends(session!!)
        }
        assertEquals(quick, connection(stream = true))
        val lines = logged()
        assertEquals(4, lines.count { DashSession.NAV_ENTRY_LINE in it })
        assertFalse(lines.any { DashSession.NAV_ENTRY_OLD_LINE in it || "the quick entry's session fell" in it })
    }

    @Test
    fun `a session that fails before its own entry, after a quick one that ended with no fall, changes nothing`() {
        assertEquals(quick, connection(stream = true))
        ends(session!!)
        val s = session!!
        fakeDash?.close()
        fakeDash = FakeDashPeer(clock = ::nowMs).also { it.silent = true } // the dash never answers: the session never gets to its entry
        s.navEntryDelay = { }
        s.connect("DashFake")
        await("the greeting to reach the dash") { fakeDash!!.packetsReceived.get() > 0 }
        falls(s)
        assertEquals(quick, connection(stream = true))
        assertFalse(logged().any { "the quick entry's session fell" in it })
    }

    @Test
    fun `the cards and their order are the same at the old pace`() {
        connection(stream = true)
        val first = order(fakeDash!!)
        falls(session!!)
        connection(stream = true)
        assertEquals(first, order(fakeDash!!))
    }

    private fun order(fake: FakeDashPeer): List<String> = fake.receivedSinceHandshake().mapNotNull {
        when {
            it.type == 0x05 && it.sub == 0x01 -> "title"
            it.type == 0x06 && it.sub == 0x05 -> "nav:%02X".format(it.value.single().toInt() and 0xFF)
            it.type == 0x05 && it.sub == 0x56 -> "projection:%02X".format(it.value.single().toInt() and 0xFF)
            it.type == 0x06 && it.sub == 0x80 -> "start"
            it.type == 0x05 && it.sub == 0x02 -> "card"
            else -> null
        }
    }.take(ENTRY_PACKETS)

    private companion object {
        /** The handshake's two flags, the four cards with their title and flag (12), and the projection flag, the start and the confirming card with its title and flag (5). */
        const val ENTRY_PACKETS = 19
    }
}
