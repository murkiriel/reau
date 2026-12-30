package com.reau.app.dash

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

/** A session tells its socket the dash answered: with the trial on, what follows the key goes to the dash's own address, and with it off nothing does. */
class DashSessionDirectCommandsTest {
    @get:Rule val phonePorts = PhonePortsRule()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var session: DashSession? = null
    private var fake: FakeDashPeer? = null
    private val direct = DatagramSocket(0, InetAddress.getLoopbackAddress())
    private val arrived = AtomicInteger()
    private val reader = thread(isDaemon = true) {
        val p = DatagramPacket(ByteArray(4096), 4096)
        while (runCatching { direct.receive(p) }.isSuccess) arrived.incrementAndGet()
    }

    @After
    fun tearDown() {
        session?.disconnect()
        scope.cancel()
        fake?.close()
        direct.close()
        reader.join(1_000)
        DashTrials.apply(emptySet(), NoTimeTrial.AS_NOW, debugBuild = true)
    }

    private fun ready() {
        val peer = FakeDashPeer(clock = { System.nanoTime() / 1_000_000L }).also { fake = it }
        val s = DashSession(
            scope,
            socketFactory = {
                DashSocket(null, ctrlDest = peer.ctrlDest, rtpDest = peer.rtpDest, directDest = InetSocketAddress(InetAddress.getLoopbackAddress(), direct.localPort))
            },
        ).also { session = it }
        s.connect("DashFake")
        val end = System.nanoTime() + 8_000_000_000L
        while (s.state.value != DashState.READY) {
            assertTrue("state ${s.state.value}", System.nanoTime() < end)
            Thread.sleep(10)
        }
        s.startStreaming()
        Thread.sleep(500)
    }

    @Test
    fun `off, nothing goes to the dash's own address`() {
        ready()
        assertEquals(0, arrived.get())
    }

    @Test
    fun `on, the key goes as ever and what follows goes to the dash's own address`() {
        DashTrials.apply(setOf(DashTrial.DIRECT_COMMANDS), NoTimeTrial.AS_NOW, debugBuild = true)
        ready()
        assertTrue("the dash has the session's key, by the way of ever", fake!!.sessionKey != null)
        assertTrue("direct: ${arrived.get()}", arrived.get() > 3)
        assertEquals("no route card (05 01) went the old way", 0, fake!!.received.count { it.type == 0x05 && it.sub == 0x01 })
    }
}
