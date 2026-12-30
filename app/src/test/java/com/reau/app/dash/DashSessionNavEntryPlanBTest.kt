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
import java.util.concurrent.atomic.AtomicLong

/**
 * The plan B of the quick map-mode entry in a real [DashSession] against [FakeDashPeer]: one session of the process, the connections one after the other. A quick entry's session that fails in its first seconds
 * makes the next entry the old pace (100, 500, 500, 500 ms) once, with the line in the ride log; sessions that hold, or that end by the rider's switch-off, leave every entry at 4×100 ms. The pauses are read
 * through [DashSession.navEntryDelay] (no clock) and the time of the session's own clock is moved by [skew], so no test waits.
 */
class DashSessionNavEntryPlanBTest {
    @get:Rule val phonePorts = PhonePortsRule()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var fakeDash: FakeDashPeer? = null
    private val skew = AtomicLong(0)
    private val logFile = java.nio.file.Files.createTempFile("plan-b", ".log").toFile()
    private var session: DashSession? = null
    private val errors = java.util.concurrent.CopyOnWriteArrayList<String>()

    /** What the sockets' factory throws, if anything: a connection that fails before it has sockets (a port in use, a bind Android refuses). */
    @Volatile private var factoryFails: Exception? = null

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
        socketFactory = { factoryFails?.let { e -> throw e }; DashSocket(null, ctrlDest = fakeDash!!.ctrlDest, rtpDest = fakeDash!!.rtpDest) },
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
        errors.clear()
        s.onError = { errors += it }
        s.connect("DashFake")
        await("READY") { s.state.value == DashState.READY || s.state.value == DashState.ERROR }
        assertEquals("errors $errors", DashState.READY, s.state.value)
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
    fun `a session that fails before it has sockets, after a quick one switched off inside 20 s, does not take that one's entry for its own`() {
        assertEquals(quick, connection(stream = true))
        ends(session!!) // the rider's switch-off, a second into the trial: no fall
        val s = session!!
        factoryFails = java.net.BindException("Address already in use")
        s.connect("DashFake")
        await("ERROR") { s.state.value == DashState.ERROR }
        assertFalse(s.entryPace.oldIsNext)
        factoryFails = null
        assertEquals(quick, connection(stream = true))
        assertFalse(logged().any { "the quick entry's session fell" in it })
    }

    @Test
    fun `the failure of a session that connect has replaced is ignored and takes nothing from the one in trial`() {
        connection(stream = true)
        val s = session!!
        s.fail("a late word of an earlier session", generation = s.generation - 1)
        assertFalse(s.entryPace.oldIsNext)
        assertEquals(DashState.STREAMING, s.state.value)
        falls(s) // the real fall still counts
        assertTrue(s.entryPace.oldIsNext)
    }

    @Test
    fun `a failure that comes after disconnect has torn the session down does not count`() {
        connection(stream = true)
        val s = session!!
        ends(s)
        s.fail("Dash stopped responding — connection lost")
        assertFalse(s.entryPace.oldIsNext)
        assertEquals(quick, connection(stream = true))
    }

    @Test
    fun `a failure that loses to the switch-off at its last step does not count`() {
        connection(stream = true)
        val s = session!!
        s.testOnlyBeforeErrorWrite = { s.disconnect() }
        s.fail("Dash stopped responding — connection lost")
        await("IDLE") { s.state.value == DashState.IDLE }
        s.testOnlyBeforeErrorWrite = null
        assertFalse(s.entryPace.oldIsNext)
        assertFalse(logged().any { "the quick entry's session fell" in it })
        assertEquals(quick, connection(stream = true))
    }

    @Test
    fun `fail called twice for the same session writes the fall once and asks for the old pace once`() {
        connection(stream = true)
        val s = session!!
        falls(s)
        s.fail("a second cause of the same failure")
        assertEquals(1, logged().count { "the quick entry's session fell" in it })
        assertEquals(old, connection(stream = true))
        ends(s)
        assertEquals(quick, connection(stream = true))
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
