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

/**
 * The dash's network lost while a session is streaming on it ([DashSession.networkLost]): the sockets that are bound to it are told and send nothing more, the commands
 * included (ride of 05/12/2026: they went on by the next Wi-Fi the phone joined). A loss of another network, or of none, leaves them alone. A real [DashSession] streaming
 * to [FakeDashPeer] over the loopback; the network is a number here (a JVM test has no Android `Network`, and the session only compares).
 */
class DashSessionNetworkLostTest {
    @get:Rule val phonePorts = PhonePortsRule()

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

    /** A session streaming to a fake dash, its sockets opened on [network] (a number here);. */
    private fun streaming(network: Any? = 300): DashSession {
        com.reau.app.data.RideDiagnostics.testOnlySetFile(logFile)
        val fake = FakeDashPeer(clock = { System.nanoTime() / 1_000_000L }).also { fakeDash = it }
        val s = DashSession(
            scope,
            socketFactory = {
                DashSocket(null, ctrlDest = fake.ctrlDest, rtpDest = fake.rtpDest).also { sock ->
                    socket = sock
                }
            },
        ).also { session = it }
        connectAndStream(s, fake)
        socket!!.openedOn = network // what a real socket has from the network it was opened on (the session's own connect passes none here)
        return s
    }

    private fun connectAndStream(s: DashSession, fake: FakeDashPeer) {
        s.connect("DashFake")
        await("the session to be ready") { s.state.value == DashState.READY || s.state.value == DashState.ERROR }
        assertEquals(DashState.READY, s.state.value)
        s.startStreaming()
        fake.ackIdrFrame()
        await("the dash's ack") { s.firstFrameConfirmed }
    }

    /** What the Wi-Fi manager does with a loss of [lost] while it holds [held]: the session is told as the manager tells it; true when it is the link's loss. */
    private fun hear(s: DashSession, lost: Any?, held: Any?): Boolean {
        val reaction = NetworkLoss.ofRequest(lost, held)
        if (reaction.tellSockets) s.networkLost(lost)
        return reaction.linkLost
    }

    private fun logged(): List<String> {
        com.reau.app.data.RideDiagnostics.logAndWait("end", "marker", timeoutMs = 10_000)
        return logFile.readLines()
    }

    @Test
    fun `the loss of the network the socket was opened on silences it`() {
        val s = streaming()
        assertFalse(socket!!.testOnlyNetworkGone())
        assertTrue(s.networkLost(300))
        assertTrue(socket!!.testOnlyNetworkGone())
        assertFalse("a command is not sent", socket!!.send(ByteArray(17)))
        val lines = logged()
        assertTrue(lines.toString(), lines.any { it.contains("[dash] W: the network of the dash's Wi-Fi is gone") })
    }

    @Test
    fun `the loss of another network, or of none, leaves the socket as it is`() {
        val s = streaming()
        assertFalse(s.networkLost(301))
        assertFalse(s.networkLost(null))
        assertFalse(socket!!.testOnlyNetworkGone())
        assertTrue(socket!!.send(ByteArray(17)))
    }

    @Test
    fun `an old network lost after the manager holds the new one still silences the socket opened on it`() {
        val s = streaming(network = 300)
        // The manager holds 301 now (the link N1 to N2), and Android says 300 is lost: told first, then judged not to be the link's.
        assertFalse(hear(s, 300, held = 301))
        assertTrue("the socket of the old network sends nothing", socket!!.testOnlyNetworkGone())
        assertFalse(socket!!.send(ByteArray(17)))
    }

    @Test
    fun `a network the manager had already let go of, lost later, still silences the socket opened on it`() {
        val s = streaming(network = 300)
        assertFalse(hear(s, 300, held = null))
        assertTrue(socket!!.testOnlyNetworkGone())
    }

    @Test
    fun `the loss of an old network does not silence the socket of the new one`() {
        val s = streaming(network = 301)
        assertFalse(hear(s, 300, held = 301))
        assertFalse(socket!!.testOnlyNetworkGone())
        assertTrue(socket!!.send(ByteArray(17)))
    }

    @Test
    fun `a socket with no network is never silenced by the loss of a network`() {
        val s = streaming(network = null)
        assertFalse(s.networkLost(300))
        assertFalse(socket!!.boundTo(300))
        assertFalse(socket!!.boundTo(null))
        assertTrue(socket!!.send(ByteArray(17)))
    }

    @Test
    fun `a session with no sockets has nothing to silence`() {
        val s = DashSession(scope).also { session = it }
        assertFalse(s.networkLost(300))
    }

    @Test
    fun `a loss that came while the sockets were being opened silences them as soon as they are in place`() {
        val s = DashSession(scope).also { session = it }
        assertFalse("no socket yet: nothing to tell", s.networkLost(300))
        val sock = DashSocket(null)
        try {
            s.socketOpened(sock, 300)
            assertTrue("the loss is not forgotten", sock.testOnlyNetworkGone())
        } finally {
            sock.close()
        }
    }

    @Test
    fun `an old network lost late does not wipe the loss of the new one that came before it`() {
        val s = DashSession(scope).also { session = it }
        assertFalse(s.networkLost(301)) // the sockets of the link on 301 are being opened, and 301 goes
        assertFalse(s.networkLost(300)) // then 300, the old one, said late
        val sock = DashSocket(null)
        try {
            assertTrue("born silenced", s.socketOpened(sock, 301))
            assertTrue("301's loss is not forgotten", sock.testOnlyNetworkGone())
        } finally {
            sock.close()
        }
    }

    @Test
    fun `the loss kept for the other network stays for its own sockets`() {
        val s = DashSession(scope).also { session = it }
        s.networkLost(300)
        s.networkLost(301)
        val first = DashSocket(null)
        val second = DashSocket(null)
        try {
            assertTrue(s.socketOpened(first, 301))
            assertTrue("300's was not let go with 301's", s.socketOpened(second, 300))
            assertTrue(second.testOnlyNetworkGone())
        } finally {
            first.close()
            second.close()
        }
    }

    @Test
    fun `sockets born silenced are told so, and the next ones on the same network are not`() {
        val s = DashSession(scope).also { session = it }
        s.networkLost(300) // the manager judged it dead with no socket yet; Android never lost it and hands it back
        val first = DashSocket(null)
        val second = DashSocket(null)
        try {
            assertTrue(s.socketOpened(first, 300))
            assertTrue(first.testOnlyNetworkGone())
            assertFalse("no loop: the loss was told once", s.socketOpened(second, 300))
            assertFalse(second.testOnlyNetworkGone())
            assertFalse("a socket with no network", s.socketOpened(DashSocket(null).also { it.close() }, null))
        } finally {
            first.close()
            second.close()
        }
    }

    @Test
    fun `an old network lost late does not silence the sockets of the link on the new one`() {
        val s = DashSession(scope).also { session = it }
        assertFalse(s.networkLost(300)) // the old network goes
        val fresh = DashSocket(null)
        try {
            s.socketOpened(fresh, 301) // the new link, on the new network
            assertFalse("the new link's socket is not the old one's", fresh.testOnlyNetworkGone())
            assertFalse("and the old one's loss, said again late, leaves it alone", s.networkLost(300))
            assertFalse(fresh.testOnlyNetworkGone())
            assertTrue(s.networkLost(301))
            assertTrue(fresh.testOnlyNetworkGone())
        } finally {
            fresh.close()
        }
    }

    @Test
    fun `the same network lost and then coming back does not silence the sockets of the next link for ever`() {
        val s = DashSession(scope).also { session = it }
        val first = DashSocket(null)
        val second = DashSocket(null)
        try {
            s.socketOpened(first, 300)
            assertTrue(s.networkLost(300))
            assertTrue(first.testOnlyNetworkGone())
            s.socketOpened(second, 300) // the number comes back (Android gives it again): a new link on it
            assertFalse("the loss was told to its socket and is over", second.testOnlyNetworkGone())
        } finally {
            first.close()
            second.close()
        }
    }

    @Test
    fun `a loss kept for sockets that were not in place is used once, not for the next ones too`() {
        val s = DashSession(scope).also { session = it }
        assertFalse(s.networkLost(300))
        val first = DashSocket(null)
        val second = DashSocket(null)
        try {
            s.socketOpened(first, 300)
            assertTrue(first.testOnlyNetworkGone())
            s.socketOpened(second, 300)
            assertFalse("what was kept is let go once it was told", second.testOnlyNetworkGone())
        } finally {
            first.close()
            second.close()
        }
    }

    @Test
    fun `sockets with no network are never silenced by the loss that was kept, nor by none`() {
        val s = DashSession(scope).also { session = it }
        val none = DashSocket(null)
        val other = DashSocket(null)
        try {
            s.socketOpened(none, null)
            assertFalse("no loss kept", none.testOnlyNetworkGone())
            s.networkLost(300)
            s.socketOpened(other, null)
            assertFalse("a loss kept is of a network, and these have none", other.testOnlyNetworkGone())
        } finally {
            none.close()
            other.close()
        }
    }

    @Test
    fun `after a loss and a new connection the new socket sends`() {
        val s = streaming(network = 300)
        val old = socket!!
        assertTrue(s.networkLost(300))
        assertFalse(old.send(ByteArray(17)))
        s.disconnect()
        // The next link: another fake dash, its sockets on the new network.
        fakeDash?.close()
        val next = FakeDashPeer(clock = { System.nanoTime() / 1_000_000L }).also { fakeDash = it }
        val s2 = DashSession(
            scope,
            socketFactory = { DashSocket(null, ctrlDest = next.ctrlDest, rtpDest = next.rtpDest).also { sock -> socket = sock } },
        ).also { session = it }
        connectAndStream(s2, next)
        socket!!.openedOn = 301
        assertFalse("the old loss, said again, is not this socket's", s2.networkLost(300))
        assertTrue(socket!!.send(ByteArray(17)))
        assertTrue("the new link talks to its dash", next.packetsReceived.get() > 0)
    }

    @Test
    fun `a session with no network fails in a way that can be tried again, and the next try opens`() {
        com.reau.app.data.RideDiagnostics.testOnlySetFile(logFile)
        val fake = FakeDashPeer(clock = { System.nanoTime() / 1_000_000L }).also { fakeDash = it }
        val errors = java.util.concurrent.CopyOnWriteArrayList<String>()
        var tries = 0
        val s = DashSession(
            scope,
            socketFactory = { network ->
                tries++
                if (tries == 1) DashSocket.onNetwork(network) { null } else DashSocket(null, ctrlDest = fake.ctrlDest, rtpDest = fake.rtpDest).also { socket = it }
            },
        ).also { session = it }
        s.onError = { errors += it }
        s.connect("DashFake", null)
        await("the failure of the try with no network") { s.state.value == DashState.ERROR }
        assertEquals("no socket was opened and none is left", 1, tries)
        assertTrue(errors.toString(), errors.isNotEmpty())
        s.connect("DashFake", null)
        await("the next try to be ready") { s.state.value == DashState.READY }
        assertEquals(2, tries)
    }
}
