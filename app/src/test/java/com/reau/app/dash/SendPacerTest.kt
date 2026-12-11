package com.reau.app.dash

import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicLong
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The pacer that keeps 2 ms between any two packets to the dash (plan 35 S, the owner's decision of 25/11/2026), with a clock and a wait of the tests' own: no
 * real time passes. The fake wait moves the clock to the deadline, as a real wait does.
 */
class SendPacerTest {
    private val ms = 1_000_000L
    private val clock = AtomicLong(0L)
    private val deadlines = ConcurrentLinkedQueue<Long>()

    private fun pacer() = SendPacer(nanoTime = { clock.get() }, waitUntil = { deadline ->
        deadlines.add(deadline)
        clock.accumulateAndGet(deadline) { a, b -> maxOf(a, b) }
    })

    @Test
    fun `the gap is 2 ms`() {
        assertEquals(2_000_000L, SendPacer.GAP_NS)
    }

    @Test
    fun `the first packet leaves at once`() {
        val p = pacer()
        clock.set(5 * ms)
        assertEquals(0L, p.pace())
        assertTrue(deadlines.isEmpty())
    }

    @Test
    fun `two sends one after the other wait what is missing up to 2 ms`() {
        val p = pacer()
        assertEquals(0L, p.pace())
        assertEquals("nothing has passed: the whole gap", 2 * ms, p.pace())
        assertEquals(listOf(2 * ms), deadlines.toList())
        assertEquals("the wait moved the clock to the slot", 2 * ms, clock.get())
    }

    @Test
    fun `a second send 0 point 5 ms after the first waits only the 1 point 5 ms that are missing`() {
        val p = pacer()
        p.pace()
        clock.set(ms / 2)
        assertEquals(3 * ms / 2, p.pace())
        assertEquals(listOf(2 * ms), deadlines.toList())
    }

    @Test
    fun `a send 3 ms after the previous one does not wait`() {
        val p = pacer()
        p.pace()
        clock.set(3 * ms)
        assertEquals(0L, p.pace())
        assertTrue(deadlines.isEmpty())
    }

    @Test
    fun `a send exactly 2 ms after the previous one does not wait`() {
        val p = pacer()
        p.pace()
        clock.set(2 * ms)
        assertEquals(0L, p.pace())
    }

    @Test
    fun `a keyframe of 17 packets leaves 2 ms apart and takes 32 ms from the first to the last`() {
        val p = pacer()
        val sentAt = List(17) {
            p.pace()
            clock.get()
        }
        assertEquals(sentAt.indices.map { it * 2 * ms }, sentAt)
        assertEquals(32 * ms, sentAt.last() - sentAt.first())
    }

    @Test
    fun `a command between two video packets takes the next slot, not the one after the whole keyframe`() {
        val p = pacer()
        p.pace() // video 1 at 0
        val command = p.reserve(clock.get()) // a command asks at the same instant
        val video2 = p.reserve(clock.get())
        assertEquals(2 * ms, command)
        assertEquals(4 * ms, video2)
    }

    @Test
    fun `a window says what was waited in all and the longest wait of one packet, and starts again`() {
        val p = pacer()
        p.pace()
        p.pace() // 2 ms
        clock.addAndGet(ms / 2)
        p.pace() // 1.5 ms
        assertEquals("pace=on waited=3.5ms max=2.0ms", p.windowText())
        assertEquals("the next window starts from zero", "pace=on waited=0.0ms max=0.0ms", p.windowText())
        assertEquals("the total goes on", 3L, p.totalWaitedMs())
    }

    @Test
    fun `from four threads at the same instant no two slots are less than 2 ms apart`() {
        // The clock gives a different reading to each caller, 1 us apart, so the slots are really contended.
        val ticking = AtomicLong(0L)
        val p = SendPacer(nanoTime = { ticking.addAndGet(1_000L) }, waitUntil = {})
        val slots = ConcurrentLinkedQueue<Long>()
        val go = CountDownLatch(1)
        val threads = List(4) {
            Thread {
                go.await()
                repeat(250) { slots.add(p.reserve(ticking.addAndGet(1_000L))) }
            }.also { it.start() }
        }
        go.countDown()
        threads.forEach { it.join() }
        val sorted = slots.sorted()
        assertEquals(1000, sorted.size)
        assertEquals("every slot is its own", 1000, sorted.toSet().size)
        val closest = sorted.zipWithNext { a, b -> b - a }.min()
        assertTrue("two packets $closest ns apart", closest >= SendPacer.GAP_NS)
    }

    @Test
    fun `from four threads at one frozen instant the waits are the slots 0, 2, 4 ms and so on whatever the order`() {
        val p = SendPacer(nanoTime = { 0L }, waitUntil = {})
        val waited = ConcurrentLinkedQueue<Long>()
        val go = CountDownLatch(1)
        val threads = List(4) {
            Thread {
                go.await()
                repeat(50) { waited.add(p.pace()) }
            }.also { it.start() }
        }
        go.countDown()
        threads.forEach { it.join() }
        assertEquals((0 until 200).map { it * 2 * ms }, waited.sorted())
    }

    @Test
    fun `a real wait lasts until its deadline and an interrupted thread does not wait and keeps its flag`() {
        val deadline = System.nanoTime() + 3 * ms
        SendPacer.parkUntil(deadline)
        assertTrue("waited to the deadline", System.nanoTime() >= deadline)
        Thread.currentThread().interrupt()
        try {
            val far = System.nanoTime() + 10_000 * ms
            SendPacer.parkUntil(far)
            assertTrue("did not wait for it", System.nanoTime() < far)
            assertTrue("the flag is still set", Thread.currentThread().isInterrupted)
        } finally {
            Thread.interrupted()
        }
    }

    @Test
    fun `with no extra gap the pacer is the one of always, slot for slot and wait for wait`() {
        val plain = pacer()
        val withZero = pacer()
        val a = mutableListOf<Long>()
        val b = mutableListOf<Long>()
        for (now in listOf(0L, 0L, 1 * ms, 1 * ms, 9 * ms, 9 * ms, 9 * ms)) {
            assertEquals(plain.reserve(now), withZero.reserve(now, 0L))
            a += plain.reserve(now + 1)
            b += withZero.reserve(now + 1, extraGapNs = 0L)
        }
        assertEquals(a, b)
        fun waits(extra: Boolean): List<Long> {
            clock.set(0L)
            val p = pacer()
            return listOf(0L, 0L, 1 * ms, 1 * ms, 9 * ms, 9 * ms).map { now ->
                clock.set(maxOf(clock.get(), now))
                if (extra) p.pace(0L) else p.pace()
            }
        }
        assertEquals(waits(extra = false), waits(extra = true))
    }

    @Test
    fun `an extra gap goes into the slot, so the real gap to the packet before is the sum`() {
        val p = pacer()
        assertEquals("the first packet leaves at once", 0L, p.pace())
        assertEquals("the second asks 1.5 ms more: 3.5 ms in all", 3_500_000L, p.pace(1_500_000L))
        assertEquals(3_500_000L, clock.get())
        assertEquals("the next without extra is 2 ms after it", 2L * ms, p.pace())
        assertEquals(5_500_000L, clock.get())
    }

    @Test
    fun `a frame of 25 packets with 2 ms extra leaves 4 ms apart and takes 96 ms, one of 25 with none 2 ms apart and 48`() {
        fun send(extra: Long): List<Long> {
            val p = pacer()
            clock.set(0L)
            return (0 until 25).map { i -> p.pace(if (i == 0) 0L else extra); clock.get() }
        }
        val spaced = send(2L * ms)
        assertEquals((0 until 25).map { it * 4L * ms }, spaced)
        val plain = send(0L)
        assertEquals((0 until 25).map { it * 2L * ms }, plain)
    }

    @Test
    fun `a packet that comes late for its slot leaves at once whatever the extra, and a negative extra counts as none`() {
        val p = pacer()
        p.pace()
        clock.set(50 * ms)
        assertEquals(0L, p.pace(2L * ms))
        assertEquals(50L * ms, clock.get())
        assertEquals("a negative extra is no extra", 2L * ms, p.pace(-5L * ms))
    }

    @Test
    fun `the window text counts the extra as waited like the rest`() {
        val p = pacer()
        p.pace()
        p.pace(2L * ms)
        assertEquals("pace=on waited=4.0ms max=4.0ms", p.windowText())
    }
}
