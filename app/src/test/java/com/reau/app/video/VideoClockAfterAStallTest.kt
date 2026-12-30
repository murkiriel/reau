package com.reau.app.video

import com.reau.app.dash.video.DashEncoder
import java.io.File
import java.util.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The video clock after a stall of the drawing thread ([StallClock.pastTheRepeats]). The encoder of the dash repeats the last frame while it is given none, stamping each repeat
 * one [REPEAT] later, and drops a frame stamped no later than what it has already sent.
 */
class VideoClockAfterAStallTest {
    private val last = 50_000L

    /** The stamp of the frame the ticks counted [countedMs] for, [realMs] after the one stamped [lastStamp]. */
    private fun stamped(countedMs: Long, realMs: Long, lastStamp: Long = last, slowPercent: Int = 0): Long = after(countedMs, realMs, lastStamp, slowPercent).stampMs

    private fun after(countedMs: Long, realMs: Long, lastStamp: Long = last, slowPercent: Int = 0): CompositorRules.VideoClock =
        StallClock.pastTheRepeats(CompositorRules.advance(lastStamp, lastStamp.toDouble(), countedMs, slowPercent), lastStamp, countedMs, realMs)

    /** The latest stamp the encoder has sent [realMs] after the frame stamped [last]: it repeats it ten times at most. */
    private fun sent(realMs: Long): Long = last + minOf(10L, realMs / REPEAT) * REPEAT

    @Test
    fun `with no stall the clock is the very one of before, at every pace`() {
        val random = Random(1)
        for (fps in 1..8) {
            val active = 1_000L / fps
            val idle = maxOf(active * 2, 250L)
            var counted = active
            while (counted < idle + active) {
                for (slow in listOf(0, 5, 10)) {
                    repeat(200) {
                        // A tick, a draw or a post up to 100 ms late (or early).
                        val real = maxOf(0L, counted + random.nextInt(201) - 100)
                        val before = CompositorRules.advance(last, last + 0.4, counted, slow)
                        assertSame("$fps fps, counted $counted, real $real, slow $slow", before, StallClock.pastTheRepeats(before, last, counted, real))
                    }
                }
                counted += active
            }
        }
    }

    @Test
    fun `a frame off the tick, which counts the real time, keeps its stamp however long it took to come`() {
        for (real in 1L..12_000L) {
            assertEquals("counted $real", last + real, stamped(countedMs = real, realMs = real))
            assertEquals("the preview drawn after the last one took 100 ms of it, counted $real", last + real, stamped(countedMs = real, realMs = real + 100))
        }
    }

    @Test
    fun `after a stall the next frame is stamped past everything the encoder repeated, at the real time`() {
        for (real in 900L..30_000L) {
            for (counted in listOf(125L, 167L, 1_000L)) {
                if (last + counted > sent(real)) continue
                val stamp = stamped(counted, real)
                assertTrue("stall $real, counted $counted: $stamp is not past ${sent(real)}", stamp > sent(real))
                if (real - counted > 100) assertEquals("stall $real, counted $counted", last + real + 100, stamp)
            }
        }
    }

    @Test
    fun `the repeats count from as little as a tenth of a second early, the handing of a frame taking time`() {
        assertEquals(last + 167, stamped(countedMs = 167, realMs = 799))
        assertEquals(last + 900, stamped(countedMs = 167, realMs = 800))
    }

    @Test
    fun `a stamp equal to a repeat is dropped too, and one past it is left alone`() {
        assertEquals("equal to the repeat", last + 1_200, stamped(countedMs = 900, realMs = 1_100))
        assertEquals("one past it", last + 901, stamped(countedMs = 901, realMs = 1_100))
        assertEquals("behind the real time, but the repeat has not reached it", last + 1_000, stamped(countedMs = 1_000, realMs = 1_500))
        assertEquals("on the second repeat", last + 2_300, stamped(countedMs = 1_800, realMs = 2_200))
    }

    @Test
    fun `the clock knob's own lag is no stall`() {
        // 2 frames a second, the knob at 10: the ticks are on time, the clock a tenth behind them.
        assertEquals(last + 450, stamped(countedMs = 500, realMs = 500, slowPercent = 10))
        assertEquals(last + 1_620, stamped(countedMs = 1_800, realMs = 1_850, slowPercent = 10))
        // The same clock after a stall goes past the repeats like any other.
        assertEquals(last + 3_100, stamped(countedMs = 500, realMs = 3_000, slowPercent = 10))
    }

    @Test
    fun `the clock goes on from the new stamp, never back, never the same twice and with no frames to make up`() {
        var lastStamp = last
        var pts = last.toDouble()
        // Ticks at 6 frames a second, a stall before some of them.
        for (real in listOf(167L, 3_000L, 167L, 167L, 25_000L, 167L, 950L, 167L)) {
            val clock = StallClock.pastTheRepeats(CompositorRules.advance(lastStamp, pts, 167, 0), lastStamp, 167, real)
            val expected = lastStamp + if (real == 167L) 167L else real + 100
            assertEquals("after $real", expected, clock.stampMs)
            assertEquals("the clock stands at the stamp", clock.stampMs.toDouble(), clock.ptsMs, 0.0)
            lastStamp = clock.stampMs
            pts = clock.ptsMs
        }
    }

    @Test
    fun `frames the output refuses do not run the clock ahead`() {
        // 6 frames a second, every one refused for up to 10 s: the time since the last taken grows, and so does the stamp of the last refused.
        var lastStamp = last
        var pts = last.toDouble()
        for (frame in 1..60) {
            val real = frame * 167L
            val clock = StallClock.pastTheRepeats(CompositorRules.advance(lastStamp, pts, 167, 0), last, 167, real)
            assertTrue("refused $frame: ${clock.stampMs - last} for $real", clock.stampMs - last in real..real + 100)
            assertTrue("refused $frame: past the one before", clock.stampMs > lastStamp)
            assertTrue("refused $frame: past what the encoder repeated", clock.stampMs > sent(real))
            lastStamp = clock.stampMs
            pts = clock.ptsMs
        }
    }

    @Test
    fun `the rule is told of the repeat the encoder is set to`() {
        assertEquals(REPEAT, DashEncoder.REPEAT_AFTER_US / 1_000)
    }

    @Test
    fun `the compositor asks it with the time since the output took a frame, and a new output has taken none`() {
        val source = File("src/main/java/com/reau/app/video/DashCompositor.kt").readText()
        assertTrue(
            "the rule is asked, but not of an output that has taken nothing",
            "val gapMs = SystemClock.uptimeMillis() - handedAtMs\n        val clock = if (handedAtMs == 0L) counted else StallClock.pastTheRepeats(counted, handedStampMs, sinceLastFrameMs, gapMs)\n" in source,
        )
        assertTrue(
            "only a frame the output took counts, its hour and its stamp",
            "val posted = gl.post(stampMs)\n        if (posted) {\n            handedAtMs = SystemClock.uptimeMillis()\n            handedStampMs = stampMs\n        }\n" in source,
        )
        val drop = source.substringAfter("private fun dropOutput() {").substringBefore("\n    }")
        assertTrue("a new output starts from none", "handedAtMs = 0L" in drop)
    }

    private companion object {
        const val REPEAT = 900L
    }
}
