package com.reau.app.stream

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The quick keyframe when Android Auto's video focus comes back ([FocusReturnKeyframe], a debug build's tool): asked of the encoder 400 ms after the focus, never two within 5 s, not
 * while the dash is analog, and the line of the log says the time from the focus to the first keyframe that went to the dash. The clock and the wait are the test's.
 */
class FocusReturnKeyframeTest {
    private var now = 0L
    private val waiting = mutableListOf<Pair<Long, () -> Unit>>()
    private var asked = 0
    private var loopRuns = true
    private var analog = false
    private val lines = mutableListOf<String>()

    private val tool = FocusReturnKeyframe(
        after = { delayMs, action -> waiting += (now + delayMs) to action },
        ask = { asked++.let { loopRuns } },
        held = { analog },
        nowMs = { now },
        log = { lines += it },
    )

    /** Moves the clock to [to], running what was waiting for a time on the way, in order. */
    private fun advance(to: Long) {
        while (true) {
            val next = waiting.filter { it.first <= to }.minByOrNull { it.first } ?: break
            waiting.remove(next)
            now = next.first
            next.second()
        }
        now = to
    }

    @Test
    fun `the keyframe is asked 400 ms after the focus came back, not before`() {
        tool.focusBack("the analog screen ended")
        advance(399)
        assertEquals(0, asked)
        advance(400)
        assertEquals(1, asked)
    }

    @Test
    fun `the first keyframe that goes out says how long after the focus it came, and once`() {
        now = 10_000
        tool.focusBack("the analog screen ended")
        advance(10_400)
        tool.keyframeOut(10_460)
        tool.keyframeOut(11_000)
        assertEquals(lines.toString(), 1, lines.size)
        assertEquals("focus back (the analog screen ended): the first keyframe to the dash 460 ms after it (asked at 400 ms)", lines.single())
    }

    @Test
    fun `the keyframe of a new stream, before the 400 ms, is the first and its time is told`() {
        tool.focusBack("the analog screen ended")
        tool.keyframeOut(120)
        assertTrue(lines.single(), lines.single().contains("the first keyframe to the dash 120 ms after it"))
        assertTrue("a keyframe in the 400 ms is within what the owner wants", 120 <= FocusReturnKeyframe.DELAY_MS)
    }

    @Test
    fun `no two quick keyframes within 5 s, and the line says why the second was not asked`() {
        tool.focusBack("a keyframe cycle")
        advance(400)
        assertEquals(1, asked)
        advance(4_900)
        tool.focusBack("Android Auto asked for the projection")
        advance(8_000)
        assertEquals("the second came 4.5 s after the first one asked: not asked", 1, asked)
        tool.keyframeOut(8_100)
        assertTrue(lines.toString(), lines.single().contains("not asked, 4 s since the last quick keyframe"))
        advance(8_000)
        tool.focusBack("a keyframe cycle")
        advance(8_400)
        assertEquals("7.6 s after the first one asked, it may ask again", 2, asked)
    }

    @Test
    fun `exactly 5 s after the last one asked is allowed`() {
        tool.focusBack("x")
        advance(400)
        advance(5_400)
        tool.focusBack("y")
        advance(5_800)
        assertEquals(2, asked)
    }

    @Test
    fun `two focus returns inside the 400 ms ask once`() {
        tool.focusBack("a")
        advance(200)
        tool.focusBack("b")
        advance(700)
        assertEquals(1, asked)
    }

    @Test
    fun `with the dash analog at the moment, nothing is asked`() {
        tool.focusBack("a")
        analog = true
        advance(400)
        assertEquals(0, asked)
        tool.keyframeOut(450)
        assertTrue(lines.single(), lines.single().contains("not asked, the dash is analog"))
    }

    @Test
    fun `forgetting cancels what waits`() {
        tool.focusBack("a")
        tool.forget()
        advance(400)
        assertEquals(0, asked)
        tool.keyframeOut(450)
        assertTrue("nothing is told for a focus that was forgotten", lines.isEmpty())
    }

    @Test
    fun `with no video loop running the line says so`() {
        loopRuns = false
        tool.focusBack("a")
        advance(400)
        tool.keyframeOut(430)
        assertTrue(lines.single(), lines.single().contains("not asked, no video loop runs"))
    }

    @Test
    fun `a keyframe with no focus return waiting says nothing`() {
        tool.keyframeOut(100)
        assertTrue(lines.isEmpty())
    }

    @Test
    fun `a release has none of it`() {
        var made = 0
        val make = { made++; FocusReturnKeyframe({ _, _ -> }, { true }, { false }, { 0L }) }
        assertNull(FocusReturnKeyframe.forBuild(debugBuild = false, make = make))
        assertEquals("nothing is even made in a release", 0, made)
        assertNotNull(FocusReturnKeyframe.forBuild(debugBuild = true, make = make))
    }
}
