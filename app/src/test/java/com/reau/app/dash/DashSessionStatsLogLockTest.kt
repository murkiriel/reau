package com.reau.app.dash

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * The dash-stats line of the loop and the one of disconnect() (the cancel of the loop is cooperative, so it can still be inside) are not written in together:
 * the look at the clock, the window's line, the new start of the window and the log are one step ([DashSession.logStats]). One thread is held inside the step
 * and the other must be left waiting at its door; with no lock it gets in. No sleeps: the held thread waits on a latch, and the other one is looked at until it is blocked or ended.
 */
class DashSessionStatsLogLockTest {
    private val scope = CoroutineScope(SupervisorJob())
    private val session = DashSession(scope, statsEveryMs = 3_600_000L)

    @After
    fun tearDown() {
        session.testOnlyInStatsLog = null
        scope.cancel()
    }

    @Test
    fun `a second dash-stats line waits for the first to be written`() {
        val entries = AtomicInteger()
        val insideFirst = CountDownLatch(1)
        val letFirstGo = CountDownLatch(1)
        session.testOnlyInStatsLog = {
            // Only the first thread to get in is held; a second one that got in (no lock) goes through and is counted.
            if (entries.incrementAndGet() == 1) {
                insideFirst.countDown()
                assertTrue("the held thread was never let go", letFirstGo.await(10, TimeUnit.SECONDS))
            }
        }
        val first = Thread({ session.testOnlyLogStats(end = false) }, "StatsLoop").apply { isDaemon = true; start() }
        assertTrue("the first thread never got inside", insideFirst.await(10, TimeUnit.SECONDS))

        val second = Thread({ session.testOnlyLogStats(end = true) }, "StatsDisconnect").apply { isDaemon = true; start() }
        // The second thread either stops at the door (BLOCKED on the lock) or, with no lock, gets in and ends.
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        while (second.state != Thread.State.BLOCKED && second.state != Thread.State.TERMINATED && System.nanoTime() < deadline) Thread.onSpinWait()
        val whereItWas = second.state
        val entriesWhileHeld = entries.get()

        letFirstGo.countDown()
        first.join(10_000)
        second.join(10_000)

        assertEquals("the second thread must be left at the door while the first is inside", Thread.State.BLOCKED, whereItWas)
        assertEquals("only the first thread was inside while it was held", 1, entriesWhileHeld)
        assertEquals("both lines were written in the end", 2, entries.get())
    }
}
