package com.reau.app.stream

import com.reau.app.stream.StreamGovernor.Action
import com.reau.app.video.DashCompositor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Random

/**
 * The pace's keyframe every second, on the clock of what is sent: frames every tick, each out of the encoder [Sim.encodeMs] later, the loop's poll every 251 ms (its 250 and its own work), and an encoder that
 * answers a request at its next frame, as the phone's does (rides of 01/01/2027: one every 1250 or 1500 ms at 4 fps, the poll's clock alone). [Sim.timed] is the loop with [StreamGovernor.askInMs] and
 * [StreamGovernor.onClock], without it the poll's clock only, as before.
 */
class KeyframeClockTest {
    private class Sim(
        val g: StreamGovernor, val light: Boolean, val timed: Boolean, val encodeMs: Long,
        val answers: Boolean = true, val ownEveryFrames: Int = 0, val moving: Boolean = true, seed: Long = 1,
        /** The test card's pace, for the rates no profile of the Original has. */
        val card: Int? = null,
        /** Its count of frames goes on over a keyframe that was asked for. */
        val keepsCount: Boolean = false,
        /** When a moving picture stops. */
        val stillFromMs: Long = Long.MAX_VALUE,
    ) {
        private val random = Random(seed)
        private var wanted = true
        private var sinceKey = 0
        private var index = 0

        /** The keyframes after the first 10 s: the frame's number in the stream and when it was sent. */
        val keys = ArrayList<Pair<Int, Long>>()
        val asks = ArrayList<Pair<Long, String>>()

        private fun movingAt(now: Long) = moving && now < stillFromMs

        private fun obey(now: Long, actions: List<Action>) {
            actions.filterIsInstance<Action.RequestSync>().forEach {
                wanted = true
                if (now > WARM_MS) asks += now to it.reason
            }
        }

        fun run(seconds: Int): Sim {
            obey(0, g.start(0))
            var frameAt = 40L + random.nextInt(100)
            var pollAt = 251L
            var clockAt = Long.MAX_VALUE
            val out = ArrayDeque<Triple<Long, Boolean, Int>>() // when it comes out, whether it is a keyframe, its number
            var frames = 0
            var keyframes = 0
            var now = 0L
            while (now < seconds * 1_000L) {
                now++
                if (now >= frameAt) {
                    val own = ownEveryFrames > 0 && if (keepsCount) index % ownEveryFrames == 0 else sinceKey + 1 >= ownEveryFrames
                    val key = own || (wanted && answers) || index == 0
                    if (key) {
                        wanted = false
                        sinceKey = 0
                        if (now > WARM_MS) keys += index to now
                    } else {
                        sinceKey++
                    }
                    out.addLast(Triple(now + encodeMs, key, index++))
                    val (activeMs, idleMs) = DashLogic.frameIntervalsMsForFps(g.fps)
                    frameAt += (if (movingAt(now)) activeMs else idleMs) + random.nextInt(5) - 2
                }
                while (out.isNotEmpty() && now >= out.first().first) {
                    frames++
                    if (out.removeFirst().second) {
                        keyframes++
                        if (timed) clockAt = g.askInMs()?.let { now + it } ?: Long.MAX_VALUE
                    }
                }
                if (now >= clockAt) {
                    clockAt = Long.MAX_VALUE
                    obey(now, g.onClock(now))
                }
                if (now >= pollAt) {
                    pollAt += 251
                    obey(
                        now,
                        g.onPoll(
                            StreamGovernor.Poll(
                                now, DashCompositor.Stats(frames, if (movingAt(now)) maxOf(frames, 1) else 0, 0, 0L), framesOut = frames, bytesOut = 1_000L * frames, keyframes = keyframes,
                                lateFrames = 0, encodeNs = 0, dashAcks = 0, firstFrameConfirmed = true, lightScreen = light, fpsTest = card, fpsTestAsked = card,
                            ),
                        ),
                    )
                    frames = 0
                    keyframes = 0
                }
            }
            return this
        }

        fun framesBetween() = keys.zipWithNext { a, b -> b.first - a.first }

        /** The time between two keyframes, in whole frames of the pace (the ticks' jitter taken out). */
        fun gapsMs(): List<Long> = framesBetween().map { it * DashLogic.frameIntervalsMsForFps(g.fps).first }
    }

    /** The Original map's stream (encoder built for 4, up to 6 on the menu: its keyframes are the clock's). */
    private fun original() = StreamGovernor(4, keyframeSec = 1, lightScreenFps = 6)

    /** That stream at [fps]: 4 as the map, 6 as the menu, the others as the test card forces them. */
    private fun sim(fps: Int, timed: Boolean, encodeMs: Long = 20, seed: Long = 1, moving: Boolean = true, answers: Boolean = true, own: Int = 0, keepsCount: Boolean = false) =
        Sim(
            original(), light = fps == 6, timed = timed, encodeMs = encodeMs, answers = answers, ownEveryFrames = own, moving = moving, seed = seed,
            card = fps.takeIf { it != 4 && it != 6 }, keepsCount = keepsCount,
        ).run(60)

    private fun gaps(fps: Int, timed: Boolean, encodeMs: Long): List<Long> = (1L..SEEDS).flatMap { seed ->
        val sim = sim(fps, timed, encodeMs, seed)
        assertEquals("$fps fps: the pace", fps, sim.g.fps)
        if (fps > 1) assertTrue("$fps fps, timed=$timed: two keyframes in a row", sim.framesBetween().all { it >= 2 })
        sim.gapsMs()
    }

    private fun share(gaps: List<Long>) = gaps.groupingBy { it }.eachCount().toSortedMap().mapValues { it.value * 100 / gaps.size }

    @Test
    fun `at every pace the keyframe comes at the second, where the poll's clock alone was a poll or two past it`() {
        val expected = mapOf(2 to 1_000L, 3 to 999L, 4 to 1_000L, 5 to 1_000L, 6 to 1_002L)
        for ((fps, second) in expected) {
            for (encodeMs in listOf(5L, 20L, 40L, 90L)) {
                val before = gaps(fps, timed = false, encodeMs)
                val after = gaps(fps, timed = true, encodeMs)
                println("$fps fps, encoder $encodeMs ms: before ${share(before)} after ${share(after)} (ms to %)")
                assertTrue("$fps fps, $encodeMs ms: ${share(after)}", after.count { it == second } >= after.size * 99 / 100)
                assertTrue("$fps fps, $encodeMs ms: before it was past the second, ${share(before)}", before.count { it > second } >= before.size * 9 / 10)
            }
        }
    }

    @Test
    fun `at 1 fps no keyframe follows another, as before`() {
        val after = sim(1, timed = true)
        assertEquals(listOf(2), after.framesBetween().distinct())
        assertNull(DashLogic.keyframeAskDelayMs(1_000, 1_000))
    }

    @Test
    fun `the delay is a quarter of a frame past the frame before the wanted one`() {
        assertEquals(812L, DashLogic.keyframeAskDelayMs(1_000, 250))
        assertEquals(876L, DashLogic.keyframeAskDelayMs(1_000, 167))
        assertEquals(625L, DashLogic.keyframeAskDelayMs(1_000, 500))
        assertEquals(1_812L, DashLogic.keyframeAskDelayMs(2_000, 250))
    }

    @Test
    fun `an encoder that answers no request is asked once an interval and no more`() {
        val sim = sim(4, timed = true, answers = false)
        val between = sim.asks.zipWithNext { a, b -> b.first - a.first }
        assertTrue("$between", between.size > 30 && between.all { it >= 1_000 })
    }

    @Test
    fun `an encoder that makes its own keyframes too gets no more than about one a second, and no more of them in a row`() {
        for (keepsCount in listOf(false, true)) {
            for (own in listOf(4, 6, 8)) {
                for (seed in 1L..SEEDS) {
                    val before = sim(4, timed = false, seed = seed, own = own, keepsCount = keepsCount)
                    val after = sim(4, timed = true, seed = seed, own = own, keepsCount = keepsCount)
                    val what = "own every $own, count kept $keepsCount, seed $seed: ${before.keys.size} before, ${after.keys.size} after, ${after.framesBetween()}"
                    // A count that goes on over the requests (no encoder seen does it) has its own keyframe next to an asked one now and then, with the poll's clock alone too.
                    assertTrue(what, after.framesBetween().count { it < 2 } <= before.framesBetween().count { it < 2 })
                    assertTrue(what, after.keys.size <= maxOf(before.keys.size, SECONDS_MEASURED) * 11 / 10)
                }
            }
        }
    }

    @Test
    fun `at the encoder's own pace and on a still picture the clock asks nothing`() {
        val full = Sim(StreamGovernor(6, keyframeSec = 1, lightScreenFps = 6), light = false, timed = true, encodeMs = 20, ownEveryFrames = 6).run(60)
        assertEquals(emptyList<Pair<Long, String>>(), full.asks)
        assertEquals(listOf(6), full.framesBetween().distinct())
        for (fps in listOf(4, 6)) {
            val polls = sim(fps, timed = false, moving = false)
            val clock = sim(fps, timed = true, moving = false)
            assertEquals("$fps fps still", polls.asks, clock.asks)
        }
    }

    @Test
    fun `once the picture stops the clock asks nothing, only the still picture's rule`() {
        for (seed in 1L..SEEDS) {
            val sim = Sim(original(), light = false, timed = true, encodeMs = 20, seed = seed, stillFromMs = 20_000).run(60)
            val still = sim.asks.filter { it.first > 25_000 }
            assertTrue("seed $seed: $still", still.isNotEmpty() && still.all { it.second == "idle" })
        }
    }

    @Test
    fun `with a request already on its way the clock asks nothing`() {
        val g = original()
        g.start(0)
        fun poll(now: Long) = g.onPoll(
            StreamGovernor.Poll(
                now, DashCompositor.Stats(1, 1, 0, 0L), framesOut = 1, bytesOut = 1_000, keyframes = 1, lateFrames = 0, encodeNs = 0, dashAcks = 0, firstFrameConfirmed = true,
            ),
        )
        poll(250)
        poll(500)
        assertEquals(listOf<Action>(Action.RequestSync("pace")), g.onClock(600))
        assertEquals(emptyList<Action>(), g.onClock(700))
        poll(750)
        g.syncRequested("stream restart", 800)
        assertEquals(emptyList<Action>(), g.onClock(900))
    }

    @Test
    fun `the loop times the next request from each keyframe that starts to go out, one at a time`() {
        val loop = File("src/main/java/com/reau/app/stream/VideoLoop.kt").readText()
        val timing = loop.substringAfter("fun keyframeStarting(g: StreamGovernor)").substringBefore("/** A keyframe of [bytes]")
        assertTrue("onKeyframeStart = { keyframeStarting(g) }" in loop)
        assertTrue("timedAsk?.cancel(false)" in timing)
        assertTrue("g.askInMs()?.let { inMs -> runCatching { poller?.schedule({ askByTheClock(g) }, inMs, TimeUnit.MILLISECONDS) }" in timing)
        assertTrue("if (governor === g) runCatching { apply(g.onClock(SystemClock.elapsedRealtime())) }" in timing)
    }

    private companion object {
        const val WARM_MS = 10_000L

        /** The seconds of a run after [WARM_MS]: as many keyframes at one a second. */
        const val SECONDS_MEASURED = 50

        /** Runs of 60 s with other phases of the ticks against the poll. */
        const val SEEDS = 8L
    }
}
