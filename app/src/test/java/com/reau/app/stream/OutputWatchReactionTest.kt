package com.reau.app.stream

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * The reaction of the watch over the video's way out ([OutputWatch.StallReaction], the debug build's "Reagir à saída de vídeo parada", 15/12/2026): the stall of 14/12 (the output thread inside one send for 13 s, the compositor drawing,
 * the dash alive) is answered once, after 5 s, with a line, by ending the dash session; at most once in 60 s whatever the stream; not when the thread is in the recording's write; and with no reaction given the watch is exactly what it was.
 */
class OutputWatchReactionTest {
    private var now = 10_000L
    private var heardAgo: Long? = 100L
    private var inRecording = false
    private val lines = mutableListOf<String>()
    private val acted = mutableListOf<Long>()
    private val throttle = OutputWatch.Throttle()
    private val reacting = OutputWatch(
        clockMs = { now },
        panelHeardAgoMs = { heardAgo },
        stacks = { "stacks" },
        write = { lines += it },
        reaction = OutputWatch.StallReaction(act = { acted += it }, stuckInRecording = { inRecording }, throttle = throttle),
    )

    /** The thread is inside the handling of a buffer since [from], and the compositor draws at each look. */
    private fun stuckSince(w: OutputWatch, from: Long) {
        now = from
        w.drawn()
        w.emitStarted()
        w.emitEnded()
        now = from + 10
        w.emitStarted()
    }

    private fun lookAt(w: OutputWatch, ms: Long) {
        now = ms - 50
        w.drawn()
        now = ms
        w.tick()
    }

    private fun lookEvery(w: OutputWatch, from: Long, to: Long) {
        var t = from
        while (t <= to) { lookAt(w, t); t += 500 }
    }

    @Test
    fun `a stall of 5 s inside one buffer with the compositor drawing and the dash alive is reacted to once, with its line`() {
        stuckSince(reacting, 10_000)
        lookEvery(reacting, 12_000, 14_500)
        assertEquals("under 5 s: only the stall's own line", emptyList<Long>(), acted)
        lookEvery(reacting, 15_000, 30_000)
        assertEquals("once for the whole episode", 1, acted.size)
        assertTrue(acted.toString(), acted.single() in 5_000L..5_500L)
        val reaction = lines.single { "output stall reaction" in it }
        assertTrue(reaction, reaction.startsWith("W: output stall reaction: the video session is ended as a lost link, to be made again, after 5."))
        assertEquals("the stall's line and the reaction's", 2, lines.size)
    }

    @Test
    fun `no reaction is given, nothing is done and nothing more is written`() {
        val plain = OutputWatch(clockMs = { now }, panelHeardAgoMs = { heardAgo }, stacks = { "stacks" }, write = { lines += it })
        stuckSince(plain, 10_000)
        lookEvery(plain, 12_000, 40_000)
        assertEquals(1, lines.size)
        assertTrue(lines.single(), lines.single().startsWith("W: output stalled"))
    }

    @Test
    fun `a dash that is not alive, or an encoder that gave no buffer, is no reason`() {
        // The dash gone: the episode ends where it was last heard, the reaction is not asked.
        stuckSince(reacting, 10_000)
        lookEvery(reacting, 12_000, 13_500)
        heardAgo = null
        lookEvery(reacting, 14_000, 30_000)
        assertEquals(emptyList<Long>(), acted)
        assertFalse(lines.toString(), lines.any { "output stall reaction" in it })
        // The output stopped with no buffer being handled (the encoder gave none): the stall is told, but there is no thread to let go.
        heardAgo = 100L
        val idle = OutputWatch(clockMs = { now }, panelHeardAgoMs = { heardAgo }, stacks = { "s" }, write = { lines += it }, reaction = OutputWatch.StallReaction(act = { acted += it }, throttle = OutputWatch.Throttle()))
        now = 40_000
        idle.drawn()
        idle.emitStarted()
        idle.emitEnded()
        lookEvery(idle, 42_000, 60_000)
        assertEquals(emptyList<Long>(), acted)
    }

    @Test
    fun `a dash that comes back while the thread is still stuck gets 5 s alive before the reaction`() {
        stuckSince(reacting, 10_000)
        lookEvery(reacting, 12_000, 13_000)
        heardAgo = null
        lookEvery(reacting, 13_500, 20_000)
        heardAgo = 100L
        lookEvery(reacting, 20_500, 24_500)
        assertEquals("the thread was stuck for 14 s, but the dash is alive again for only 4 s", emptyList<Long>(), acted)
        lookEvery(reacting, 25_000, 27_000)
        assertEquals(1, acted.size)
    }

    @Test
    fun `a compositor that stopped drawing while the thread is stuck is no reason to end the session`() {
        stuckSince(reacting, 10_000)
        lookEvery(reacting, 12_000, 13_500)
        // No more frames drawn from here: the look no longer finds the compositor drawing.
        var t = 14_000L
        while (t <= 30_000L) { now = t; reacting.tick(); t += 500 }
        assertEquals(emptyList<Long>(), acted)
        assertFalse(lines.toString(), lines.any { "output stall reaction" in it })
    }

    @Test
    fun `a buffer that began after the encoder gave none for a while is not a thread that stood inside it`() {
        now = 10_000
        reacting.drawn()
        reacting.emitStarted()
        reacting.emitEnded()
        lookEvery(reacting, 10_500, 15_500)
        // 5 s of nothing, then a buffer begins: the stall is 5 s old, the thread has been inside for 0.
        now = 16_000
        reacting.drawn()
        reacting.emitStarted()
        lookAt(reacting, 16_100)
        assertEquals(emptyList<Long>(), acted)
    }

    @Test
    fun `the thread in the recording's write is left alone, said once, and the throttle is not taken`() {
        inRecording = true
        stuckSince(reacting, 10_000)
        lookEvery(reacting, 12_000, 25_000)
        assertEquals(emptyList<Long>(), acted)
        assertEquals(1, lines.count { "output stall reaction skipped" in it && "recording's write" in it })
        assertTrue("it is free for a stall that is not the recording's", throttle.take(now, OutputWatch.REACT_EVERY_MS))
    }

    @Test
    fun `at most one reaction in 60 s, across the watches of the process, and again after them`() {
        stuckSince(reacting, 10_000)
        lookEvery(reacting, 12_000, 16_000)
        assertEquals(1, acted.size)
        // The next stream's watch, 20 s after: the same throttle says no, once, in its line.
        val next = OutputWatch(
            clockMs = { now }, panelHeardAgoMs = { heardAgo }, stacks = { "s" }, write = { lines += it },
            reaction = OutputWatch.StallReaction(act = { acted += it }, throttle = throttle),
        )
        stuckSince(next, 36_000)
        lookEvery(next, 38_000, 50_000)
        assertEquals(1, acted.size)
        assertEquals(1, lines.count { "output stall reaction skipped" in it && "less than 60 s ago" in it })
        // 60 s after the first reaction (made at 15_000 or so): allowed.
        val later = OutputWatch(
            clockMs = { now }, panelHeardAgoMs = { heardAgo }, stacks = { "s" }, write = { lines += it },
            reaction = OutputWatch.StallReaction(act = { acted += it }, throttle = throttle),
        )
        stuckSince(later, 80_000)
        lookEvery(later, 82_000, 90_000)
        assertEquals(2, acted.size)
    }

    @Test
    fun `the throttle a reaction has by default is the one of the whole process, not one for each stream`() {
        val a = OutputWatch.StallReaction(act = {})
        val b = OutputWatch.StallReaction(act = {})
        assertTrue(a.throttle === b.throttle && a.throttle === OutputWatch.Throttle.SHARED)
    }

    @Test
    fun `the throttle keeps two reactions the gap apart`() {
        val t = OutputWatch.Throttle()
        assertTrue(t.take(1_000, 60_000))
        assertFalse(t.take(60_999, 60_000))
        assertTrue(t.take(61_000, 60_000))
        assertFalse(t.take(61_001, 60_000))
        assertEquals(5_000L, OutputWatch.REACT_AFTER_MS)
        assertEquals(60_000L, OutputWatch.REACT_EVERY_MS)
    }

    @Test
    fun `the reaction is called after the watch's lock is let go, so ending the stream from it can close the watch`() {
        // Kept from the wait itself: the watch swallows what the reaction throws, and once the reaction returns the lock is free and the close ends anyway,
        // so a flag set by that thread would not tell the two apart.
        var closedInTime = false
        lateinit var w: OutputWatch
        w = OutputWatch(
            clockMs = { now }, panelHeardAgoMs = { heardAgo }, stacks = { "s" }, write = { lines += it },
            reaction = OutputWatch.StallReaction(
                act = {
                    // What ending the stream does from another thread: it closes the watch, which takes the lock.
                    val done = CountDownLatch(1)
                    thread { w.close(); done.countDown() }
                    closedInTime = done.await(3, TimeUnit.SECONDS)
                },
                throttle = OutputWatch.Throttle(),
            ),
        )
        stuckSince(w, 10_000)
        lookEvery(w, 12_000, 16_000)
        assertTrue("the close waited for the lock the reaction held", closedInTime)
    }

    @Test
    fun `a reaction that throws does not stop the watch`() {
        val w = OutputWatch(
            clockMs = { now }, panelHeardAgoMs = { heardAgo }, stacks = { "s" }, write = { lines += it },
            reaction = OutputWatch.StallReaction(act = { error("boom") }, throttle = OutputWatch.Throttle()),
        )
        stuckSince(w, 10_000)
        lookEvery(w, 12_000, 20_000)
        assertTrue(lines.any { "output stall reaction:" in it })
    }

    @Test
    fun `the episode that ends lets the next one be reacted to again, when the throttle allows`() {
        stuckSince(reacting, 10_000)
        lookEvery(reacting, 12_000, 16_000)
        assertEquals(1, acted.size)
        now = 17_000
        reacting.emitEnded()
        lookAt(reacting, 17_500)
        // A second stall in the same stream, 70 s later.
        stuckSince(reacting, 80_000)
        lookEvery(reacting, 82_000, 88_000)
        assertEquals(2, acted.size)
    }
}
