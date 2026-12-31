package com.reau.app.video

import com.reau.app.dash.DashTrial
import com.reau.app.dash.DashTrials
import com.reau.app.dash.NoTimeTrial
import com.reau.app.stream.DashLogic
import com.reau.app.stream.InputBurst
import com.reau.app.stream.VideoLoop
import com.reau.app.stream.VideoTrials
import java.io.File
import java.util.Random
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [DashTrial.CLOSING_PICTURE]: the first repeat of a stopped screen at the next tick, and never above the pace. The times are those of [Clock], the compositor's scheduling (tick, burst,
 * redraw) played on a virtual clock with the real [ClosingRepeat], [CompositorRules] and [CompositorMath]; that the compositor does schedule so is read from its source.
 */
class ClosingRepeatTest {
    @After
    fun off() = DashTrials.apply(emptySet(), NoTimeTrial.AS_NOW, debugBuild = true)

    /** [atMs]: when it was out; [startMs]: when its draw began; [clockMs]: what the video clock moved on by for it; [activeMs]: the tick of the pace in force. */
    private class Frame(val atMs: Long, val startMs: Long, val clockMs: Long, val repeat: Boolean, val early: Boolean, val activeMs: Long)

    private enum class Task { TICK, BURST, RING }

    private class Clock(private val on: Boolean, fps: Int, private val burstGapMs: Long, private val floorMs: Long = InputBurst.gapMs(6), private val compose: () -> Long = { 0L }) {
        private var pace = paceOf(fps)
        private val closing = ClosingRepeat()
        private val due = HashMap<Task, Long>()
        val frames = ArrayList<Frame>()
        private var now = START
        private var newImage = false
        private var since = pace.idleMs
        private var span = 0L
        private var nextTickAt = 0L
        private var lastFrameAt = 0L

        init {
            due[Task.TICK] = START
        }

        private fun redrawGap() = maxOf(CompositorMath.RING_REDRAW_GAP_MS, floorMs)

        private fun paceOf(fps: Int) = DashLogic.frameIntervalsMsForFps(fps).let { DashCompositor.Pace(it.first, it.second) }

        /** The pace changes at [atMs], as the video loop tells the compositor. */
        fun paceAt(atMs: Long, fps: Int) {
            runUntil(atMs)
            pace = paceOf(fps)
        }

        /** A picture of Android Auto arrives at [atMs], the rider's input fresh or not. */
        fun picture(atMs: Long, fresh: Boolean = true) {
            runUntil(atMs)
            newImage = true
            if (!fresh) return
            val wait = CompositorMath.burstWaitMs(newImage, lastFrameAt, now, burstGapMs) ?: return
            if (Task.BURST !in due && Task.RING !in due) due[Task.BURST] = now + wait
        }

        /** The info ring changes at [atMs]. */
        fun ring(atMs: Long) {
            runUntil(atMs)
            if (Task.BURST !in due && Task.RING !in due) due[Task.RING] = now + CompositorMath.redrawWaitMs(lastFrameAt, now, redrawGap())
        }

        fun runUntil(atMs: Long) {
            while (true) {
                val next = due.entries.minWith(compareBy<Map.Entry<Task, Long>> { it.value }.thenBy { it.key.ordinal })
                if (next.value > atMs) break
                now = maxOf(now, next.value)
                due.remove(next.key)
                run(next.key)
            }
            now = maxOf(now, atMs)
        }

        private fun run(task: Task) {
            when (task) {
                Task.TICK -> tick()
                Task.BURST -> if (newImage && !waitedForGap(task, burstGapMs)) drawOffTick(repeat = false)
                Task.RING -> if (!waitedForGap(task, redrawGap())) drawOffTick(repeat = !newImage)
            }
        }

        private fun waitedForGap(task: Task, gap: Long): Boolean {
            val wait = CompositorMath.redrawWaitMs(lastFrameAt, now, maxOf(gap, closing.floorMs(pace)))
            if (wait <= 0L) return false
            due[task] = now + wait
            return true
        }

        private fun tick() {
            since += span
            if (!newImage && closing.due(on, pace)) return closeTick()
            val action = CompositorRules.tickAction(newImage, false, since, pace)
            if (action != TickAction.WAIT) emit(repeat = action == TickAction.REPEAT)
            span = pace.activeMs
            nextTickAt = CompositorRules.nextTickAt(nextTickAt, span, now)
            due[Task.TICK] = nextTickAt
        }

        private fun closeTick() {
            val left = CompositorMath.redrawWaitMs(lastFrameAt, now, pace.activeMs)
            if (left > 0L) {
                nextTickAt = now + left
                span = left
            } else {
                val start = now
                emit(repeat = true, early = true)
                closing.sentEarly()
                nextTickAt = lastFrameAt + pace.activeMs
                span = nextTickAt - start
            }
            due[Task.TICK] = nextTickAt
        }

        private fun drawOffTick(repeat: Boolean) {
            due.remove(Task.TICK)
            since = now - lastFrameAt
            emit(repeat)
            span = pace.activeMs
            nextTickAt = now + span
            due[Task.TICK] = nextTickAt
        }

        private fun emit(repeat: Boolean, early: Boolean = false) {
            val start = now
            now += compose()
            frames += Frame(now, start, since, repeat, early, pace.activeMs)
            lastFrameAt = now
            since = 0L
            newImage = false
            closing.frameOut(newPicture = !repeat)
            due.remove(Task.BURST)
            due.remove(Task.RING)
        }

        /** The times of the frames from the first one of a new picture on, counted from it. */
        fun afterPicture(): List<Long> {
            val first = frames.indexOfFirst { !it.repeat }
            return frames.drop(first).map { it.atMs - frames[first].atMs }
        }
    }

    private fun stopped(on: Boolean, fps: Int, composeMs: Long = 0L): Clock = Clock(on, fps, burstGapMs = 0L, compose = { composeMs }).also {
        it.picture(START + 1_000, fresh = false)
        it.runUntil(START + 2_600)
    }

    @Test
    fun `a stopped screen has its first repeat a tick after the picture and the next ones at the idle interval`() {
        assertEquals(listOf(0L, 167, 501, 835), stopped(on = true, fps = 6).afterPicture().take(4))
        assertEquals(listOf(0L, 250, 750, 1_250), stopped(on = true, fps = 4).afterPicture().take(4))
        // A frame that takes 12 ms to draw: the tick is counted from before it, so the repeat waits a whole interval from when that frame was out.
        assertEquals(listOf(0L, 179), stopped(on = true, fps = 6, composeMs = 12).afterPicture().take(2))
    }

    @Test
    fun `the video clock counts the wait and the draw at the early repeat and at the frame after it`() {
        val frames = stopped(on = true, fps = 6, composeMs = 12).frames
        val at = frames.indexOfFirst { it.early }
        for (i in at..at + 1) assertEquals("frame $i", frames[i].startMs - frames[i - 1].startMs, frames[i].clockMs)
        assertEquals(179L, frames[at].clockMs)
        assertEquals("a whole tick after it is out", frames[at].atMs + 167, frames[at + 1].startMs - 167)
    }

    @Test
    fun `off, the times are those of always`() {
        assertEquals(listOf(0L, 334, 668, 1_002), stopped(on = false, fps = 6).afterPicture().take(4))
        assertEquals(listOf(0L, 500, 1_000), stopped(on = false, fps = 4).afterPicture().take(3))
    }

    @Test
    fun `one early repeat for each stop of the screen`() {
        val clock = Clock(on = true, fps = 6, burstGapMs = 0L)
        for (second in 1..5) clock.picture(START + second * 2_000L, fresh = false)
        clock.runUntil(START + 12_000)
        assertEquals(5, clock.frames.count { it.early })
    }

    @Test
    fun `with the map moving at the pace there is no early repeat`() {
        val clock = Clock(on = true, fps = 6, burstGapMs = 0L)
        for (i in 0 until 100) clock.picture(START + 1_000 + i * 100L, fresh = false)
        clock.runUntil(START + 10_900)
        assertEquals(0, clock.frames.count { it.early })
    }

    @Test
    fun `a touch or a redraw right after the early repeat waits for the tick`() {
        for (fps in listOf(4, 6)) {
            val active = DashLogic.frameIntervalsMsForFps(fps).first
            val early = stopped(on = true, fps = fps).frames.first { it.early }.atMs
            for (after in 1 until active) {
                // The burst's gap is the one of the app's full pace, 167 ms, whatever the profile.
                val touched = Clock(on = true, fps = fps, burstGapMs = InputBurst.gapMs(6))
                touched.picture(START + 1_000, fresh = false)
                touched.picture(early + after)
                touched.runUntil(early + 1_000)
                val ringed = Clock(on = true, fps = fps, burstGapMs = 0L)
                ringed.picture(START + 1_000, fresh = false)
                ringed.ring(early + after)
                ringed.runUntil(early + 1_000)
                for (clock in listOf(touched, ringed)) {
                    val at = clock.frames.indexOfFirst { it.early }
                    assertEquals("$fps fps, +$after", early, clock.frames[at].atMs)
                    assertEquals("$fps fps, +$after", early + active, clock.frames[at + 1].atMs)
                }
            }
        }
    }

    /** Pictures, touches and redraws at random times; [paces] takes one after the other through the ride. */
    private fun ride(seed: Long, fps: Int, compose: (Random) -> Long = { 0L }, paces: List<Int> = emptyList()): Clock {
        val random = Random(seed)
        // The burst's gap and the redraw's floor are the ones of the app's full pace, 167 ms, whatever the profile.
        val clock = Clock(on = true, fps = fps, burstGapMs = InputBurst.gapMs(6)) { compose(random) }
        var at = START
        repeat(EVENTS) { event ->
            at += 1 + random.nextInt(if (random.nextBoolean()) 200 else 1_200)
            if (paces.isNotEmpty() && event % (EVENTS / paces.size) == 0) clock.paceAt(at, paces[event / (EVENTS / paces.size)])
            if (random.nextInt(5) == 0) clock.ring(at) else clock.picture(at, fresh = random.nextBoolean())
        }
        clock.runUntil(at + 3_000)
        return clock
    }

    private fun mostInASecond(frames: List<Frame>, windowMs: Long = 1_000) = frames.indices.maxOf { i -> frames.drop(i).takeWhile { it.atMs - frames[i].atMs < windowMs }.size }

    /** The early repeat is a tick of the pace from the frame before it, and the one after it a tick from the early repeat. */
    private fun assertATickAround(label: String, frames: List<Frame>) {
        assertTrue("$label: there are early repeats", frames.any { it.early })
        for (i in 1 until frames.size) {
            if (!frames[i].early && !frames[i - 1].early) continue
            val gap = frames[i].atMs - frames[i - 1].atMs
            // A tick already set when the pace changes goes at the old one ([DashCompositor.setPace] counts from the next tick), so the frame after the early repeat is held to the shorter of the two.
            val least = if (frames[i].early) frames[i].activeMs else minOf(frames[i - 1].activeMs, frames[i].activeMs)
            assertTrue("$label, frame $i: $gap ms", gap >= least)
        }
    }

    @Test
    fun `no second holds more than 6 pictures, and the early repeat has a whole tick on each side`() {
        for (fps in listOf(4, 6)) {
            for (seed in 0L until SEEDS) {
                val frames = ride(seed, fps).frames
                assertATickAround("seed $seed, $fps fps", frames)
                assertTrue("seed $seed, $fps fps: ${mostInASecond(frames)}", mostInASecond(frames) <= 6)
                val least = frames.zipWithNext { a, b -> b.atMs - a.atMs }.min()
                assertTrue("seed $seed, $fps fps: $least ms", least >= InputBurst.gapMs(6))
            }
        }
    }

    @Test
    fun `the pace going from 6 to 4 and back keeps every second at 6 pictures at the most`() {
        for (seed in 0L until SEEDS) {
            val frames = ride(seed, fps = 6, paces = listOf(6, 4, 6)).frames
            assertEquals("seed $seed", setOf(167L, 250L), frames.filter { it.early }.map { it.activeMs }.toSet())
            assertATickAround("seed $seed", frames)
            assertTrue("seed $seed: ${mostInASecond(frames)}", mostInASecond(frames) <= 6)
        }
    }

    @Test
    fun `with frames that take uneven times to draw, the early repeat is still a tick from its neighbours and no second passes 6`() {
        for (fps in listOf(4, 6)) {
            for (seed in 0L until SEEDS) {
                val frames = ride(seed, fps, compose = { it.nextInt(30).toLong() }).frames
                assertATickAround("seed $seed, $fps fps", frames)
                // The window of 6 in a second, the frames' own draw time (under 30 ms) given back.
                assertTrue("seed $seed", mostInASecond(frames, windowMs = 1_000 - 30) <= 6)
            }
        }
    }

    @Test
    fun `a pace whose repeat is every tick has nothing to bring forward`() {
        val closing = ClosingRepeat().apply { frameOut(newPicture = true) }
        assertFalse(closing.due(true, DashCompositor.Pace(334, 334)))
        assertTrue(closing.due(true, DashCompositor.Pace(167, 334)))
        assertFalse(closing.due(false, DashCompositor.Pace(167, 334)))
    }

    @Test
    fun `the whole tick is asked of the one frame after the early repeat, not of the later ones`() {
        val pace = DashCompositor.Pace(167, 334)
        val closing = ClosingRepeat().apply { sentEarly() }
        assertEquals(167L, closing.floorMs(pace))
        closing.frameOut(newPicture = false)
        assertEquals(0L, closing.floorMs(pace))
    }

    @Test
    fun `off as it comes, in the Dev build alone`() {
        assertFalse(DashTrial.CLOSING_PICTURE.standard)
        assertFalse(VideoTrials.now().closingPicture)
        DashTrials.apply(setOf(DashTrial.CLOSING_PICTURE), NoTimeTrial.AS_NOW, debugBuild = false)
        assertFalse(VideoTrials.now().closingPicture)
        DashTrials.apply(setOf(DashTrial.CLOSING_PICTURE), NoTimeTrial.AS_NOW, debugBuild = true)
        assertTrue(VideoTrials.now().closingPicture)
    }

    @Test
    fun `only with Android Auto's picture, the trial on and no pace lowered by the heat`() {
        val on = VideoTrials(closingPicture = true)
        val settings = VideoLoop.Settings(ceilingFps = 6, lightScreenFps = 6)
        fun allowed(s: VideoLoop.Settings = settings, trials: VideoTrials = on, start: Int = 0, now: Int = 0) = VideoLoop.closingPictureNow(s, trials, start, now)
        assertTrue(allowed())
        assertTrue("unknown heat counts as cool", allowed(start = VideoLoop.THERMAL_UNKNOWN, now = VideoLoop.THERMAL_UNKNOWN))
        assertTrue("light heat takes nothing off", allowed(start = 1, now = 1))
        assertFalse(allowed(trials = VideoTrials()))
        assertFalse("the wallpaper", allowed(settings.withoutAndroidAuto()))
        assertFalse("hot at the start: the pace stays lowered", allowed(start = 2, now = 0))
        assertFalse("hot now", allowed(now = 2))
        assertFalse("the light screens' pace lowered", allowed(VideoLoop.Settings(ceilingFps = 2, lightScreenFps = 6), now = 2))
    }

    @Test
    fun `the compositor and the loop schedule as the clock of this test does`() {
        val compositor = File("src/main/java/com/reau/app/video/DashCompositor.kt").readText()
        for (line in listOf(
            "if (!newImage && fpsTestRate == 0 && closing.due(closingPicture, pace)) return closeTick()",
            "val left = CompositorMath.redrawWaitMs(lastFrameAtMs, now, pace.activeMs)",
            "        if (left > 0L) {\n            nextTickAtMs = now + left\n            tickSpanMs = left\n",
            "            emitFrame(repeat = true)\n            closing.sentEarly()\n            closings.incrementAndGet()\n",
            "            nextTickAtMs = lastFrameAtMs + pace.activeMs\n            tickSpanMs = nextTickAtMs - now\n",
            "closing.frameOut(newPicture = !repeat && testRate == 0)",
            "gl.detachOutput()\n        closing.frameOut(newPicture = false)",
            "CompositorMath.redrawWaitMs(lastFrameAtMs, SystemClock.uptimeMillis(), maxOf(gapMs, closing.floorMs(pace)))",
            "if (waitedForGap(this, maxOf(CompositorMath.RING_REDRAW_GAP_MS, frameGapFloorMs))) return",
            "if (waitedForGap(this, burstGapMs)) return",
            "wakeups.getAndSet(0), closings.getAndSet(0),",
        )) assertTrue(line, line in compositor)
        val loop = File("src/main/java/com/reau/app/stream/VideoLoop.kt").readText()
        val told = "compositor.closingPicture = closingPictureNow(settings, trials, startThermal, status)"
        assertEquals("at the start and at every poll", 2, loop.split(told).size - 1)
        assertTrue("        startThermal = it\n" in loop && "val status = thermalAtStart()" in loop)
    }

    private companion object {
        const val START = 10_000L
        const val EVENTS = 300
        const val SEEDS = 40L
    }
}
