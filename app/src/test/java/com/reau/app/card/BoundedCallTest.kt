package com.reau.app.card

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class BoundedCallTest {
    @Test
    fun `a call that ends in time gives its value`() {
        assertEquals(BoundedCall.Result.Value(42), BoundedCall.run(1_000, "t") { 42 })
    }

    @Test
    fun `a call that throws gives the exception, an Error included`() {
        val boom = IllegalStateException("boom")
        assertSame(boom, (BoundedCall.run<Int>(1_000, "t") { throw boom } as BoundedCall.Result.Failed).error)
        val oom = OutOfMemoryError("no")
        assertSame(oom, (BoundedCall.run<Int>(1_000, "t") { throw oom } as BoundedCall.Result.Failed).error)
    }

    @Test
    fun `a call that does not end is left behind, interrupted, once its time is up`() {
        val interrupted = CountDownLatch(1)
        val started = System.nanoTime()
        val result = BoundedCall.run(100, "t") {
            try {
                Thread.sleep(10_000)
            } catch (e: InterruptedException) {
                interrupted.countDown()
            }
        }
        assertEquals(BoundedCall.Result.TimedOut, result)
        assertTrue("the caller was held for ${(System.nanoTime() - started) / 1_000_000} ms", (System.nanoTime() - started) / 1_000_000 < 2_000)
        assertTrue("the worker was told to stop", interrupted.await(2, TimeUnit.SECONDS))
    }

    @Test
    fun `the call runs on a thread of its own, a daemon named as asked`() {
        val seen = BoundedCall.run(1_000, "wallpaper-test") { Thread.currentThread() } as BoundedCall.Result.Value
        assertEquals("wallpaper-test", seen.value.name)
        assertTrue(seen.value.isDaemon)
        assertTrue(seen.value !== Thread.currentThread())
    }
}
