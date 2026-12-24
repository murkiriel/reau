package com.reau.app.service

import com.reau.app.dash.DashState
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The video's side of the rider's exit from the navigation on the dash (28/11/2026): the loop is stopped and its encoder let go (not left running with its output
 * thrown away), the next link gets its loop as any link does (the stop ended with the link it was said on, 29/11/2026), and a new guidance starts a NEW loop, which is a new stream: a keyframe first. What
 * goes on the wire is DashSessionExitNavigationTest's; here, who stops and starts the loop.
 */
class ExitNavigationVideoTest {
    private val sides = File("src/main/java/com/reau/app/service/LiveSides.kt").readText()
    private fun String.between(a: String, b: String): String {
        assertTrue("the anchor is gone: $a", contains(a))
        return substringAfter(a).substringBefore(b)
    }

    @Test
    fun `a link that starts to stream gets a video loop unless the projection is stopped by the rider's exit`() {
        assertTrue(LiveSides.videoWanted(projectionPaused = false))
        assertFalse(LiveSides.videoWanted(projectionPaused = true))
        assertFalse("nor while the dash shows its analog screen with the video held", LiveSides.videoWanted(projectionPaused = false, analogHeld = true))
        val start = sides.between("override fun startVideo() {", "override fun stopVideo()")
        val order = listOf("session.startStreaming()", "if (!videoWanted(session.projectionPaused, analogHold.holding)) return loops.stop()", "loops.start { live.newLoop(it) }").map { start.indexOf(it) }
        assertTrue("the session streams (its watches and its cards go on), then the question, then the loop: $order", order.all { it >= 0 } && order == order.sorted())
    }

    @Test
    fun `the end of the pause starts a loop only with a compositor and the dash streaming`() {
        assertTrue(LiveSides.videoRestarts(paused = false, started = true, state = DashState.STREAMING))
        assertFalse("still stopped", LiveSides.videoRestarts(paused = true, started = true, state = DashState.STREAMING))
        assertFalse("no compositor", LiveSides.videoRestarts(paused = false, started = false, state = DashState.STREAMING))
        assertFalse("the dash is analog", LiveSides.videoRestarts(paused = false, started = true, state = DashState.STREAMING, analogHeld = true))
        for (state in DashState.entries - DashState.STREAMING) {
            assertFalse("${state.name}: the next link starts its own loop", LiveSides.videoRestarts(paused = false, started = true, state = state))
        }
    }

    @Test
    fun `the exit stops the loop, which lets the encoder go, and the new guidance starts a new one, a new stream`() {
        val paused = sides.between("private fun projectionPaused(paused: Boolean) {", "\n    }\n")
        assertTrue(paused, paused.indexOf("loops.stop()") in 0 until paused.indexOf("} else if (videoRestarts(paused, started, session.state.value, analogHold.holding)) {"))
        val again = paused.substringAfter("} else if (videoRestarts(")
        assertTrue(again, "loops.start { live.newLoop(it) }" in again)
        assertTrue("a rider who leaves again while the encoder is built gets no loop", again.indexOf("if (session.projectionPaused || analogHold.holding) return@launch") in 0 until again.indexOf("loops.start {"))
        assertTrue(again, again.indexOf("if (session.projectionPaused) loops.stop()") > again.indexOf("loops.start {"))
        assertTrue("the session tells it", "session.onProjectionPaused = ::projectionPaused" in sides)
        // A stopped loop releases its encoder, and a started one builds a fresh encoder and a fresh output that lets nothing through before a keyframe.
        val loop = File("src/main/java/com/reau/app/stream/VideoLoop.kt").readText()
        val stop = loop.between("fun stop() {", "\n    }\n")
        assertTrue(stop, "val stopping = encoder" in stop && "encoder = null" in stop)
        assertTrue("A stream always opens with a keyframe carrying SPS and PPS: [start] builds a fresh encoder and a fresh" in loop)
        assertEquals("the slot stops what it holds", 1, Regex("""private val loops = LoopSlot<VideoLoop> \{ it\.stop\(\) \}""").findAll(sides).count())
    }

    @Test
    fun `the slot never keeps two loops through a stop and a start`() {
        val stopped = mutableListOf<String>()
        val slot = LoopSlot<String> { stopped += it }
        slot.start { "first" }
        slot.stop() // the rider's exit
        assertEquals(listOf("first"), stopped)
        assertEquals(null, slot.loop)
        slot.start { "second" } // the new guidance
        assertEquals("second", slot.loop)
        assertEquals("nothing else was stopped", listOf("first"), stopped)
    }
}
