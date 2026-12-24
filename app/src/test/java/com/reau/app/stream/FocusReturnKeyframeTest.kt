package com.reau.app.stream

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The quick keyframe when Android Auto's video focus comes back ([FocusReturnKeyframe], in every build): asked of the encoder 400 ms after the focus, never two within 5 s, not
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
    fun `it is made in every build, with nothing that asks for the kind of build`() {
        // 01/12/2026: validated with the analog screen on the rides of 29 and 30/11.
        val source = java.io.File("src/main/java/com/reau/app/stream/FocusReturnKeyframe.kt").readText()
        assertTrue("forBuild" !in source && "BuildConfig" !in source)
    }

    @Test
    fun `the transition begins at once when the focus comes back, 400 ms before the keyframe, and not when no keyframe is going to be asked`() {
        val early = mutableListOf<Long>()
        val withEarly = FocusReturnKeyframe(
            after = { delayMs, action -> waiting += (now + delayMs) to action },
            ask = { asked++.let { loopRuns } },
            nowMs = { now },
            early = { early += now },
            log = { lines += it },
        )
        now = 1_000
        withEarly.focusBack("the analog screen ended")
        assertEquals("focusBack does not run it itself: it is the caller's thread, and it only arranges", emptyList<Long>(), early)
        advance(1_000)
        assertEquals("at the moment of the focus, with no wait, before the keyframe's", listOf(1_000L), early)
        assertEquals(0, asked)
        advance(1_400)
        assertEquals(1, asked)
        now = 2_000
        withEarly.focusBack("the phone went back to the projection")
        advance(2_000)
        assertEquals("inside the 5 s gap no keyframe is asked, so the transition does not begin either", listOf(1_000L), early)
    }

    @Test
    fun `the transition is always before the keyframe, and the keyframe is 400 ms from the focus even when the transition took its time`() {
        val events = mutableListOf<String>()
        val ordered = FocusReturnKeyframe(
            after = { delayMs, action -> waiting += (now + delayMs) to action },
            ask = { events += "ask at $now"; true },
            nowMs = { now },
            early = { events += "early at $now"; now += 100 },
            log = { lines += it },
        )
        ordered.focusBack("x")
        advance(399)
        assertEquals(listOf("early at 0"), events)
        advance(400)
        assertEquals(listOf("early at 0", "ask at 400"), events)
    }

    @Test
    fun `a transition that takes longer than the 400 ms does not make the keyframe wait another 400 ms`() {
        val events = mutableListOf<String>()
        val slow = FocusReturnKeyframe(
            after = { delayMs, action -> waiting += (now + delayMs) to action },
            ask = { events += "ask at $now"; true },
            nowMs = { now },
            early = { events += "early at $now"; now += 700 },
            log = { lines += it },
        )
        slow.focusBack("x")
        advance(10_000)
        assertEquals("the keyframe comes as soon as the transition is out, never before it", listOf("early at 0", "ask at 700"), events)
    }

    @Test
    fun `focusBack returns while the transition is blocked, the keyframe waits for it, and then both go in order`() {
        // Real threads: the transition takes the video loop's lock in the app, which a stuck send can hold; Android Auto's control thread must not stop with it.
        val pool = java.util.concurrent.Executors.newCachedThreadPool { Thread(it).also { t -> t.isDaemon = true } }
        val release = java.util.concurrent.CountDownLatch(1)
        try {
            val events = java.util.Collections.synchronizedList(mutableListOf<String>())
            val entered = java.util.concurrent.CountDownLatch(1)
            val started = System.nanoTime()
            val real = FocusReturnKeyframe(
                after = { delayMs, action -> pool.execute { if (delayMs > 0) Thread.sleep(delayMs); action() } },
                ask = { events += "ask"; true },
                nowMs = { (System.nanoTime() - started) / 1_000_000 },
                early = { events += "early begins"; entered.countDown(); release.await(); events += "early ends" },
                log = { },
            )
            val caller = Thread { real.focusBack("x") }.also { it.isDaemon = true; it.start() }
            caller.join(2_000)
            assertTrue("the caller's thread came back with the transition still blocked", !caller.isAlive)
            assertTrue("the transition began on another thread", entered.await(2, java.util.concurrent.TimeUnit.SECONDS))
            Thread.sleep(FocusReturnKeyframe.DELAY_MS + 300)
            assertEquals("the keyframe is not asked while the transition has not ended", listOf("early begins"), events.toList())
            release.countDown()
            val limit = System.nanoTime() + 3_000_000_000L
            while (events.size < 3 && System.nanoTime() < limit) Thread.sleep(10)
            assertEquals(listOf("early begins", "early ends", "ask"), events.toList())
        } finally {
            release.countDown()
            pool.shutdownNow()
        }
    }

    @Test
    fun `a transition that fails to begin does not stop the keyframe from being arranged`() {
        val failing = FocusReturnKeyframe(
            after = { delayMs, action -> waiting += (now + delayMs) to action },
            ask = { asked++.let { loopRuns } },
            nowMs = { now },
            early = { error("no loop") },
            log = { lines += it },
        )
        failing.focusBack("x")
        advance(400)
        assertEquals(1, asked)
    }

    @Test
    fun `a focus that was forgotten before the transition ran begins no transition and asks for no keyframe`() {
        val early = mutableListOf<Long>()
        val withEarly = FocusReturnKeyframe(
            after = { delayMs, action -> waiting += (now + delayMs) to action },
            ask = { asked++.let { loopRuns } },
            nowMs = { now },
            early = { early += now },
            log = { lines += it },
        )
        withEarly.focusBack("x")
        withEarly.forget()
        advance(10_000)
        assertEquals("the transition of a forgotten focus does not begin in a new loop", emptyList<Long>(), early)
        assertEquals(0, asked)
    }

    @Test
    fun `a newer focus before the first one's transition ran, only the newer one's transition and keyframe go`() {
        val early = mutableListOf<String>()
        val twice = FocusReturnKeyframe(
            after = { delayMs, action -> waiting += (now + delayMs) to action },
            ask = { asked++.let { loopRuns } },
            nowMs = { now },
            early = { early += "early at $now" },
            log = { lines += it },
        )
        twice.focusBack("first")
        now = 100
        twice.focusBack("second")
        advance(10_000)
        assertEquals("only the newer focus begins its transition", listOf("early at 100"), early)
        assertEquals(1, asked)
    }
}
