package com.reau.app.service

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * The call's route line ([CallRouteLine]): the Android Auto link's loop only queues, the audio service's reading runs elsewhere and in order, a slow
 * reading never holds the caller, and nothing is written after [CallRouteLine.close]. Real time, with margins that make a slow machine wait longer,
 * never misread.
 */
class CallRouteLineTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lines = CopyOnWriteArrayList<String>()
    private val reads = AtomicInteger()
    private val readThreads = CopyOnWriteArrayList<Thread>()

    @After
    fun end() = scope.cancel()

    private fun waitFor(what: String, condition: () -> Boolean) {
        val until = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
        while (!condition()) {
            assertTrue("never happened: $what", System.nanoTime() < until)
            Thread.sleep(5)
        }
    }

    private fun line(read: () -> String = { "route-${reads.get()}" }) = CallRouteLine(scope, {
        readThreads += Thread.currentThread()
        reads.incrementAndGet()
        read()
    }) { lines += it }

    @Test
    fun `the change only queues, and the reading runs on another thread`() {
        val route = line()
        route.onChange()
        waitFor("the line") { lines.isNotEmpty() }
        assertEquals(listOf("route-1"), lines.toList())
        assertTrue("the audio service is not read on the caller's thread", readThreads.single() !== Thread.currentThread())
    }

    @Test
    fun `a slow reading does not hold the caller, and every change still gets its line in order`() {
        val gate = CountDownLatch(1)
        val route = line { if (reads.get() == 1) gate.await(10, TimeUnit.SECONDS); "route-${reads.get()}" }
        val began = System.nanoTime()
        repeat(3) { route.onChange() }
        assertTrue("the caller waited for the audio service", System.nanoTime() - began < TimeUnit.SECONDS.toNanos(2))
        waitFor("the first reading") { reads.get() == 1 }
        assertTrue("nothing is written while the reading is stuck", lines.isEmpty())
        gate.countDown()
        waitFor("the three lines") { lines.size == 3 }
        assertEquals(listOf("route-1", "route-2", "route-3"), lines.toList())
    }

    @Test
    fun `a line whose reading ends after close is not written, and a change after close reads nothing`() {
        val gate = CountDownLatch(1)
        val route = line { gate.await(10, TimeUnit.SECONDS); "late" }
        route.onChange()
        waitFor("the reading") { reads.get() == 1 }
        route.close()
        gate.countDown()
        Thread.sleep(150)
        assertTrue("written after the end: $lines", lines.isEmpty())
        route.onChange()
        Thread.sleep(100)
        assertEquals("no reading after the end", 1, reads.get())
        assertTrue(lines.isEmpty())
    }

    @Test
    fun `changes still queued when the line closes are not read`() {
        val gate = CountDownLatch(1)
        val route = line { if (reads.get() == 1) gate.await(10, TimeUnit.SECONDS); "route-${reads.get()}" }
        repeat(3) { route.onChange() }
        waitFor("the first reading") { reads.get() == 1 }
        route.close()
        gate.countDown()
        Thread.sleep(200)
        assertEquals("the audio service is read again after the end", 1, reads.get())
        assertTrue("written after the end: $lines", lines.isEmpty())
    }

    @Test
    fun `a reading that throws writes nothing and the next change still does`() {
        val route = line { if (reads.get() == 1) error("audio service died") else "route-${reads.get()}" }
        route.onChange()
        route.onChange()
        waitFor("the second line") { lines.isNotEmpty() }
        assertEquals(listOf("route-2"), lines.toList())
        assertFalse(lines.contains("route-1"))
    }

    @Test
    fun `the live sides hand the change to the line, read nothing on the link's loop, and close it at the release`() {
        val live = File("src/main/java/com/reau/app/service/LiveSides.kt").readText()
        val caller = live.substringAfter("onCaller = { caller ->").substringBefore("})")
        assertTrue(caller, "callRouteLine.onChange()" in caller)
        assertFalse("the audio service is read on the loop again: $caller", "CallAudioRoute.describe" in caller)
        assertTrue("CallAudioRoute.describe(appContext)" in live)
        assertTrue("\"call route line\" to { callRouteLine.close() }" in live)
        assertTrue("closed before the scope is cancelled", live.indexOf("\"call route line\"") < live.indexOf("\"scope\" to { scope.cancel() }"))
    }
}
