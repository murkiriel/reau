package com.reau.app.stream

import com.reau.app.video.DashCompositor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * An encoder that does not keep its keyframe interval is asked for one ([DashLogic.keyframeOverdue]): Android's old software encoder made one only every 1000 frames, which on a still picture was
 * minutes with none (bench of 28/12/2026). One that keeps its interval is never asked anything more.
 */
class OverdueKeyframeTest {
    private class Run(val asked: List<Pair<Long, String>>, val keys: List<Long>)

    /**
     * [seconds] of a still picture, as a still wallpaper's (one new picture, then repeats at half the pace): the encoder gives the stream's first keyframe, then one every [ownEvery] frames (and
     * starts its count again at any keyframe), and answers a request at its next frame when [answers].
     */
    private fun still(
        fps: Int, ownEvery: Int, answers: Boolean = true, seconds: Int = 60, keyframeSec: Int = 1, lightFps: Int = fps,
        moving: Boolean = false, pollMs: Long = 250L, own: (frame: Int, sinceKey: Int) -> Boolean = { _, sinceKey -> sinceKey >= ownEvery },
        g: StreamGovernor = StreamGovernor(fps, keyframeSec = keyframeSec, lightScreenFps = lightFps),
    ): Run {
        g.start(0)
        val (activeMs, stillMs) = DashLogic.frameIntervalsMsForFps(fps)
        val frameMs = if (moving) activeMs else stillMs
        var nextFrameMs = 0L
        var frames = 0
        var sinceKey = 0
        var wanted = true
        val asked = mutableListOf<Pair<Long, String>>()
        val keys = mutableListOf<Long>()
        for (poll in 1..(seconds * 1_000L / pollMs).toInt()) {
            val now = poll * pollMs
            var out = 0
            var key = 0
            while (nextFrameMs < now) {
                nextFrameMs += frameMs
                out++
                frames++
                sinceKey++
                if (wanted || own(frames, sinceKey)) {
                    wanted = false
                    sinceKey = 0
                    key = 1
                    keys += now
                }
            }
            val said = g.onPoll(
                StreamGovernor.Poll(
                    now, DashCompositor.Stats(if (moving || poll == 1) 1 else 0, if (moving || poll == 1) 1 else 0, out, 0L), framesOut = out, bytesOut = out * 1_000L, keyframes = key,
                    lateFrames = 0, encodeNs = 0, dashAcks = 0, firstFrameConfirmed = true,
                ),
            )
            said.filterIsInstance<StreamGovernor.Action.RequestSync>().forEach {
                asked += now to it.reason
                if (answers) wanted = true
            }
        }
        return Run(asked, keys)
    }

    /** The requests of this rule alone: the still picture's own (at 2 fps and 2 s, say) are not its business. */
    private fun Run.overdue() = asked.filter { it.second == "overdue" }

    private fun longestGapMs(keys: List<Long>) = keys.zipWithNext { a, b -> b - a }.max()

    @Test
    fun `an encoder that makes a keyframe only every 1000 frames is asked on a still picture`() {
        for (fps in listOf(4, 6)) {
            val run = still(fps, ownEvery = 1_000)
            assertTrue("$fps fps: no keyframe for ${longestGapMs(run.keys)} ms", longestGapMs(run.keys) <= 5_000)
            assertTrue("$fps fps: ${run.asked}", run.asked.all { it.second == "overdue" })
        }
    }

    @Test
    fun `while the picture moves, one that keeps none is asked every second once it has missed two`() {
        val run = still(4, ownEvery = 1_000, moving = true)
        val gaps = run.keys.zipWithNext { a, b -> b - a }
        assertTrue("the first miss takes two intervals: $gaps", gaps.first() <= 2_500)
        assertTrue("then about a second: $gaps", gaps.drop(1).all { it in 750L..1_000L })
        assertTrue("${run.asked}", run.asked.drop(1).all { it.second == "overdue" })
    }

    @Test
    fun `at 6 fps, with the polls a little late, it is asked about every second too`() {
        val gaps = still(6, ownEvery = 1_000, moving = true, pollMs = 257L).keys.zipWithNext { a, b -> b - a }
        assertTrue("$gaps", gaps.size > 40 && gaps.drop(1).all { it in 750L..1_300L })
    }

    @Test
    fun `one that missed its keyframes once and then keeps them again is left alone`() {
        // It counts its own frames whatever is asked of it: a request on top of its own would make two.
        val run = still(6, ownEvery = 6, moving = true, seconds = 120, own = { frame, _ -> frame % 6 == 0 && frame !in 30..48 })
        assertTrue("it was asked while it missed them: ${run.asked}", run.overdue().isNotEmpty())
        assertEquals(emptyList<Pair<Long, String>>(), run.overdue().filter { it.first > 12_000 })
    }

    @Test
    fun `it is so on every Android, in the loop's own governor`() {
        val gaps = still(6, ownEvery = 1_000, moving = true, g = VideoLoop.governorFor(VideoLoop.Settings(), 0)).keys.zipWithNext { a, b -> b - a }
        assertTrue("$gaps", gaps.size > 40 && gaps.drop(1).all { it in 500L..1_250L })
        for (file in listOf("DashLogic", "StreamGovernor")) assertFalse(file, "SDK_INT" in File("src/main/java/com/reau/app/stream/$file.kt").readText())
    }

    @Test
    fun `a new stream waits for the miss again`() {
        val g = StreamGovernor(4, keyframeSec = 1, lightScreenFps = 4)
        still(4, ownEvery = 1_000, moving = true, g = g)
        assertEquals(emptyList<Pair<Long, String>>(), still(4, ownEvery = 4, moving = true, g = g).overdue())
        val again = still(4, ownEvery = 1_000, moving = true, g = g)
        assertTrue("${again.asked}", again.overdue().first().first >= 2_000)
    }

    @Test
    fun `one that keeps its interval is never asked`() {
        for (fps in listOf(2, 4, 6)) {
            for (keyframeSec in listOf(1, 2)) {
                val run = still(fps, ownEvery = fps * keyframeSec, seconds = 600, keyframeSec = keyframeSec)
                assertEquals("$fps fps, $keyframeSec s", emptyList<Pair<Long, String>>(), run.overdue())
            }
        }
        for (fps in listOf(4, 6)) assertEquals("$fps fps, moving", emptyList<Pair<Long, String>>(), still(fps, ownEvery = fps, moving = true, seconds = 600).overdue())
        // Nor one that is a little late with it.
        assertEquals(emptyList<Pair<Long, String>>(), still(6, ownEvery = 11, seconds = 600).overdue())
    }

    @Test
    fun `on a still picture one that missed its own is asked where they would be, every two seconds`() {
        for (fps in listOf(4, 6)) {
            val gaps = still(fps, ownEvery = 1_000).keys.zipWithNext { a, b -> b - a }
            assertTrue("$fps fps: $gaps", gaps.size > 20 && gaps.drop(1).all { it in 1_750L..2_250L })
        }
    }

    @Test
    fun `a request of someone else puts off the clock's, once the miss is known`() {
        val g = StreamGovernor(6)
        still(6, ownEvery = 1_000, moving = true, seconds = 20, g = g)
        g.syncRequested("stream restart", 20_100)
        fun asks(now: Long) = g.onPoll(
            StreamGovernor.Poll(now, DashCompositor.Stats(1, 1, 1, 0L), framesOut = 1, bytesOut = 1_000, lateFrames = 0, encodeNs = 0, dashAcks = 0, firstFrameConfirmed = true),
        ).filterIsInstance<StreamGovernor.Action.RequestSync>()
        for (now in listOf(20_250L, 20_500L, 20_750L)) assertTrue("$now", asks(now).isEmpty())
        assertEquals(listOf("overdue"), asks(21_000).map { it.reason })
    }

    @Test
    fun `one that answers no request is asked once in an interval and no more, and the pace stays`() {
        val run = still(6, ownEvery = Int.MAX_VALUE, answers = false)
        val gaps = run.asked.zipWithNext { a, b -> b.first - a.first }
        assertTrue("${run.asked}", gaps.isNotEmpty() && gaps.all { it >= 1_500 })
    }

    @Test
    fun `the pace's own requests leave nothing overdue`() {
        // The Original map's stream, its interval lengthened for the light screens: the loop asks by itself, and an encoder that only answers gets those requests alone.
        val run = still(4, ownEvery = Int.MAX_VALUE, lightFps = 6)
        assertTrue("${run.asked}", run.asked.isNotEmpty() && run.asked.none { it.second == "overdue" })
    }

    @Test
    fun `a keyframe asked for after a loss starts the count again`() {
        val g = StreamGovernor(6)
        g.start(0)
        fun poll(now: Long, frames: Int, keyframes: Int = 0) = g.onPoll(
            StreamGovernor.Poll(
                now, DashCompositor.Stats(0, 0, frames, 0L), framesOut = frames, bytesOut = 1_000, keyframes = keyframes, lateFrames = 0, encodeNs = 0, dashAcks = 0, firstFrameConfirmed = true,
            ),
        ).filterIsInstance<StreamGovernor.Action.RequestSync>()
        poll(250, 1, keyframes = 1)
        assertTrue(poll(3_000, 11).isEmpty())
        g.syncRequested("stream restart", 3_100)
        assertTrue("on top of the restart's", poll(3_250, 1).isEmpty())
        assertTrue(poll(6_000, 10).isEmpty())
        assertEquals(listOf("overdue"), poll(6_250, 1).map { it.reason })
    }

    @Test
    fun `nothing is asked before the stream's first keyframe`() {
        val g = StreamGovernor(6)
        g.start(0)
        for (i in 1..40) {
            val said = g.onPoll(
                StreamGovernor.Poll(i * 250L, DashCompositor.Stats(0, 0, 1, 0L), framesOut = 1, bytesOut = 1_000, lateFrames = 0, encodeNs = 0, dashAcks = 0, firstFrameConfirmed = true),
            )
            assertTrue("$i", said.none { it is StreamGovernor.Action.RequestSync })
        }
    }

    @Test
    fun `an overdue keyframe waits for the gradual refresh, and the other requests do not`() {
        assertTrue(DashLogic.syncWaits("overdue", gradualOn = true))
        assertFalse(DashLogic.syncWaits("overdue", gradualOn = false))
        assertFalse(DashLogic.syncWaits("pace", gradualOn = true))
        val loop = File("src/main/java/com/reau/app/stream/VideoLoop.kt").readText()
        assertTrue("if (!DashLogic.syncWaits(reason, running.gradualOn)) running.requestSyncFrame()" in loop)
        assertTrue("RequestSync -> syncFor(action.reason)" in loop)
    }
}
