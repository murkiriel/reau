package com.reau.app.service

import java.util.concurrent.CountDownLatch
import kotlin.concurrent.thread
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A start waits for the release of the instance before it ([ReleaseGate]): the sides, the worker and the sockets of the old service are let go
 * on a thread of their own, and the new instance must not build over them (report of 02/12/2026).
 */
class ReleaseGateTest {
    @Test
    fun `with no release going on the wait is over at once`() {
        val gate = ReleaseGate()
        val waited = gate.await(5_000)
        assertTrue(waited.idle)
        assertTrue("no wait: ${waited.ms} ms", waited.ms < 500)
    }

    @Test
    fun `a release going on holds the start until it ends`() {
        val gate = ReleaseGate()
        gate.begin()
        assertEquals(1, gate.going())
        val result = arrayOfNulls<ReleaseGate.Waited>(1)
        val started = CountDownLatch(1)
        val waiter = thread {
            started.countDown()
            result[0] = gate.await(10_000)
        }
        started.await()
        Thread.sleep(150)
        assertTrue("still waiting", waiter.isAlive)
        gate.end()
        waiter.join(5_000)
        assertFalse(waiter.isAlive)
        assertTrue(result[0]!!.idle)
        assertTrue("it did wait: ${result[0]!!.ms} ms", result[0]!!.ms >= 100)
        assertEquals(0, gate.going())
    }

    @Test(timeout = 10_000)
    fun `a release that never ends holds the start for the limit and no longer`() {
        val gate = ReleaseGate()
        gate.begin()
        val waited = gate.await(200)
        assertFalse(waited.idle)
        assertTrue("about the limit: ${waited.ms} ms", waited.ms in 150..3_000)
    }

    @Test(timeout = 10_000)
    fun `two releases going on are both waited for`() {
        val gate = ReleaseGate()
        gate.begin()
        gate.begin()
        gate.end()
        assertFalse("one is still going", gate.await(100).idle)
        gate.end()
        assertTrue(gate.await(100).idle)
    }

    @Test(timeout = 10_000)
    fun `an end with no begin does not make the count negative`() {
        val gate = ReleaseGate()
        gate.end()
        assertEquals(0, gate.going())
        gate.begin()
        assertFalse(gate.await(50).idle)
    }

    @Test(timeout = 10_000)
    fun `the wait uses the clock it was given`() {
        // Each look at the clock is a second later: the wait gives up when the limit has passed on that clock, with the time it saw.
        val clock = generateSequence(0L) { it + 1_000 }.iterator()
        val gate = ReleaseGate(nowMs = { clock.next() })
        gate.begin()
        val waited = gate.await(1_500)
        assertFalse(waited.idle)
        assertTrue("${waited.ms} ms", waited.ms >= 1_500)
    }
}
