package com.reau.app.dash

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress

/**
 * A socket bound to the dash's network, once that network is gone, sends nothing: ride of 05/12/2026, in which the commands for the dash left by the Wi-Fi the phone joined
 * next, for 3.4 s. The destinations are a socket of the test on the loopback; what did not leak is proved by order, not by a wait: a datagram of the test's own, sent last
 * to the same receiver, must be the next one to arrive, so nothing sent by the dash's socket came before it.
 */
class DashSocketNetworkLostTest {
    @get:Rule val phonePorts = PhonePortsRule()

    private val receiver = DatagramSocket(0, InetAddress.getLoopbackAddress()).also { it.soTimeout = 5_000 }
    private val sender = DatagramSocket()
    private var socket: DashSocket? = null

    private val dest get() = InetSocketAddress(InetAddress.getLoopbackAddress(), receiver.localPort)
    private val packet = ByteArray(17)
    private val video = ByteArray(40) { 7 }

    @After
    fun tearDown() {
        socket?.close()
        receiver.close()
        sender.close()
    }

    private fun open(): DashSocket = DashSocket(ctrlDest = dest, rtpDest = dest).also { socket = it }

    private fun next(): ByteArray {
        val buf = ByteArray(100)
        val p = DatagramPacket(buf, buf.size)
        receiver.receive(p)
        return buf.copyOf(p.length)
    }

    /** What the test sends last, to the receiver: the mark after which nothing of the socket's may have come. */
    private fun sentinel(): ByteArray {
        val mark = ByteArray(3) { 9 }
        sender.send(DatagramPacket(mark, mark.size, dest))
        return mark
    }

    @Test
    fun `before the loss the commands and the video go to the wire`() {
        val s = open()
        assertTrue(s.send(packet))
        assertEquals(17, next().size)
        s.sendRtp(video)
        assertEquals(40, next().size)
        assertFalse(s.testOnlyNetworkGone())
    }

    @Test
    fun `after the loss no command goes, none is reported sent and each is counted as one that did not go`() {
        val s = open()
        val stats = DashStats().also { s.stats = it }
        var numbered = 0
        s.testOnlyAfterSeq = { numbered++ }
        s.networkLost()
        assertTrue(s.testOnlyNetworkGone())
        assertFalse(s.send(packet))
        assertFalse(s.sendBatch(listOf(packet, packet)))
        assertTrue("an empty batch has nothing to send", s.sendBatch(emptyList()))
        assertEquals(3L, stats.totals().txFailed)
        assertEquals(0L, stats.totals().tx)
        assertEquals("a command dropped for the network takes no number and waits for no slot", 0, numbered)
        val mark = sentinel()
        assertEquals("nothing of the dash's socket came before the test's own datagram", mark.toList(), next().toList())
    }

    @Test
    fun `after the loss no video goes either`() {
        val s = open()
        s.networkLost()
        repeat(30) { s.sendRtp(video) }
        val mark = sentinel()
        assertEquals(mark.toList(), next().toList())
    }

    @Test
    fun `the probe of a link that was already suppressed is not sent after the loss, because a probe that works is the one that left by another network`() {
        val s = open()
        repeat(5) { s.testOnlySendFailed(java.io.IOException("link down")) }
        assertTrue(s.testOnlyTxSuppressed())
        s.networkLost()
        repeat(60) { s.send(packet) } // three probes' worth
        s.testOnlySuppressRtp()
        repeat(60) { s.sendRtp(video) }
        val mark = sentinel()
        assertEquals(mark.toList(), next().toList())
    }

    @Test
    fun `a command that took its place before the loss and was held there by a slow thread is dropped, not sent`() {
        val s = open()
        val taken = java.util.concurrent.CountDownLatch(1)
        val lost = java.util.concurrent.CountDownLatch(1)
        s.testOnlyAfterSeq = {
            taken.countDown()
            assertTrue("the loss never came", lost.await(10, java.util.concurrent.TimeUnit.SECONDS))
        }
        var went: Boolean? = null
        val t = Thread { went = s.send(packet) }.also { it.start() }
        assertTrue(taken.await(10, java.util.concurrent.TimeUnit.SECONDS))
        s.networkLost()
        lost.countDown()
        t.join(10_000)
        assertEquals(false, went)
        val mark = sentinel()
        assertEquals(mark.toList(), next().toList())
    }

    @Test
    fun `after the loss a video packet does not even take a slot, so it waits for nothing`() {
        var waits = 0
        val clock = java.util.concurrent.atomic.AtomicLong(0)
        val pacer = SendPacer(nanoTime = { clock.get() }, waitUntil = { waits++ })
        val s = DashSocket(ctrlDest = dest, rtpDest = dest, pacer = pacer).also { socket = it }
        s.sendRtp(video) // takes the first slot; the clock does not move, so the next would wait
        assertEquals(40, next().size)
        s.networkLost()
        repeat(5) { s.sendRtp(video) }
        assertEquals("no wait for a slot after the loss", 0, waits)
    }

    @Test
    fun `a video packet that waited for its slot while the network was lost is dropped, not sent`() {
        val clock = java.util.concurrent.atomic.AtomicLong(0)
        var s: DashSocket? = null
        val pacer = SendPacer(nanoTime = { clock.get() }, waitUntil = { deadline ->
            s!!.networkLost() // the loss comes during the wait for the slot
            clock.set(deadline)
        })
        s = DashSocket(ctrlDest = dest, rtpDest = dest, pacer = pacer).also { socket = it }
        s.sendRtp(video) // the first needs no wait
        assertEquals(40, next().size)
        s.sendRtp(video) // the second waits for its slot, and the loss comes in the wait
        val mark = sentinel()
        assertEquals(mark.toList(), next().toList())
    }

    @Test
    fun `telling the loss twice is harmless and the socket still closes`() {
        val s = open()
        s.networkLost()
        s.networkLost()
        s.close()
        s.close()
        assertTrue(s.testOnlyNetworkGone())
    }

    @Test
    fun `the sockets of the app are opened on a network, never on none`() {
        try {
            DashSocket.onNetwork(null) { null }.close()
            fail("a socket with no network would send through the phone's default one")
        } catch (e: IllegalArgumentException) {
            assertNotNull(e.message)
        }
    }
}
