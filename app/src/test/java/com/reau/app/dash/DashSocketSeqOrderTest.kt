package com.reau.app.dash

import com.reau.app.dash.protocol.DashCommands
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.SocketTimeoutException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * The rolling seq byte of the control channel (01/12/2026): the number is taken and the datagram is sent in one step, so two threads sending at once leave in the
 * order of their numbers (measured in the dash's behaviour: a command out of the order of its number is dropped and does not renew the dash's silence watch).
 * A real loopback "dash" hears the datagrams; the pacing is off, so nothing but the socket's own lock keeps two senders apart.
 */
class DashSocketSeqOrderTest {
    @get:Rule val phonePorts = PhonePortsRule()

    private var socket: DashSocket? = null
    private var fakeDash: DatagramSocket? = null
    private val command = DashCommands.projectionFrame()

    @After
    fun tearDown() {
        socket?.close()
        fakeDash?.close()
    }

    private fun open(): Pair<DashSocket, DatagramSocket> {
        val dash = DatagramSocket(InetSocketAddress(InetAddress.getLoopbackAddress(), 0)).also { fakeDash = it }
        dash.receiveBufferSize = RECEIVE_BUFFER
        val to = InetSocketAddress(InetAddress.getLoopbackAddress(), dash.localPort)
        return DashSocket(ctrlDest = to, rtpDest = to, pacer = SendPacer(gapNs = 0L)).also { socket = it } to dash
    }

    /** The seq byte of each K1G datagram [dash] hears until it is quiet for [quietMs], in the order they arrive. */
    private fun seqsHeard(dash: DatagramSocket, quietMs: Int = QUIET_MS): List<Int> {
        val seqs = ArrayList<Int>()
        val buffer = ByteArray(2_048)
        dash.soTimeout = quietMs
        while (true) {
            val p = DatagramPacket(buffer, buffer.size)
            try {
                dash.receive(p)
            } catch (_: SocketTimeoutException) {
                return seqs
            }
            val bytes = buffer.copyOf(p.length)
            val k = (0..bytes.size - 4).first { i -> bytes[i] == 'K'.code.toByte() && bytes[i + 1] == '1'.code.toByte() && bytes[i + 2] == 'G'.code.toByte() && bytes[i + 3] == ' '.code.toByte() }
            seqs += bytes[k + 4].toInt() and 0xFF
        }
    }

    @Test
    fun `a command that took its number and is not sent yet is not passed by the next one`() {
        val (s, dash) = open()
        val firstHeld = CountDownLatch(1)
        val release = CountDownLatch(1)
        val taken = AtomicInteger()
        // Only the first command is held, right after its number was taken and before its datagram goes out.
        s.testOnlyAfterSeq = {
            if (taken.getAndIncrement() == 0) {
                firstHeld.countDown()
                release.await(HELD_MAX_S, TimeUnit.SECONDS)
            }
        }
        val first = thread { s.send(command) }
        assertTrue("the first command took its number", firstHeld.await(HELD_MAX_S, TimeUnit.SECONDS))
        val second = thread { s.send(command) }
        // The second one has a number after the first's: it must wait for the first to leave, not go out in front of it.
        second.join(WAIT_FOR_THE_SECOND_MS)
        assertTrue("the second command waits while the first holds its number", second.isAlive)
        assertEquals("nothing has reached the dash while the first is held", emptyList<Int>(), seqsHeard(dash, QUIET_MS))
        release.countDown()
        first.join(HELD_MAX_S * 1_000)
        second.join(HELD_MAX_S * 1_000)
        assertEquals("on the wire in the order of their numbers", listOf(0, 1), seqsHeard(dash))
    }

    @Test
    fun `commands sent from several threads at once arrive in the order of their numbers, none skipped`() {
        val (s, dash) = open()
        val threads = 4
        val each = 40
        val go = CountDownLatch(1)
        val senders = List(threads) { thread { go.await(); repeat(each) { s.send(command) } } }
        go.countDown()
        senders.forEach { it.join(HELD_MAX_S * 1_000) }
        val heard = seqsHeard(dash)
        assertEquals("every command was heard", threads * each, heard.size)
        assertEquals("one number after the other, in the order they arrived", List(threads * each) { it % 256 }, heard)
        assertFalse("the senders have all ended", senders.any { it.isAlive })
    }

    private companion object {
        const val RECEIVE_BUFFER = 1 shl 20
        const val QUIET_MS = 300
        const val HELD_MAX_S = 5L
        const val WAIT_FOR_THE_SECOND_MS = 300L
    }
}
