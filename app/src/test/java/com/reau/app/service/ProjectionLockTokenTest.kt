package com.reau.app.service

import java.io.Closeable
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import kotlin.concurrent.thread
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The port in use is not yet the other REau: the holder answers with a token and the one that lost the bind asks ([ProjectionLock.probeLoopback]). Real sockets on a free port: the other REau
 * (a real lock), a stranger that listens and never answers, one that answers with garbage, one that listens on every address, and a port nobody holds any more.
 */
class ProjectionLockTokenTest {
    private val toClose = mutableListOf<Closeable>()

    @After
    fun closeEverything() = toClose.forEach { runCatching { it.close() } }

    private fun freePort(): Int = ServerSocket(0).use { it.localPort }

    private val owner = Any()

    /** A lock like the app's own, on [port] (the probe and the open are the real ones), made to give up the wait of the probe quickly where a test needs it. */
    private fun realLock(port: Int) = ProjectionLock(probe = { ProjectionLock.probeLoopback(port) }) {
        try {
            ProjectionLock.openLoopback(port).also { toClose += it }
        } catch (e: java.net.BindException) {
            // a JVM words "address in use" in the machine's language, which no rule can read: given the English words the system's own message has elsewhere (see ProjectionLockTest)
            throw java.net.BindException("Address already in use (Bind failed)").apply { initCause(e) }
        }
    }

    /** A stranger on [port]: it listens and accepts, and [answer] is what it writes (null: nothing, the connection is held open). */
    private fun stranger(port: Int, bindTo: InetAddress?, answer: String?): ServerSocket {
        val server = ServerSocket(port, 5, bindTo).also { toClose += it }
        thread(isDaemon = true) {
            val held = mutableListOf<Socket>()
            while (!server.isClosed) {
                try {
                    val client = server.accept()
                    if (answer != null) {
                        client.getOutputStream().write(answer.toByteArray())
                        client.close()
                    } else {
                        held += client
                    }
                } catch (_: java.io.IOException) {
                    break
                }
            }
            held.forEach { runCatching { it.close() } }
        }
        return server
    }

    private val loopback = InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1))

    @Test
    fun `the other REau answers with the token, so the one that lost the bind says the other holds it`() {
        val port = freePort()
        val first = realLock(port)
        val second = realLock(port)
        assertEquals(ProjectionLock.Outcome.ACQUIRED, first.acquire(owner))
        assertEquals(ProjectionLock.Outcome.OTHER_HOLDS, second.acquire(owner))
        assertFalse(second.holds())
        assertTrue(ProjectionLock.probeLoopback(port))
        first.release(owner)
    }

    @Test
    fun `a stranger on the loopback port that listens and never answers is not the other REau, and the wait is short`() {
        val port = freePort()
        stranger(port, loopback, answer = null)
        val lock = realLock(port)
        val began = System.nanoTime()
        assertEquals(ProjectionLock.Outcome.UNAVAILABLE, lock.acquire(owner))
        val ms = (System.nanoTime() - began) / 1_000_000
        assertTrue("it waited for the token about ${ProjectionLock.PROBE_TIMEOUT_MS} ms, not forever: $ms ms", ms < 5 * ProjectionLock.PROBE_TIMEOUT_MS)
        assertNotNull("the log can say why", lock.lastError)
        assertTrue(lock.lastError!!.message!!.contains("not a REau app"))
        assertFalse(lock.holds())
    }

    @Test
    fun `a stranger that answers with garbage is not the other REau`() {
        for (garbage in listOf("HTTP/1.1 400 Bad Request\r\n\r\n", "REAU2\n", "reau1\n", "REAU1X\n", "\n", "SSH-2.0-OpenSSH\r\n", "REAU1\r\n", "REAU1\nREAU1\n", "REAU1\nX", "REAU1")) {
            val port = freePort()
            stranger(port, loopback, garbage)
            val lock = realLock(port)
            assertEquals(garbage, ProjectionLock.Outcome.UNAVAILABLE, lock.acquire(owner))
            assertNotNull(lock.lastError)
        }
    }

    @Test
    fun `a stranger that listens on every address takes the bind away and is not the other REau either`() {
        val port = freePort()
        stranger(port, bindTo = null, answer = null)
        val lock = realLock(port)
        assertEquals(ProjectionLock.Outcome.UNAVAILABLE, lock.acquire(owner))
        assertFalse(lock.holds())
    }


    @Test
    fun `a stranger that floods the connection is stopped at a few bytes and is not the other REau`() {
        val port = freePort()
        stranger(port, loopback, "REAU1\n".repeat(20_000))
        val began = System.nanoTime()
        assertFalse(ProjectionLock.probeLoopback(port))
        assertTrue("it read a few bytes and went, it did not drain the flood", (System.nanoTime() - began) / 1_000_000 < 1_500)
    }

    @Test
    fun `the holder socket has SO_REUSEADDR on, set before the bind, and listens on the loopback only`() {
        val port = freePort()
        (ProjectionLock.openLoopback(port) as TokenServer).use { server ->
            assertTrue("TIME_WAIT of the probes must not keep a start from taking the port again", server.socket.reuseAddress)
            assertTrue(server.socket.inetAddress.isLoopbackAddress)
            assertEquals(port, server.socket.localPort)
        }
    }

    @Test
    fun `after many probes, each leaves a connection of the holder's side to wait out, and the lock is taken again at once`() {
        val port = freePort()
        val lock = realLock(port)
        assertEquals(ProjectionLock.Outcome.ACQUIRED, lock.acquire(owner))
        repeat(40) { assertTrue(ProjectionLock.probeLoopback(port)) }
        assertTrue(lock.release(owner))
        assertEquals("a Ligar right after the release, with the probes' leftovers still on the port", ProjectionLock.Outcome.ACQUIRED, lock.acquire(owner))
        lock.release(owner)
    }

    @Test
    fun `a thread that cannot start frees the port and fails as an IOException, which the lock takes as not opened`() {
        val port = freePort()
        val cannot = { _: Runnable -> object : Thread() { override fun start() = throw OutOfMemoryError("no memory for a thread") } }
        val server = ServerSocket(port, 1, loopback)
        val failed = runCatching { TokenServer(server, cannot) }.exceptionOrNull()
        assertTrue("an IOException, whatever went wrong: $failed", failed is java.io.IOException)
        assertTrue("the cause is kept", failed!!.cause is OutOfMemoryError)
        assertTrue("the port is not left held with nobody to answer", server.isClosed)
        ServerSocket(port, 1, loopback).close()
        val lock = ProjectionLock(probe = { false }) { TokenServer(ServerSocket(port, 1, loopback), cannot) }
        assertEquals(ProjectionLock.Outcome.UNAVAILABLE, lock.acquire(owner))
        assertFalse(lock.holds())
        assertNotNull(lock.lastError)
        ServerSocket(port, 1, loopback).close()
    }

    /** A server that cannot accept: it fails as [failure] says every time. */
    private class FailingAccept(port: Int, private val failure: () -> Exception) : ServerSocket(port, 1, InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1))) {
        override fun accept(): Socket = throw failure()
    }

    private fun untilTrue(condition: () -> Boolean): Boolean {
        val end = System.nanoTime() + 3_000_000_000L
        while (!condition() && System.nanoTime() < end) Thread.sleep(20)
        return condition()
    }

    @Test
    fun `an unexpected exception of the accept ends the thread and frees the port, and nothing reaches the uncaught handler`() {
        val port = freePort()
        val uncaught = mutableListOf<Throwable>()
        val before = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { _, e -> uncaught += e }
        try {
            val server = FailingAccept(port) { IllegalStateException("unexpected") }
            TokenServer(server).also { toClose += it }
            assertTrue("the thread ended", untilTrue { threadAlive(port).not() })
            assertTrue("and closed the server: a port freed is better than a port held with nobody to answer", server.isClosed)
            assertTrue(uncaught.toString(), uncaught.isEmpty())
            ServerSocket(port, 1, loopback).close()
        } finally {
            Thread.setDefaultUncaughtExceptionHandler(before)
        }
    }

    @Test
    fun `an interrupt of the wait between two failed accepts ends the thread and closes the server`() {
        val port = freePort()
        val uncaught = mutableListOf<Throwable>()
        val before = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { _, e -> uncaught += e }
        try {
            val server = FailingAccept(port) { java.io.IOException("a connection that went wrong") }
            TokenServer(server).also { toClose += it }
            assertTrue(untilTrue { threadAlive(port) })
            Thread.getAllStackTraces().keys.first { it.name == "projection-lock-$port" }.interrupt()
            assertTrue("it left the loop", untilTrue { threadAlive(port).not() })
            assertTrue("and closed the server", server.isClosed)
            assertTrue("the interrupt is the way out, not an exception that reaches the app's handler: $uncaught", uncaught.isEmpty())
        } finally {
            Thread.setDefaultUncaughtExceptionHandler(before)
        }
    }

    @Test
    fun `connection errors keep the thread serving while the server is open`() {
        val port = freePort()
        var failures = 0
        val server = object : ServerSocket(port, 1, loopback) {
            override fun accept(): Socket = if (failures++ < 3) throw java.io.IOException("one that went wrong") else super.accept()
        }
        TokenServer(server).also { toClose += it }
        assertTrue("after a few failed accepts the token is still given", untilTrue { ProjectionLock.probeLoopback(port) })
        assertFalse(server.isClosed)
    }

    @Test
    fun `when the probe finds the holder gone, the bind is tried once more before the port is called a stranger's`() {
        val port = freePort()
        val holder = realLock(port)
        assertEquals(ProjectionLock.Outcome.ACQUIRED, holder.acquire(owner))
        var probed = 0
        val late = ProjectionLock(probe = { probed++; holder.release(owner); false }) {
            try {
                ProjectionLock.openLoopback(port).also { toClose += it }
            } catch (e: java.net.BindException) {
                throw java.net.BindException("Address already in use (Bind failed)").apply { initCause(e) }
            }
        }
        // the bind is refused (the holder holds), the probe runs and the holder lets go meanwhile (nothing answers: false), the second bind finds the port free
        assertEquals(ProjectionLock.Outcome.ACQUIRED, late.acquire(owner))
        assertEquals(1, probed)
        assertTrue(late.holds())
        assertNull("no failure to tell", late.lastError)
        late.release(owner)
    }

    @Test
    fun `with the port still held by a stranger the second bind is refused too and the answer is unavailable`() {
        val port = freePort()
        stranger(port, loopback, answer = "no token")
        var opens = 0
        val lock = ProjectionLock(probe = { ProjectionLock.probeLoopback(port) }) {
            opens++
            throw java.net.BindException("Address already in use (Bind failed)")
        }
        assertEquals(ProjectionLock.Outcome.UNAVAILABLE, lock.acquire(owner))
        assertEquals("one bind, the probe, one more bind: never a third", 2, opens)
        assertTrue(lock.lastError!!.message!!.contains("not a REau app"))
    }

    @Test
    fun `the other REau answering the token is never bound again, only asked once`() {
        val port = freePort()
        var opens = 0
        var probes = 0
        val lock = ProjectionLock(probe = { probes++; true }) {
            opens++
            throw java.net.BindException("Address already in use (Bind failed)")
        }
        assertEquals(ProjectionLock.Outcome.OTHER_HOLDS, lock.acquire(owner))
        assertEquals(listOf(1, 1), listOf(opens, probes))
        assertTrue(port > 0)
    }

    @Test
    fun `a probe that finds nothing listening, or a refused connection, says no`() {
        assertFalse(ProjectionLock.probeLoopback(freePort()))
    }

    @Test
    fun `letting the lock go closes the server and ends its thread, and the same process takes it again at once`() {
        val port = freePort()
        val lock = realLock(port)
        assertEquals(ProjectionLock.Outcome.ACQUIRED, lock.acquire(owner))
        assertTrue(threadsOfTheLock(port) >= 1)
        assertTrue(lock.release(owner))
        // the release waits for the thread to end: the port is free the moment it returns, and nothing is left of the thread...
        assertEquals(0, threadsOfTheLock(port))
        ServerSocket(port, 1, loopback).close()
        assertFalse(ProjectionLock.probeLoopback(port))
        // the same lock (the same process) opens again after the release, and answers again
        assertEquals(ProjectionLock.Outcome.ACQUIRED, lock.acquire(owner))
        assertTrue(ProjectionLock.probeLoopback(port))
        lock.release(owner)
        assertEquals("no thread left behind after many rounds", 0, threadsOfTheLock(port))
    }

    @Test
    fun `many acquires and releases leave no thread nor port behind`() {
        val port = freePort()
        val lock = realLock(port)
        repeat(300) {
            assertEquals(ProjectionLock.Outcome.ACQUIRED, lock.acquire(owner))
            assertTrue(lock.release(owner))
            assertEquals("each release leaves nothing behind, and the next acquire finds the port free", 0, threadsOfTheLock(port))
        }
        ServerSocket(port, 1, loopback).close()
    }

    @Test
    fun `a client that connects and never reads does not hold the answering thread`() {
        val port = freePort()
        val lock = realLock(port)
        assertEquals(ProjectionLock.Outcome.ACQUIRED, lock.acquire(owner))
        val silent = (1..20).map { Socket(loopback, port).also { toClose += it } }
        assertTrue("the token is still given to the next one that asks", ProjectionLock.probeLoopback(port))
        silent.forEach { it.close() }
        lock.release(owner)
    }

    @Test
    fun `the answering thread is a daemon, so it never keeps the process alive`() {
        val port = freePort()
        val lock = realLock(port)
        lock.acquire(owner)
        val threads = Thread.getAllStackTraces().keys.filter { it.name == "projection-lock-$port" }
        assertTrue(threads.isNotEmpty() && threads.all { it.isDaemon })
        lock.release(owner)
    }

    @Test
    fun `the token is one short line and the wait is a few hundred milliseconds`() {
        assertEquals("REAU1", ProjectionLock.TOKEN)
        assertTrue(ProjectionLock.PROBE_TIMEOUT_MS in 100..500)
        assertNull(ProjectionLock().lastError)
    }

    private fun threadAlive(port: Int): Boolean = threadsOfTheLock(port) > 0

    private fun threadsOfTheLock(port: Int): Int = Thread.getAllStackTraces().keys.count { it.name == "projection-lock-$port" && it.isAlive }
}
