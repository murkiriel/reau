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
        for (garbage in listOf("HTTP/1.1 400 Bad Request\r\n\r\n", "REAU2\n", "reau1\n", "REAU1X\n", "\n", "SSH-2.0-OpenSSH\r\n")) {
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
        // the port is free the moment the release returns...
        ServerSocket(port, 1, loopback).close()
        assertFalse(ProjectionLock.probeLoopback(port))
        // ...and the thread that accepted is gone shortly after (it ends when its accept fails)
        waitUntil { threadsOfTheLock(port) == 0 }
        assertEquals(0, threadsOfTheLock(port))
        // the same lock (the same process) opens again after the release, and answers again
        assertEquals(ProjectionLock.Outcome.ACQUIRED, lock.acquire(owner))
        assertTrue(ProjectionLock.probeLoopback(port))
        lock.release(owner)
        waitUntil { threadsOfTheLock(port) == 0 }
        assertEquals("no thread left behind after many rounds", 0, threadsOfTheLock(port))
    }

    @Test
    fun `many acquires and releases leave no thread nor port behind`() {
        val port = freePort()
        val lock = realLock(port)
        repeat(30) {
            assertEquals(ProjectionLock.Outcome.ACQUIRED, lock.acquire(owner))
            assertTrue(lock.release(owner))
        }
        waitUntil { threadsOfTheLock(port) == 0 }
        assertEquals(0, threadsOfTheLock(port))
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

    private fun threadsOfTheLock(port: Int): Int = Thread.getAllStackTraces().keys.count { it.name == "projection-lock-$port" && it.isAlive }

    private fun waitUntil(condition: () -> Boolean) {
        val end = System.nanoTime() + 3_000_000_000L
        while (!condition() && System.nanoTime() < end) Thread.sleep(20)
    }
}
