package com.reau.app.service

import java.io.Closeable
import java.io.IOException
import java.net.BindException
import java.net.ServerSocket
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * "One projection at a time" between the published REau and the Dev build installed beside it ([ProjectionLock]). The two apps are two processes; here they are
 * two locks of the same JVM, which meet at the same port exactly as two processes do (a port is bound by one socket only).
 */
class ProjectionLockTest {
    /** A port nobody holds now. */
    private fun freePort(): Int = ServerSocket(0).use { it.localPort }

    private fun lockOn(port: Int) = ProjectionLock { ProjectionLock.openLoopback(port) }

    @Test
    fun `the first app takes the lock and the second one is told the other holds it`() {
        val port = freePort()
        val published = lockOn(port)
        val dev = lockOn(port)
        assertEquals(ProjectionLock.Outcome.ACQUIRED, published.acquire())
        assertEquals(ProjectionLock.Outcome.OTHER_HOLDS, dev.acquire())
        assertFalse("the one refused holds nothing", dev.holds())
        assertTrue(published.holds())
        published.release()
        dev.release()
    }

    @Test
    fun `the lock is free again the moment the first app lets it go, in either order`() {
        val port = freePort()
        val a = lockOn(port)
        val b = lockOn(port)
        assertEquals(ProjectionLock.Outcome.ACQUIRED, a.acquire())
        a.release()
        assertEquals(ProjectionLock.Outcome.ACQUIRED, b.acquire())
        assertEquals("and now the first is the one refused", ProjectionLock.Outcome.OTHER_HOLDS, a.acquire())
        b.release()
        assertEquals(ProjectionLock.Outcome.ACQUIRED, a.acquire())
        a.release()
    }

    @Test
    fun `an app that holds the lock holds it again without trouble, as a start right after a stop in the same process`() {
        val port = freePort()
        val a = lockOn(port)
        assertEquals(ProjectionLock.Outcome.ACQUIRED, a.acquire())
        assertEquals(ProjectionLock.Outcome.ACQUIRED, a.acquire())
        a.release()
        assertFalse(a.holds())
        assertEquals("the one release was enough: the other can take it", ProjectionLock.Outcome.ACQUIRED, lockOn(port).also { it.acquire() }.acquire())
    }

    @Test
    fun `releasing a lock that is not held, or twice, is harmless and frees nothing of the other app`() {
        val port = freePort()
        val a = lockOn(port)
        val b = lockOn(port)
        b.release()
        assertEquals(ProjectionLock.Outcome.ACQUIRED, a.acquire())
        b.release()
        assertEquals("the other app's release does not open the lock", ProjectionLock.Outcome.OTHER_HOLDS, b.acquire())
        a.release()
        a.release()
    }

    @Test
    fun `only a port in use says the other app holds it, any other failure lets the projection go on`() {
        val inUse = ProjectionLock { throw BindException("Address already in use") }
        assertEquals(ProjectionLock.Outcome.OTHER_HOLDS, inUse.acquire())
        assertNotNull(inUse.lastError)
        for (failure in listOf<Exception>(IOException("Permission denied"), java.net.SocketException("no network stack"), SecurityException("denied"))) {
            val lock = ProjectionLock { throw failure }
            assertEquals(failure.toString(), ProjectionLock.Outcome.UNAVAILABLE, lock.acquire())
            assertEquals(failure, lock.lastError)
            assertFalse(lock.holds())
        }
    }

    @Test
    fun `a lock that was taken closes what it opened when it is released`() {
        var closed = 0
        val lock = ProjectionLock { Closeable { closed++ } }
        assertEquals(ProjectionLock.Outcome.ACQUIRED, lock.acquire())
        assertEquals(0, closed)
        lock.release()
        assertEquals(1, closed)
        lock.release()
        assertEquals("a second release closes nothing again", 1, closed)
    }

    @Test
    fun `a socket that will not close does not keep the lock`() {
        val lock = ProjectionLock { Closeable { throw IOException("already closed") } }
        assertEquals(ProjectionLock.Outcome.ACQUIRED, lock.acquire())
        lock.release()
        assertFalse(lock.holds())
    }

    @Test
    fun `the lock is a loopback port the same in every package, below the ports Android gives to outgoing connections`() {
        assertTrue(ProjectionLock.PORT in 1_024 until 32_768)
        assertTrue("not the dash's nor Android Auto's", ProjectionLock.PORT !in listOf(2_000, 2_002, 5_000, 5_277))
        // The real thing opens on the loopback address only: nothing outside the phone can reach it, nor take it.
        val port = freePort()
        (ProjectionLock.openLoopback(port) as ServerSocket).use { socket ->
            assertTrue(socket.inetAddress.isLoopbackAddress)
            assertEquals(port, socket.localPort)
        }
        assertNull(ProjectionLock().lastError)
    }
}
