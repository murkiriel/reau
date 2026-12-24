package com.reau.app.stream

import com.reau.app.stream.StreamGovernor.Action
import com.reau.app.video.DashCompositor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The change of the wallpaper's slide asks the encoder for a keyframe (09/12/2026, [VideoLoop.requestKeyframe], told to the governor as [StreamGovernor.syncRequested]): the new picture then
 * goes out whole, a median 17.7 kB, and not as the P frame of 28 kB (up to 78 kB) that it came out as. The wiring is in WallpaperModeIsWiredTest; here, that the governor takes it as every
 * other request of the loop does: it counts from it, so the clock's own ask for a keyframe of a still picture never lands on top of it.
 */
class SlideKeyframeTest {
    private var nowMs = 0L

    /** A still wallpaper: frames go out, none is drawn, the encoder's count (4 fps, 2 s) is longer than the 2 s that the still pace is asked at. */
    private fun still(): StreamGovernor = StreamGovernor(4, keyframeSec = 2).also { it.start(nowMs) }

    private fun StreamGovernor.poll(): List<Action> {
        nowMs += 250
        return onPoll(
            StreamGovernor.Poll(
                nowMs = nowMs, compositor = DashCompositor.Stats(0, 0, 1, 0L), framesOut = 1, bytesOut = 1_000L,
                lateFrames = 0, encodeNs = 0L, dashAcks = 1, firstFrameConfirmed = true,
            ),
        )
    }

    /** Polls for [ms] and gives the times at which the clock asked for a keyframe of its own. */
    private fun StreamGovernor.idleAsks(ms: Long): List<Long> {
        val until = nowMs + ms
        val asks = ArrayList<Long>()
        while (nowMs < until) if (poll().any { it is Action.RequestSync && it.reason == "idle" }) asks += nowMs
        return asks
    }

    @Test
    fun `a still wallpaper is asked for a keyframe at the clock's interval, which is what the slide's request is counted against`() {
        val g = still()
        val asks = g.idleAsks(20_000)
        assertEquals("asks: $asks", 10, asks.size)
        asks.zipWithNext().forEach { (a, b) -> assertEquals("one every 2 s", 2_000.0, (b - a).toDouble(), 250.0) }
    }

    @Test
    fun `the clock's own ask for a still picture waits its interval from the slide's request, never on top of it`() {
        val g = still()
        val first = g.idleAsks(10_000).last()
        // The slide changes half an interval after the clock's last ask: the request of the slide is the last keyframe asked, and the clock waits the whole interval from it.
        g.idleAsks(1_000)
        val slideAt = nowMs
        g.syncRequested("slide change", slideAt)
        val next = g.idleAsks(5_000).first()
        assertTrue("the clock's next ask came at $next, ${next - slideAt} ms after the slide's request (the last ask was at $first)", next - slideAt >= 2_000L)
    }

    @Test
    fun `the slide's request is told in the window's list of who asked, under its own reason`() {
        val g = still()
        g.poll()
        g.syncRequested("slide change", nowMs)
        val lines = ArrayList<String>()
        repeat(40) { g.poll().filterIsInstance<Action.Log>().map { it.line }.filter { it.startsWith("video fps") }.forEach(lines::add) }
        assertTrue(lines.toString(), lines.any { "slide change:1" in it })
    }
}
