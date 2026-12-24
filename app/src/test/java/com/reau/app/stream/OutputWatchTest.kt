package com.reau.app.stream

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The watch over the video's way out ([OutputWatch]) driven by hand: it says nothing while buffers come out, writes ONE line when they stop with the compositor drawing and the dash alive, ONE when they
 * come back, and its numbers (`out_stall=`, the summary's) are the time stood still.
 */
class OutputWatchTest {
    private var now = 10_000L
    private var heardAgo: Long? = 100L
    private val lines = mutableListOf<String>()
    private val ended = mutableListOf<Long>()
    private var stackCalls = 0
    private val watch = OutputWatch(
        clockMs = { now },
        panelHeardAgoMs = { heardAgo },
        stacks = { stackCalls++; "DashEncoderOut: Foo.send:1" },
        write = { lines += it },
        stalledEnded = { ended += it },
    )

    /** A buffer handled between [from] and [to] ms, and the compositor drawing at [from]. */
    private fun flowAt(from: Long) {
        now = from
        watch.drawn()
        watch.emitStarted()
        now = from + 10
        watch.emitEnded()
    }

    private fun tickAt(ms: Long) {
        now = ms
        watch.tick()
    }

    @Test
    fun `a flowing output is never written about`() {
        var t = 10_000L
        repeat(60) {
            flowAt(t)
            tickAt(t + 20)
            t += 167
        }
        assertEquals(emptyList<String>(), lines)
        assertEquals(0, stackCalls)
        assertEquals(0L, watch.takeStalledMs(now))
    }

    @Test
    fun `an output that stops with the compositor drawing and the dash alive is told once, then once when it is back`() {
        flowAt(10_000)
        // Stuck inside the handling of the next buffer.
        now = 10_167
        watch.drawn()
        watch.emitStarted()
        tickAt(11_500)
        assertEquals("under 2 s: nothing yet", emptyList<String>(), lines)
        for (t in 12_000L..24_000L step 500L) {
            now = t - 100
            watch.drawn()
            tickAt(t)
        }
        assertEquals("one line for the whole episode", 1, lines.size)
        assertEquals(1, stackCalls)
        val told = lines.single()
        assertTrue(told, told.startsWith("W: output stalled 2.5 s"))
        assertTrue(told, "the way out's thread is inside the handling of a buffer for 2.3 s" in told)
        assertTrue(told, "DashEncoderOut: Foo.send:1" in told)
        assertTrue(told, "the dash was heard 0.1 s ago" in told)
        assertEquals("the time stood still, up to the look", 13_990L, watch.takeStalledMs(24_000))

        now = 24_100
        watch.emitEnded()
        tickAt(24_200)
        assertEquals(2, lines.size)
        assertEquals("output resumed after 14.1 s", lines[1])
        assertEquals(listOf(14_090L), ended)
        assertEquals("the longest that ended is told once", 14_090L, watch.takeStalledMs(24_300))
        assertEquals(0L, watch.takeStalledMs(24_400))
        tickAt(30_000)
        assertEquals("nothing more while it flows", 2, lines.size)
    }

    @Test
    fun `exactly two seconds without a buffer is a stall`() {
        flowAt(10_000)
        now = 11_950
        watch.drawn()
        tickAt(12_009)
        assertEquals("1.999 s: not yet", emptyList<String>(), lines)
        now = 12_000
        watch.drawn()
        tickAt(12_010)
        assertEquals(1, lines.size)
        assertTrue(lines.single(), lines.single().startsWith("W: output stalled 2.0 s"))
    }

    @Test
    fun `a dash that goes with the output stopped closes the episode where it was last heard, and its time is not counted again`() {
        flowAt(10_000)
        now = 12_100
        watch.drawn()
        tickAt(12_100)
        assertEquals(1, lines.size)
        // The dash was last heard at 13_400; the look at 15_000 finds it gone.
        heardAgo = 100L
        now = 13_500
        watch.drawn()
        tickAt(13_500)
        heardAgo = null
        now = 15_000
        watch.drawn()
        tickAt(15_000)
        assertEquals("output stall ended by the loss of the dash, after 3.4 s (up to the last time it was heard)", lines.last().replace("W: ", ""))
        assertEquals(listOf(3_390L), ended)
        // The dash is back at 20_000 with the output still stopped: the time it was away is the image gap's, the new episode counts from the look that found it gone.
        heardAgo = 100L
        now = 20_000
        watch.drawn()
        tickAt(20_000)
        assertEquals("not yet: under 2 s since it was back", 2, lines.size)
        now = 22_100
        watch.drawn()
        tickAt(22_100)
        assertEquals(3, lines.size)
        assertTrue(lines.last(), lines.last().startsWith("W: output stalled 2.1 s"))
        assertEquals("the stalled time of the first episode, not the dead time", 3_390L, ended.single())
    }

    @Test
    fun `the stream that ends with the dash gone counts the episode up to where the dash was last heard`() {
        flowAt(10_000)
        now = 12_100
        watch.drawn()
        tickAt(12_100)
        heardAgo = null
        now = 30_000
        watch.close()
        assertEquals("output still stalled when the stream ended, after 2.0 s", lines.last())
        assertEquals(listOf(1_990L), ended)
    }

    @Test
    fun `the stacks are dumped once in 30 seconds, and the other episodes are told without them`() {
        fun stall(at: Long) {
            flowAt(at)
            now = at + 2_100
            watch.drawn()
            tickAt(at + 2_100)
            flowAt(at + 2_200)
            tickAt(at + 2_300)
        }
        stall(10_000)
        stall(20_000)
        stall(41_000)
        assertEquals("three episodes, three lines of stall and three of return", 6, lines.size)
        assertEquals(2, stackCalls)
        assertTrue(lines[0], "DashEncoderOut: Foo.send:1" in lines[0])
        assertTrue(lines[2], "stacks skipped (one dump in 30 s)" in lines[2] && "Foo.send" !in lines[2])
        assertTrue(lines[4], "DashEncoderOut: Foo.send:1" in lines[4])
    }

    @Test
    fun `a second episode is told again`() {
        flowAt(10_000)
        tickAt(11_900)
        now = 12_050
        watch.drawn()
        tickAt(12_100)
        assertEquals(1, lines.size)
        flowAt(12_200)
        tickAt(12_300)
        assertEquals(2, lines.size)
        now = 12_300
        flowAt(12_300)
        now = 14_400
        watch.drawn()
        tickAt(14_500)
        assertEquals(3, lines.size)
        assertTrue(lines[2], lines[2].startsWith("W: output stalled"))
    }

    @Test
    fun `no buffer being handled is said, and a poll waiting for the lock is said`() {
        flowAt(10_000)
        now = 11_900
        watch.pollStarted()
        now = 12_100
        watch.drawn()
        tickAt(12_100)
        val told = lines.single()
        assertTrue(told, "no buffer is being handled (the encoder gave none)" in told)
        assertTrue(told, "the poll has waited 0.2 s" in told)
    }

    @Test
    fun `the compositor not drawing is no stall of the way out`() {
        flowAt(10_000)
        tickAt(14_000)
        assertEquals("the picture is still, nothing is asked of the output", emptyList<String>(), lines)
    }

    @Test
    fun `a dash that is not alive is no stall of the way out`() {
        flowAt(10_000)
        now = 12_100
        watch.drawn()
        heardAgo = 3_500L
        tickAt(12_100)
        assertEquals(emptyList<String>(), lines)
        heardAgo = null
        tickAt(12_200)
        assertEquals("a Wi-Fi lost or a dash never heard", emptyList<String>(), lines)
    }

    @Test
    fun `a stream that never sent a buffer is counted from its start`() {
        now = 12_100
        watch.drawn()
        tickAt(12_100)
        assertEquals(1, lines.size)
        assertTrue(lines.single(), lines.single().startsWith("W: output stalled 2.1 s"))
    }

    @Test
    fun `an episode that is going on when the stream ends is told with its time and counted`() {
        flowAt(10_000)
        now = 12_100
        watch.drawn()
        tickAt(12_100)
        now = 15_000
        watch.close()
        assertEquals("output still stalled when the stream ended, after 5.0 s", lines.last())
        assertEquals(listOf(4_990L), ended)
        watch.close()
        assertEquals("told once", 2, lines.size)
    }

    @Test
    fun `the stacks of the watched threads are the top frames of each, and a missing thread says so`() {
        fun frames(n: Int) = (1..n).map { StackTraceElement("com.reau.app.X$it", "m$it", "X.kt", it) }
        val text = OutputWatch.stackText(listOf("DashEncoderOut" to frames(12), "main" to frames(2), "other" to frames(3)))
        assertEquals(
            "DashEncoderOut: X1.m1:1 < X2.m2:2 < X3.m3:3 < X4.m4:4 < X5.m5:5 < X6.m6:6 < X7.m7:7 < X8.m8:8 | video-loop: none | dash-compositor: none | main: X1.m1:1 < X2.m2:2",
            text,
        )
    }

    @Test
    fun `a failing stack reader still writes the line`() {
        val w = OutputWatch({ now }, { 0L }, { error("no stacks") }, { lines += it })
        now = 10_000
        w.emitEnded()
        now = 12_100
        w.drawn()
        w.tick()
        assertTrue(lines.single(), lines.single().endsWith("stacks unavailable"))
    }

    @Test
    fun `the longest write of the recording is kept until it is taken`() {
        watch.noteRecord(2_000_000)
        watch.noteRecord(9_000_000)
        watch.noteRecord(1_000_000)
        assertEquals(9_000_000L, watch.takeRecordMaxNs())
        assertEquals(0L, watch.takeRecordMaxNs())
        assertFalse(lines.isNotEmpty())
    }
}
