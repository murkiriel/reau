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
    private fun still(fps: Int, ownEvery: Int, answers: Boolean = true, seconds: Int = 60, keyframeSec: Int = 1, lightFps: Int = fps): Run {
        val g = StreamGovernor(fps, keyframeSec = keyframeSec, lightScreenFps = lightFps)
        g.start(0)
        val (_, idleMs) = DashLogic.frameIntervalsMsForFps(fps)
        var nextFrameMs = 0L
        var frames = 0
        var sinceKey = 0
        var wanted = true
        val asked = mutableListOf<Pair<Long, String>>()
        val keys = mutableListOf<Long>()
        for (poll in 1..seconds * 4) {
            val now = poll * 250L
            var out = 0
            var key = 0
            while (nextFrameMs < now) {
                nextFrameMs += idleMs
                out++
                frames++
                sinceKey++
                if (wanted || sinceKey >= ownEvery) {
                    wanted = false
                    sinceKey = 0
                    key = 1
                    keys += now
                }
            }
            val said = g.onPoll(
                StreamGovernor.Poll(
                    now, DashCompositor.Stats(if (poll == 1) 1 else 0, if (poll == 1) 1 else 0, out, 0L), framesOut = out, bytesOut = out * 1_000L, keyframes = key,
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
    fun `one that keeps its interval is never asked`() {
        for (fps in listOf(2, 4, 6)) {
            for (keyframeSec in listOf(1, 2)) {
                val run = still(fps, ownEvery = fps * keyframeSec, seconds = 600, keyframeSec = keyframeSec)
                assertEquals("$fps fps, $keyframeSec s", emptyList<Pair<Long, String>>(), run.overdue())
            }
        }
        // Nor one that is a little late with it.
        assertEquals(emptyList<Pair<Long, String>>(), still(6, ownEvery = 11, seconds = 600).overdue())
    }

    @Test
    fun `one that answers no request is asked once in two intervals and no more, and the pace stays`() {
        val run = still(6, ownEvery = Int.MAX_VALUE, answers = false)
        val gaps = run.asked.zipWithNext { a, b -> b.first - a.first }
        assertTrue("${run.asked}", gaps.isNotEmpty() && gaps.all { it >= 3_750 })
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
