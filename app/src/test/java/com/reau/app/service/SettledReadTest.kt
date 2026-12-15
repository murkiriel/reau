package com.reau.app.service

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * The Bluetooth sound watch's reading of the route ([SettledRead]): it is scheduled and read off the caller's thread, a burst of asks is one reading,
 * `cancel()` drops what waits or reads and nothing is written after it. Real time with a short settle, and margins that make a slow machine wait longer,
 * never misread: what must not happen is checked after the time it would have needed.
 */
class SettledReadTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @After
    fun end() = scope.cancel()

    private val settle = 40L

    /** For the tests that need calls one after the other to fall inside one settle: far above any pause of a loaded machine between two lines. */
    private val wide = 200L
    private val callerThread = Thread.currentThread()

    /** The "main thread" of the tests: where deliveries are handed to, in order, on a thread that is not the reading's. */
    private val delivered = CopyOnWriteArrayList<Pair<String, Thread>>()
    private val reads = AtomicInteger()
    private val readThreads = CopyOnWriteArrayList<Thread>()

    private fun reading(
        settleMs: Long = settle,
        read: () -> String? = { "route-${reads.get()}" },
        handoff: (Runnable) -> Unit = { it.run() },
    ) = SettledRead(
        scope = scope,
        settleMs = settleMs,
        read = {
            readThreads += Thread.currentThread()
            reads.incrementAndGet()
            read()
        },
        handoff = handoff,
        deliver = { delivered += it to Thread.currentThread() },
    )

    private fun waitFor(what: String, condition: () -> Boolean) {
        val until = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
        while (!condition()) {
            assertTrue("never happened: $what", System.nanoTime() < until)
            Thread.sleep(5)
        }
    }

    @Test
    fun `an ask only schedules, and the reading runs on another thread after the settle`() {
        val watch = reading()
        val asked = System.nanoTime()
        watch.ask()
        assertEquals("the ask did not read", 0, reads.get())
        waitFor("the delivery") { delivered.isNotEmpty() }
        assertTrue("read before the settle", System.nanoTime() - asked >= TimeUnit.MILLISECONDS.toNanos(settle))
        assertEquals(1, reads.get())
        assertNotEquals("the binder reads are not on the caller's thread", callerThread, readThreads.single())
        assertEquals(listOf("route-1"), delivered.map { it.first })
    }

    @Test
    fun `a burst of asks is one reading`() {
        val watch = reading(settleMs = wide)
        repeat(8) {
            watch.ask()
            Thread.sleep(3)
        }
        waitFor("the delivery") { delivered.isNotEmpty() }
        Thread.sleep(wide * 3)
        assertEquals("one reading for the burst", 1, reads.get())
        assertEquals(1, delivered.size)
    }

    @Test
    fun `asks far enough apart are one reading each`() {
        val watch = reading()
        watch.ask()
        waitFor("the first delivery") { delivered.size == 1 }
        watch.ask()
        waitFor("the second delivery") { delivered.size == 2 }
        assertEquals(2, reads.get())
    }

    @Test
    fun `cancel drops an ask that is waiting, and nothing is read or written`() {
        val watch = reading(settleMs = wide)
        watch.ask()
        watch.cancel()
        Thread.sleep(wide * 2)
        assertEquals(0, reads.get())
        assertTrue(delivered.isEmpty())
    }

    @Test
    fun `cancel while the reading is running writes nothing when it answers`() {
        val inside = CountDownLatch(1)
        val go = CountDownLatch(1)
        val watch = reading(read = {
            inside.countDown()
            go.await(5, TimeUnit.SECONDS)
            "late"
        })
        watch.ask()
        assertTrue("the reading started", inside.await(5, TimeUnit.SECONDS))
        watch.cancel()
        go.countDown()
        Thread.sleep(settle * 5)
        assertTrue("nothing written after the cancel: $delivered", delivered.isEmpty())
    }

    @Test
    fun `an answer handed over but not yet delivered when cancel comes is dropped`() {
        val handed = CopyOnWriteArrayList<Runnable>()
        val watch = reading(handoff = { handed += it })
        watch.ask()
        waitFor("the answer handed over") { handed.isNotEmpty() }
        watch.cancel()
        handed.forEach { it.run() }
        assertTrue("nothing written after the cancel: $delivered", delivered.isEmpty())
    }

    @Test
    fun `the delivery runs where the handoff puts it, not on the reading's thread`() {
        val handler = java.util.concurrent.Executors.newSingleThreadExecutor { Thread(it, "test-main") }
        try {
            val watch = reading(handoff = { handler.execute(it) })
            watch.ask()
            waitFor("the delivery") { delivered.isNotEmpty() }
            assertEquals("test-main", delivered.single().second.name)
            assertNotEquals(readThreads.single(), delivered.single().second)
        } finally {
            handler.shutdownNow()
        }
    }

    @Test
    fun `a newer ask makes an answer that was handed over earlier stale`() {
        val handed = CopyOnWriteArrayList<Runnable>()
        val watch = reading(handoff = { handed += it })
        watch.ask()
        waitFor("the first answer handed over") { handed.size == 1 }
        watch.ask()
        waitFor("the second answer handed over") { handed.size == 2 }
        handed.forEach { it.run() }
        assertEquals("only the latest reading is written", listOf("route-2"), delivered.map { it.first })
    }

    @Test
    fun `a reading that says nothing, or fails, writes nothing and the next ask still works`() {
        var fail = true
        val watch = reading(read = { if (fail) error("the audio service would not say") else "fine" })
        watch.ask()
        waitFor("the failed reading") { reads.get() == 1 }
        Thread.sleep(settle * 3)
        assertTrue(delivered.isEmpty())
        fail = false
        watch.ask()
        waitFor("the delivery") { delivered.isNotEmpty() }
        assertEquals(listOf("fine"), delivered.map { it.first })

        val none = reading(read = { null })
        val before = reads.get()
        none.ask()
        waitFor("the empty reading") { reads.get() == before + 1 }
        Thread.sleep(settle * 3)
        assertEquals(1, delivered.size)
    }

    @Test
    fun `it can be asked again after a cancel, as a watch started again`() {
        val watch = reading(settleMs = wide)
        watch.ask()
        watch.cancel()
        watch.ask()
        waitFor("the delivery") { delivered.isNotEmpty() }
        assertEquals(1, delivered.size)
    }
}
