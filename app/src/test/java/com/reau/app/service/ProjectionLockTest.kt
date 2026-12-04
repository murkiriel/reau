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

    private companion object {
        /** The token the tests' services give: one instance of one service. */
        val OWNER = Any()
    }

    /**
     * A lock on a real port. A JVM words its "address in use" in the language of the machine that runs it ("Endereço já em uso" with pt_BR), which no rule can read, so the refusal
     * is given the English words the system's own message has everywhere else; what is real here is the port, held by one socket only. How Android words it (by errno) is
     * the test of [ProjectionLock.isAddressInUse] below.
     */
    private fun lockOn(port: Int) = ProjectionLock(probe = { ProjectionLock.probeLoopback(port) }) {
        try {
            ProjectionLock.openLoopback(port)
        } catch (e: BindException) {
            throw BindException("Address already in use (Bind failed)").apply { initCause(e) }
        }
    }

    @Test
    fun `the first app takes the lock and the second one is told the other holds it`() {
        val port = freePort()
        val published = lockOn(port)
        val dev = lockOn(port)
        assertEquals(ProjectionLock.Outcome.ACQUIRED, published.acquire(OWNER))
        assertEquals(ProjectionLock.Outcome.OTHER_HOLDS, dev.acquire(OWNER))
        assertFalse("the one refused holds nothing", dev.holds())
        assertTrue(published.holds())
        published.release(OWNER)
        dev.release(OWNER)
    }

    @Test
    fun `the lock is free again the moment the first app lets it go, in either order`() {
        val port = freePort()
        val a = lockOn(port)
        val b = lockOn(port)
        assertEquals(ProjectionLock.Outcome.ACQUIRED, a.acquire(OWNER))
        a.release(OWNER)
        assertEquals(ProjectionLock.Outcome.ACQUIRED, b.acquire(OWNER))
        assertEquals("and now the first is the one refused", ProjectionLock.Outcome.OTHER_HOLDS, a.acquire(OWNER))
        b.release(OWNER)
        assertEquals(ProjectionLock.Outcome.ACQUIRED, a.acquire(OWNER))
        a.release(OWNER)
    }

    @Test
    fun `an app that holds the lock holds it again without trouble, as a start right after a stop in the same process`() {
        val port = freePort()
        val a = lockOn(port)
        assertEquals(ProjectionLock.Outcome.ACQUIRED, a.acquire(OWNER))
        assertEquals(ProjectionLock.Outcome.KEPT, a.acquire(OWNER))
        a.release(OWNER)
        assertFalse(a.holds())
        assertEquals("the one release was enough: the other can take it", ProjectionLock.Outcome.KEPT, lockOn(port).also { it.acquire(OWNER) }.acquire(OWNER))
    }

    @Test
    fun `releasing a lock that is not held, or twice, is harmless and frees nothing of the other app`() {
        val port = freePort()
        val a = lockOn(port)
        val b = lockOn(port)
        b.release(OWNER)
        assertEquals(ProjectionLock.Outcome.ACQUIRED, a.acquire(OWNER))
        b.release(OWNER)
        assertEquals("the other app's release does not open the lock", ProjectionLock.Outcome.OTHER_HOLDS, b.acquire(OWNER))
        a.release(OWNER)
        a.release(OWNER)
    }

    @Test
    fun `only a port in use says the other app holds it, any other failure lets the projection go on`() {
        val inUse = ProjectionLock(probe = { true }) { throw BindException("Address already in use") }
        assertEquals(ProjectionLock.Outcome.OTHER_HOLDS, inUse.acquire(OWNER))
        assertNull("the other REau holding it is no failure to open it", inUse.lastError)
        val notTheOther = ProjectionLock(probe = { false }) { throw BindException("Address already in use") }
        assertEquals("a port in use that does not answer with the token is not the other REau", ProjectionLock.Outcome.UNAVAILABLE, notTheOther.acquire(OWNER))
        assertNotNull(notTheOther.lastError)
        for (failure in listOf<Exception>(IOException("Permission denied"), java.net.SocketException("no network stack"), SecurityException("denied"))) {
            val lock = ProjectionLock { throw failure }
            assertEquals(failure.toString(), ProjectionLock.Outcome.UNAVAILABLE, lock.acquire(OWNER))
            assertEquals(failure, lock.lastError)
            assertFalse(lock.holds())
        }
    }

    @Test
    fun `only the instance that took the lock lets it go, so a late release of an old one keeps the new one's lock`() {
        val port = freePort()
        val old = Any()
        val new = Any()
        val published = lockOn(port)
        val dev = lockOn(port)
        assertEquals(ProjectionLock.Outcome.ACQUIRED, published.acquire(old))
        // the new instance of the same app asks while the old one is still being destroyed: it goes on with the lock held...
        assertEquals(ProjectionLock.Outcome.KEPT, published.acquire(new))
        // ...and the old one's late release lets nothing go
        published.release(old)
        assertTrue(published.holds())
        assertEquals("the other app is still kept out", ProjectionLock.Outcome.OTHER_HOLDS, dev.acquire(OWNER))
        published.release(new)
        assertFalse(published.holds())
        assertEquals(ProjectionLock.Outcome.ACQUIRED, dev.acquire(OWNER))
        dev.release(OWNER)
    }

    @Test
    fun `a release by another owner than the holder closes nothing`() {
        var closed = 0
        val lock = ProjectionLock { Closeable { closed++ } }
        assertEquals(ProjectionLock.Outcome.ACQUIRED, lock.acquire(OWNER))
        lock.release(Any())
        assertEquals(0, closed)
        assertTrue(lock.holds())
        lock.release(OWNER)
        assertEquals(1, closed)
    }

    @Test
    fun `a release says whether it let the lock go, for the line in the log, and only the holder's does`() {
        val lock = ProjectionLock { Closeable { } }
        assertFalse("nothing held: nothing let go", lock.release(OWNER))
        assertEquals(ProjectionLock.Outcome.ACQUIRED, lock.acquire(OWNER))
        assertFalse("another owner's late release lets nothing go", lock.release(Any()))
        assertTrue(lock.holds())
        assertTrue("the holder's release lets it go", lock.release(OWNER))
        assertFalse("twice: nothing left to let go", lock.release(OWNER))
    }

    @Test
    fun `the acquire itself says whether it took the lock or kept the one this app already held, with no state to read after it`() {
        val port = freePort()
        val a = lockOn(port)
        val next = Any()
        assertEquals(ProjectionLock.Outcome.ACQUIRED, a.acquire(OWNER))
        assertEquals("a start right after a stop finds it held and keeps it", ProjectionLock.Outcome.KEPT, a.acquire(next))
        assertEquals("and again", ProjectionLock.Outcome.KEPT, a.acquire(OWNER))
        a.release(OWNER)
        assertFalse(a.holds())
        assertEquals("opened again after a release: taken, not kept", ProjectionLock.Outcome.ACQUIRED, a.acquire(next))
        a.release(next)
    }

    @Test
    fun `a lock kept and then let go is not kept when the other app took the port, it is held by the other`() {
        val port = freePort()
        val a = lockOn(port)
        val b = lockOn(port)
        assertEquals(ProjectionLock.Outcome.ACQUIRED, a.acquire(OWNER))
        assertEquals(ProjectionLock.Outcome.KEPT, a.acquire(OWNER))
        assertTrue(a.release(OWNER))
        assertEquals(ProjectionLock.Outcome.ACQUIRED, b.acquire(OWNER))
        assertEquals("the other REau took it: this one is refused, not told it kept anything", ProjectionLock.Outcome.OTHER_HOLDS, a.acquire(OWNER))
        assertFalse(a.holds())
        b.release(OWNER)
        assertEquals(ProjectionLock.Outcome.ACQUIRED, a.acquire(OWNER))
        a.release(OWNER)
    }

    @Test
    fun `the lines of the log say the lock was taken, kept from an earlier instance, and let go, with no other text`() {
        assertEquals("projection: the one-projection lock was taken", ProjectionLock.TAKEN_LINE)
        assertEquals("projection: the one-projection lock was already held by this app, kept for this start", ProjectionLock.KEPT_LINE)
        assertEquals("projection: the one-projection lock was let go", ProjectionLock.RELEASED_LINE)
    }

    @Test
    fun `address in use is told by the errno when Android gives one, and by the words when it does not`() {
        val inUse = 98
        val notAvailable = 99
        fun errnoOf(value: Int?) = { _: Throwable -> value }
        // Android: the BindException carries the ErrnoException as its cause; only EADDRINUSE says the other app holds the port
        assertTrue(ProjectionLock.isAddressInUse(BindException("bind failed: EADDRINUSE (Address already in use)"), errnoOf(inUse), { inUse }))
        assertFalse(ProjectionLock.isAddressInUse(BindException("bind failed: EADDRNOTAVAIL (Cannot assign requested address)"), errnoOf(notAvailable), { inUse }))
        assertFalse(ProjectionLock.isAddressInUse(BindException("bind failed: EACCES (Permission denied)"), errnoOf(13), { inUse }))
        assertFalse(ProjectionLock.isAddressInUse(BindException("bind failed: EPERM (Operation not permitted)"), errnoOf(1), { inUse }))
        assertFalse("the errno decides, not the words", ProjectionLock.isAddressInUse(BindException("Address already in use"), errnoOf(notAvailable), { inUse }))
        // the errno is found down the chain of causes
        val chained = BindException("bind failed").apply { initCause(IOException("wrapped", IOException("inner"))) }
        assertTrue(ProjectionLock.isAddressInUse(chained, { if (it.message == "inner") inUse else null }, { inUse }))
        // a JVM: no errno, the system's words
        val none = errnoOf(null)
        assertTrue(ProjectionLock.isAddressInUse(BindException("Address already in use (Bind failed)"), none, { error("not asked without an errno") }))
        assertTrue(ProjectionLock.isAddressInUse(BindException("ADDRESS ALREADY IN USE"), none))
        assertTrue(ProjectionLock.isAddressInUse(BindException("bind failed: EADDRINUSE"), none))
        assertFalse(ProjectionLock.isAddressInUse(BindException("Cannot assign requested address (Bind failed)"), none))
        assertFalse(ProjectionLock.isAddressInUse(BindException("Permission denied"), none))
        assertFalse(ProjectionLock.isAddressInUse(BindException(), none))
    }

    @Test
    fun `a bind refused for another reason than the port in use does not say the other app holds it`() {
        for (message in listOf("bind failed: EADDRNOTAVAIL (Cannot assign requested address)", "bind failed: EACCES (Permission denied)", "bind failed: EPERM (Operation not permitted)")) {
            // even with something that answers the token on the port, a bind refused for another reason is not "the other REau holds it": the probe is never the one that decides
            val lock = ProjectionLock(probe = { true }) { throw BindException(message) }
            assertEquals(message, ProjectionLock.Outcome.UNAVAILABLE, lock.acquire(OWNER))
            assertNotNull(lock.lastError)
            assertFalse(lock.holds())
        }
    }

    @Test
    fun `a lock that was taken closes what it opened when it is released`() {
        var closed = 0
        val lock = ProjectionLock { Closeable { closed++ } }
        assertEquals(ProjectionLock.Outcome.ACQUIRED, lock.acquire(OWNER))
        assertEquals(0, closed)
        lock.release(OWNER)
        assertEquals(1, closed)
        lock.release(OWNER)
        assertEquals("a second release closes nothing again", 1, closed)
    }

    @Test
    fun `a socket that will not close does not keep the lock`() {
        val lock = ProjectionLock { Closeable { throw IOException("already closed") } }
        assertEquals(ProjectionLock.Outcome.ACQUIRED, lock.acquire(OWNER))
        lock.release(OWNER)
        assertFalse(lock.holds())
    }

    @Test
    fun `the lock is a loopback port the same in every package, below the ports Android gives to outgoing connections`() {
        assertTrue(ProjectionLock.PORT in 1_024 until 32_768)
        assertTrue("not the dash's nor Android Auto's", ProjectionLock.PORT !in listOf(2_000, 2_002, 5_000, 5_277))
        // The real thing opens on the loopback address only: nothing outside the phone can reach it, nor take it.
        val port = freePort()
        (ProjectionLock.openLoopback(port) as TokenServer).use { lock ->
            assertTrue(lock.socket.inetAddress.isLoopbackAddress)
            assertEquals(port, lock.socket.localPort)
        }
        assertNull(ProjectionLock().lastError)
    }
}
