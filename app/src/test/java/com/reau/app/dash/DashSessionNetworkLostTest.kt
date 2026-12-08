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

/**
 * The dash's network lost while a session is streaming on it ([DashSession.networkLost]): the sockets that are bound to it are told and send nothing more, the commands
 * included (ride of 05/12/2026: they went on by the next Wi-Fi the phone joined). A loss of another network, or of none, leaves them alone. A real [DashSession] streaming
 * to [FakeDashPeer] over the loopback; the network is a number here (a JVM test has no Android `Network`, and the session only compares).
 */
class DashSessionNetworkLostTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var session: DashSession? = null
    private var fakeDash: FakeDashPeer? = null
    @Volatile private var socket: DashSocket? = null
    private val logFile = java.nio.file.Files.createTempFile("network-lost", ".log").toFile()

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
            assertTrue("timed out waiting for $what (state ${session?.state?.value})", System.nanoTime() < end)
            Thread.sleep(10)
        }
    }

    private fun streaming(): DashSession {
        com.reau.app.data.RideDiagnostics.testOnlySetFile(logFile)
        val fake = FakeDashPeer(clock = { System.nanoTime() / 1_000_000L }).also { fakeDash = it }
        val s = DashSession(
            scope,
            socketFactory = { DashSocket(null, ctrlDest = fake.ctrlDest, rtpDest = fake.rtpDest).also { sock -> socket = sock } },
        ).also { session = it }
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

    @Test
    fun `the loss of the network the sockets are bound to silences them (what leaves nothing is proved on the socket, in DashSocketNetworkLostTest)`() {
        val s = streaming()
        assertFalse(socket!!.testOnlyNetworkGone())
        assertTrue(s.networkLost(lost = 300, opened = 300))
        assertTrue(socket!!.testOnlyNetworkGone())
        assertFalse("a command is not sent", socket!!.send(ByteArray(17)))
        val lines = logged()
        assertTrue(lines.toString(), lines.any { it.contains("[dash] W: the network of the dash's Wi-Fi is gone") })
    }

    @Test
    fun `the loss of another network, or of none, leaves the sockets as they are`() {
        val s = streaming()
        assertFalse(s.networkLost(lost = 301, opened = 300))
        assertFalse(s.networkLost(lost = null, opened = 300))
        assertFalse(s.networkLost(lost = 300, opened = null))
        assertFalse(socket!!.testOnlyNetworkGone())
        assertTrue(socket!!.send(ByteArray(17)))
    }

    @Test
    fun `a session with no sockets has nothing to silence`() {
        val s = DashSession(scope).also { session = it }
        assertFalse(s.networkLost(lost = 300, opened = 300))
    }
}
