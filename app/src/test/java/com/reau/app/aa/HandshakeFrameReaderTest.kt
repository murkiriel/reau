package com.reau.app.aa

import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket

/**
 * The frames of the version answer are read by the length their header declares: a frame that comes in pieces is put together, and what
 * comes glued behind it stays in the connection for the next read. The usual answer (12 bytes, status 0, as in every one of the 3,788
 * answers of the logs) is the same bytes as before.
 */
class HandshakeFrameReaderTest {
    /** A connection whose reads give what the script says, each arrival apart (a read never joins two), and 0 (a timeout) when it is empty. */
    private class ScriptedConnection(vararg arrivals: ByteArray) : AccessoryConnection {
        private val queue = ArrayDeque(arrivals.map { it.copyOf() })
        val asked = mutableListOf<Int>()
        var closed = false
        override val isSingleMessage = true
        override fun sendBlocking(buf: ByteArray, length: Int, timeout: Int) = length
        override fun recvBlocking(buf: ByteArray, length: Int, timeout: Int, readFully: Boolean): Int {
            asked += length
            if (closed) return -1
            val head = queue.firstOrNull() ?: return 0
            val n = minOf(length, head.size)
            head.copyInto(buf, 0, 0, n)
            if (n == head.size) queue.removeFirst() else queue[0] = head.copyOfRange(n, head.size)
            return n
        }
        fun left() = queue.sumOf { it.size }
        override val isConnected = true
        override fun connect() = true
        override fun disconnect() = Unit
    }

    private var clock = 1_000L
    private val now = { clock }
    private val buffer = ByteArray(Messages.DEF_BUFFER_LENGTH)

    private fun bytes(vararg values: Int) = ByteArray(values.size) { values[it].toByte() }

    /** What Android Auto answers: channel 0, flags 3, length 8, type 2, then major 1, minor 7, status 0. */
    private val answer = bytes(0, 3, 0, 8, 0, 2, 0, 1, 0, 7, 0, 0)

    /** A ByeBye-like frame on channel 0: flags 3, length 4, type 0x000F, 2 bytes. */
    private val bye = bytes(0, 3, 0, 4, 0, 0x0F, 8, 0)

    private fun reader() = HandshakeFrameReader(buffer)

    @Test
    fun `the usual answer, 12 bytes, comes out whole and byte for byte`() {
        val connection = ScriptedConnection(answer)
        assertEquals(12, reader().read(connection, clock + 2_000, now))
        assertArrayEquals(answer, buffer.copyOf(12))
        assertEquals(0, connection.left())
        assertEquals("Messages.versionAnswer reads it as before", "1.7, status 0", Messages.versionAnswer(buffer, 12))
    }

    @Test
    fun `the answer in pieces is put together, even with the header split`() {
        val connection = ScriptedConnection(answer.copyOfRange(0, 3), answer.copyOfRange(3, 7), answer.copyOfRange(7, 12))
        assertEquals(12, reader().read(connection, clock + 2_000, now))
        assertArrayEquals(answer, buffer.copyOf(12))
    }

    @Test
    fun `the answer one byte at a time is put together`() {
        val connection = ScriptedConnection(*Array(12) { answer.copyOfRange(it, it + 1) })
        assertEquals(12, reader().read(connection, clock + 2_000, now))
        assertArrayEquals(answer, buffer.copyOf(12))
    }

    @Test
    fun `a second frame glued to the answer is not read with it`() {
        val connection = ScriptedConnection(answer + bye)
        val r = reader()
        assertEquals(12, r.read(connection, clock + 2_000, now))
        assertArrayEquals(answer, buffer.copyOf(12))
        assertEquals("the bye stays in the connection", bye.size, connection.left())
        assertEquals(bye.size, r.read(connection, clock + 2_000, now))
        assertArrayEquals(bye, buffer.copyOf(bye.size))
        assertEquals(0, connection.left())
    }

    @Test
    fun `each read asks for no more than what the frame still lacks`() {
        val connection = ScriptedConnection(answer + bye)
        reader().read(connection, clock + 2_000, now)
        assertEquals(listOf(6, 6), connection.asked)
    }

    @Test
    fun `a frame cut by the deadline is kept and finished by the next call`() {
        val connection = ScriptedConnection(answer.copyOfRange(0, 8))
        val r = reader()
        assertEquals("nothing more before the deadline", 0, r.read(connection, clock + 2_000, now))
        // The rest comes with the next attempt of the handshake.
        val rest = ScriptedConnection(answer.copyOfRange(8, 12))
        assertEquals(12, r.read(rest, clock + 2_000, now))
        assertArrayEquals(answer, buffer.copyOf(12))
    }

    @Test
    fun `a read that runs past the deadline in the middle of a frame gives up and keeps the half`() {
        var t = 1_000L
        val slow = object : AccessoryConnection by ScriptedConnection() {
            private val parts = ArrayDeque(listOf(answer.copyOfRange(0, 6), answer.copyOfRange(6, 12)))
            override fun recvBlocking(buf: ByteArray, length: Int, timeout: Int, readFully: Boolean): Int {
                val part = parts.removeFirstOrNull() ?: return 0
                part.copyInto(buf)
                t += 3_000 // the second piece came after the deadline of the call
                return part.size
            }
        }
        val r = reader()
        assertEquals(0, r.read(slow, 1_000 + 2_000) { t })
        t = 1_000
        assertEquals(12, r.read(slow, t + 2_000) { t })
        assertArrayEquals(answer, buffer.copyOf(12))
    }

    @Test
    fun `an answer with a length under 2 is the header alone, as a short read was before`() {
        val short = bytes(0, 3, 0, 0, 0, 2, 9, 9)
        val connection = ScriptedConnection(short)
        assertEquals(6, reader().read(connection, clock + 2_000, now))
        assertEquals("the rest is left", 2, connection.left())
    }

    @Test
    fun `silence is 0 and a closed connection is -1`() {
        assertEquals(0, reader().read(ScriptedConnection(), clock + 2_000, now))
        assertEquals(-1, reader().read(ScriptedConnection().apply { closed = true }, clock + 2_000, now))
    }

    @Test
    fun `a connection that ends inside the frame is -1`() {
        val connection = ScriptedConnection(answer.copyOfRange(0, 8))
        val r = reader()
        assertEquals(0, r.read(connection, clock + 2_000, now))
        connection.closed = true
        assertEquals(-1, r.read(connection, clock + 2_000, now))
    }

    @Test
    fun `the wait of a read is what is left of the time, 100 ms at least`() {
        var waited = -1
        val probe = object : AccessoryConnection by ScriptedConnection() {
            override fun recvBlocking(buf: ByteArray, length: Int, timeout: Int, readFully: Boolean): Int {
                waited = timeout
                return 0
            }
        }
        reader().read(probe, clock + 1_500, now)
        assertEquals(1_500, waited)
        reader().read(probe, clock - 50, now)
        assertEquals(100, waited)
    }

    // ── over a real socket, with the real connection ───────────────────────────────────────────────────

    private lateinit var server: ServerSocket
    private lateinit var peer: Socket
    private lateinit var client: Socket

    @Before
    fun connect() {
        server = ServerSocket(0, 1, InetAddress.getLoopbackAddress())
        client = Socket(InetAddress.getLoopbackAddress(), server.localPort)
        peer = server.accept()
    }

    @After
    fun close() {
        runCatching { peer.close() }
        runCatching { client.close() }
        runCatching { server.close() }
    }

    @Test
    fun `over a socket the frame glued behind the answer is still there for the next full read`() {
        val connection = SocketAccessoryConnection(client)
        peer.getOutputStream().apply { write(answer + bye); flush() }
        assertEquals(12, reader().read(connection, System.currentTimeMillis() + 2_000) { System.currentTimeMillis() })
        assertArrayEquals(answer, buffer.copyOf(12))
        val next = ByteArray(bye.size)
        assertEquals(bye.size, connection.recvBlocking(next, next.size, 2_000, true))
        assertArrayEquals(bye, next)
    }

    // ── the handshake reads the answer through it ───────────────────────────────────────────────────────

    @Test
    fun `the handshake reads the answer with the frame reader, within the same time as before`() {
        val transport = java.io.File("src/main/java/com/reau/app/aa/AapTransport.kt").readText()
        val loop = transport.substringAfter("val frames = HandshakeFrameReader(buffer)").substringBefore("Handshake: Ignoring unexpected message")
        assertEquals(true, loop.contains("ret = frames.read(connection, recvDeadline, SystemClock::elapsedRealtime)"))
        assertEquals("no read of the buffer's whole size is left in the answer's loop", false, loop.contains("recvBlocking(buffer, buffer.size"))
        assertEquals("the budget of the exchange is the one it had", true, loop.contains("val versionDeadline = SystemClock.elapsedRealtime() + HANDSHAKE_TIMEOUT_MS"))
        assertEquals("the answer is still accepted whatever its status", true, loop.contains("received = true"))
    }
}
