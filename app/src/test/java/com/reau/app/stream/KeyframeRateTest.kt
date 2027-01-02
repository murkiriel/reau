package com.reau.app.stream

import com.reau.app.settings.REauSettings
import com.reau.app.settings.VideoPace
import com.reau.app.stream.StreamGovernor.Action
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * R59: at the profile B pace (3 fps, under the encoder's own 6) the loop asked for a keyframe by the clock every second ON TOP of the keyframes the encoder
 * made by itself, and the stream had 1.1 to 1.3 keyframes a second (36 to 44 % of the frames at 3 fps, 67 to 76 % of the bytes) where the rider's interval is 1 s.
 * Now the request counts from the last keyframe of either kind ([DashLogic.paceAskDue]), whatever the codec does with its interval. The four codecs of the bench
 * ([Codec]) are the four ways a real one behaves; the rate is read from the keyframes that came out ([GovernorBench.keyTimesMs]) and from the window's own line.
 *
 * B3: the clock counts from the keyframe that really came out, never from a request that a keyframe came after: a keyframe of the encoder's own that comes while a request
 * is waited for is told as its answer, and the next request used to come a second after the REQUEST, that is less than a second after that keyframe. The bench gives no
 * keyframe times, so what is read here is the poll's own rule, the app's fallback: the time an answer takes (a poll or two) is part of the interval, one keyframe every
 * 1.25 to 1.5 s with a codec that answers each request. The app times the request from the keyframe that goes out and has one a second ([KeyframeClockTest]).
 */
class KeyframeRateTest {
    /**
     * The rules of the pace's keyframe request, tried at the plain case of a pace below the encoder's, B as the half of A (3 fps under the encoder's 6): the timings below are those of 6 frames at 3 fps. REau's own B
     * is 4 fps since 16/12/2026 (the golden traces of GovernadorOuroTest have that one, and the rules are the same ones).
     */
    private val config = GovernorConfig.REAL_400.copy(reducedFps = null)

    /** A stream on the bench with [codec], run to the profile B pace and held there. */
    private class Run(val bench: GovernorBench) {
        val asks = ArrayList<Pair<Long, String>>()
        val lines = ArrayList<String>()

        fun poll(scene: Scene) {
            val actions = bench.poll(scene)
            actions.filterIsInstance<Action.RequestSync>().forEach { asks += bench.nowMs to it.reason }
            actions.filterIsInstance<Action.Log>().map { it.line }.filter { it.startsWith(GovernorTrace.WINDOW_LINE) }.forEach { lines += it }
        }

        fun hold(seconds: Int, scene: Scene) = repeat(seconds * Script.POLLS_PER_SECOND) { poll(scene) }

        fun keysAfter(fromMs: Long) = bench.keyTimesMs.filter { it > fromMs }
        fun asksAfter(fromMs: Long, reason: String) = asks.count { it.first > fromMs && it.second == reason }
    }

    // 500 m from the maneuver: 40 km/h is the full tier (6 fps), 70 km/h is the reduced one (3 fps, after the tier is kept 10 s).
    private val reduced = Scene(route = Route(meters = 500, kmh = 70.0))
    private val full = Scene(route = Route(meters = 500, kmh = 40.0))

    private fun started(codec: Codec): Run = Run(GovernorBench(config.governor(), config, codec)).also { it.bench.start() }

    /** Profile B (3 fps) for [seconds] after 15 s that bring the stream to it; the keyframes and the asks of the [seconds] only. */
    private fun profileB(codec: Codec, seconds: Int = 40, phasePolls: Int = 0): Triple<Run, Long, List<Long>> {
        val run = started(codec)
        run.hold(3, full.copy(confirmed = false))
        repeat(phasePolls) { run.poll(full.copy(confirmed = false)) }
        run.hold(15, reduced)
        assertEquals("the stream is at profile B", 3, run.bench.governor.fps)
        val from = run.bench.nowMs
        run.hold(seconds, reduced)
        return Triple(run, from, run.keysAfter(from))
    }

    private fun perSecond(keys: List<Long>, seconds: Int) = keys.size.toDouble() / seconds

    private fun longestGapMs(keys: List<Long>) = keys.zipWithNext { a, b -> b - a }.maxOrNull() ?: Long.MAX_VALUE

    @Test
    fun `a codec that counts its interval in frames and does not restart the count gets one keyframe a second at 3 fps, not one and a half, at any phase`() {
        var encoderKeys = 0
        for (phase in 0 until PHASES) {
            val (run, _, keys) = profileB(Codec.COUNT_KEPT, phasePolls = phase)
            // The encoder's own, every 6 frames = 2 s at 3 fps, and the requests for the seconds between them.
            assertTrue("phase $phase: the rate is the interval's, got ${perSecond(keys, 40)}", perSecond(keys, 40) in 0.95..1.05)
            assertTrue("phase $phase: no gap above the interval, the grace and the frame that the request takes, got ${longestGapMs(keys)} ms", longestGapMs(keys) <= 1_750)
            // Known and left as it is (the owner's decision of the review): the request comes the interval and the grace after the encoder's own keyframe, and the keyframe it makes
            // comes a frame of the pace later, so that with this codec the gaps are 1.25 to 1.75 s and 0.25 to 0.75 s by turns, 1 s on average. `keygap_max=` shows it on the ride.
            // After a keyframe the encoder made by itself (no request of the pace in the 500 ms before it) the pace waits the interval and the grace, 1250 ms, to ask.
            val from = run.bench.nowMs - 40_000L
            val allKeys = run.bench.keyTimesMs.toList()
            for ((at, _) in run.asks.filter { it.first > from && it.second == "pace" }) {
                val last = allKeys.lastOrNull { it <= at } ?: continue
                val own = run.asks.none { it.second == "pace" && it.first >= last - 500 && it.first < last }
                if (own) assertTrue("phase $phase: asked at $at, ${at - last} ms after the encoder's own keyframe of $last", at - last >= 1_000 + DashLogic.OWN_KEYFRAME_GRACE_MS)
            }
            encoderKeys += run.lines.takeLast(6).sumOf { Regex("""encoder:(\d+)""").find(it)!!.groupValues[1].toInt() }
        }
        assertTrue("the encoder's own keyframes were seen as its own in some of the phases", encoderKeys > 0)
    }

    @Test
    fun `a codec that keeps the interval in time is never asked for a keyframe`() {
        val (run, from, keys) = profileB(Codec.TIMED)
        assertEquals("no pace asks", 0, run.asksAfter(from, "pace"))
        assertTrue("one a second, got ${perSecond(keys, 40)}", perSecond(keys, 40) in 0.95..1.05)
    }

    @Test
    fun `a codec that ignores the interval is asked for each keyframe, a second after the last one that came out`() {
        val (run, from, keys) = profileB(Codec.IGNORES_INTERVAL)
        // B3: the interval is counted from the keyframe that came out, so with the poll alone the time the codec takes to answer (a poll or two) is part of it: a keyframe every 1.25 to 1.5 s.
        assertTrue("one in 1.25 to 1.5 s, got ${perSecond(keys, 40)}", perSecond(keys, 40) in 0.65..0.85)
        assertTrue("every keyframe was asked for", run.asksAfter(from, "pace") in 28..33)
        assertTrue("no gap past the interval and the answer's time", longestGapMs(keys) <= 1_500)
        assertNoAskUnderAnIntervalAfterAKeyframe(run, from, "ignoring")
    }

    @Test
    fun `a codec that never gives a keyframe is asked once an interval, counted from each request, no more and no less`() {
        for (phase in 0 until PHASES) {
            val (run, from, keys) = profileB(Codec.NEVER_ANSWERS, phasePolls = phase)
            assertTrue("no keyframe came out", keys.isEmpty())
            val asks = run.asks.filter { it.first > from && it.second == "pace" }.map { it.first }
            assertTrue("phase $phase: 40 s at one a second, got ${asks.size}", asks.size in 39..40)
            assertTrue("phase $phase: each a whole interval after the one before, got ${asks.zipWithNext { a, b -> b - a }.distinct()}", asks.zipWithNext { a, b -> b - a }.all { it == 1_000L })
        }
    }

    /** B3: no request of the pace comes less than the interval (1 s) after a keyframe that had come out, whoever made it. */
    private fun assertNoAskUnderAnIntervalAfterAKeyframe(run: Run, fromMs: Long, what: String) {
        val keys = run.bench.keyTimesMs.toList()
        for ((at, _) in run.asks.filter { it.first > fromMs && it.second == "pace" }) {
            val last = keys.lastOrNull { it <= at } ?: continue
            assertTrue("$what: asked at $at, only ${at - last} ms after the keyframe of $last", at - last >= 1_000)
        }
    }

    @Test
    fun `the lines of a codec that ignores the interval say, with the poll alone, a longest gap of 1250 to 1500 ms, those of one that keeps a count not more than 1750 ms`() {
        val (ignoring, _, _) = profileB(Codec.IGNORES_INTERVAL, seconds = 30)
        assertTrue(ignoring.lines.takeLast(5).toString(), ignoring.lines.takeLast(5).all { keyGapMaxOf(it) in 1_250..1_500 })
        for (phase in 0 until PHASES) {
            val (kept, _, _) = profileB(Codec.COUNT_KEPT, seconds = 30, phasePolls = phase)
            assertTrue("phase $phase: ${kept.lines.takeLast(5)}", kept.lines.takeLast(5).all { keyGapMaxOf(it) in 1_000..1_750 })
        }
    }

    @Test
    fun `a codec that restarts its count with each request is asked for each keyframe, a second after the last one that came out`() {
        val (run, from, keys) = profileB(Codec.COUNT_RESTARTS)
        assertTrue("one in 1.25 to 1.5 s, got ${perSecond(keys, 40)}", perSecond(keys, 40) in 0.65..0.85)
        assertTrue(run.asksAfter(from, "pace") in 28..33)
        assertNoAskUnderAnIntervalAfterAKeyframe(run, from, "restarting")
    }

    @Test
    fun `at the full pace the encoder's own are all there is, with any that makes them`() {
        for (codec in listOf(Codec.COUNT_RESTARTS, Codec.COUNT_KEPT, Codec.TIMED)) {
            val run = started(codec)
            run.hold(3, full.copy(confirmed = false))
            run.hold(12, full)
            val from = run.bench.nowMs
            run.hold(30, full)
            assertEquals("$codec: nothing asked at 6 fps", 0, run.asks.count { it.first > from })
            assertTrue("$codec: one a second", perSecond(run.keysAfter(from), 30) in 0.95..1.05)
        }
    }

    @Test
    fun `at the full pace one that makes none by itself gives one a second too, and one that never answers is asked no more than every 750 ms`() {
        val ignoring = started(Codec.IGNORES_INTERVAL)
        ignoring.hold(15, full)
        val from = ignoring.bench.nowMs
        ignoring.hold(40, full)
        assertTrue("${perSecond(ignoring.keysAfter(from), 40)}", perSecond(ignoring.keysAfter(from), 40) in 0.9..1.05)
        assertEquals("each was asked for, and no more than once", ignoring.keysAfter(from).size.toDouble(), ignoring.asks.count { it.first > from }.toDouble(), 1.0)
        val mute = started(Codec.NEVER_ANSWERS)
        mute.hold(15, full)
        val since = mute.bench.nowMs
        mute.hold(40, full)
        val gaps = mute.asks.map { it.first }.filter { it > since }.zipWithNext { a, b -> b - a }
        assertTrue("$gaps", gaps.size < 55 && gaps.all { it >= 750 })
    }

    /**
     * The Original pace: its stream also runs at 6 fps, on the screens that are not the navigation's, so its encoder, built for 4, is asked for a longer interval and each keyframe is asked for by the
     * clock, in the navigation too. With the poll alone, the fallback, the answer's time is part of the interval (B3): one every 1.25 to 1.5 s. Timed from the keyframe that goes out, as the app does,
     * they come one a second ([KeyframeClockTest]).
     */
    @Test
    fun `the Original's keyframes are the clock's, in the navigation at 4 fps and on the menu at 6, one in 1250 to 1500 ms by the poll alone with a codec that answers`() {
        val s = VideoLoop.Settings().withRider(REauSettings(videoPace = VideoPace.ORIGINAL).sanitized(debugBuild = false))
        val original = GovernorConfig("Original", s.ceilingFps, s.bitrateBps, s.keyframeSec, s.lightScreenFps, s.profileBFps)
        for ((fps, scene) in listOf(4 to full, 6 to full.copy(menu = true))) {
            val run = Run(GovernorBench(original.governor(), original)).also { it.bench.start() }
            run.hold(3, full.copy(confirmed = false))
            run.hold(15, scene)
            assertEquals("the pace of the stream", fps, run.bench.governor.fps)
            val from = run.bench.nowMs
            run.hold(40, scene)
            val keys = run.keysAfter(from)
            assertTrue("$fps fps: one in 1.25 to 1.5 s, got ${perSecond(keys, 40)}", perSecond(keys, 40) in 0.65..0.85)
            assertTrue("$fps fps: no gap past the interval and the answer's time, got ${longestGapMs(keys)} ms", longestGapMs(keys) <= 1_500)
            assertTrue("$fps fps: every one was asked for", run.lines.takeLast(5).all { "[encoder:0,asked:" in it })
        }
    }

    @Test
    fun `a request of the loop (a restart, the return of the focus) is made whatever the codec made a moment ago`() {
        for (codec in Codec.entries.filter { it != Codec.NEVER_ANSWERS }) {
            val (run, _, _) = profileB(codec, seconds = 10)
            val before = run.bench.keyTimesMs.size
            run.bench.syncRequested("video focus back")
            run.poll(reduced)
            assertEquals("$codec: the keyframe of the request came out", before + 1, run.bench.keyTimesMs.size)
        }
    }

    @Test
    fun `after a request of someone else the pace asks again a whole interval later, not before`() {
        for (offsetPolls in 0 until 4) {
            val (run, _, _) = profileB(Codec.IGNORES_INTERVAL, seconds = 10)
            repeat(offsetPolls) { run.poll(reduced) }
            run.bench.syncRequested("stream restart")
            val at = run.bench.nowMs
            val asksBefore = run.asks.size
            run.hold(2, reduced)
            // The request of someone else is the last keyframe: the pace waits its second from it.
            val next = run.asks.drop(asksBefore).firstOrNull { it.second == "pace" }
            assertTrue("offset $offsetPolls: the next pace ask is at least a second after (at ${next?.first}, asked at $at)", next != null && next.first - at >= 1_000)
        }
    }

    /** A governor at its own, with polls that give a frame each and the keyframes [keyAtPoll] says (1-based), up to the line of the first window. */
    private fun firstWindowLine(keyAtPoll: Set<Int>, askedByOthersAtPoll: Map<Int, String> = emptyMap()): String {
        val g = config.governor()
        g.start(0)
        var now = 0L
        for (n in 1..40) {
            now += GovernorBench.POLL_MS
            askedByOthersAtPoll[n]?.let { g.syncRequested(it, now) }
            val actions = g.onPoll(
                StreamGovernor.Poll(
                    nowMs = now, compositor = com.reau.app.video.DashCompositor.Stats(sourceFrames = 1, drawn = 1, repeated = 0, composeNs = 2_000_000L), framesOut = 1, bytesOut = 1_000L,
                    keyframes = if (n in keyAtPoll) 1 else 0, lateFrames = 0, encodeNs = 8_000_000L, dashAcks = 0, firstFrameConfirmed = true, thermalOk = true,
                ),
            )
            actions.filterIsInstance<Action.Log>().firstOrNull { it.line.startsWith(GovernorTrace.WINDOW_LINE) }?.let { return it.line }
        }
        error("no window closed")
    }

    @Test
    fun `the keyframe that comes after a request is its answer, the next ones are the encoder's own`() {
        // The request of the stream start is waited for: the keyframe of poll 2 answers it, the one of poll 6 is the encoder's own.
        val line = firstWindowLine(setOf(2, 6))
        assertTrue(line, "[encoder:1,asked:1]" in line)
    }

    @Test
    fun `a request of someone else (a restart, the focus coming back) is waited for and its keyframe is counted as asked`() {
        val line = firstWindowLine(keyAtPoll = setOf(2, 9), askedByOthersAtPoll = mapOf(8 to "video focus back"))
        // The window ends with 12 frames and no keyframe after poll 9, two intervals of this encoder of 6: the loop asks for the overdue one too.
        assertTrue(line, "sync=3[stream start:1,video focus back:1,overdue:1]" in line)
        assertTrue(line, "[encoder:0,asked:2]" in line)
    }

    @Test
    fun `a request is still waited for exactly ASK_ANSWER_MS after it, and no longer a poll later`() {
        // The request of the stream start is at 0 ms; poll 8 is at 2000 ms and poll 9 at 2250.
        val atTheLimit = firstWindowLine(setOf(8))
        assertTrue(atTheLimit, "[encoder:0,asked:1]" in atTheLimit)
        val after = firstWindowLine(setOf(9))
        assertTrue(after, "[encoder:1,asked:0]" in after)
    }

    private fun keyGapMaxOf(line: String): Long = Regex("""keygap_max=(\d+)""").find(line)!!.groupValues[1].toLong()

    @Test
    fun `the window's line says the longest gap between two keyframes, in ms, before idrcap`() {
        // The window of these polls closes at poll 21 (5250 ms). Keys at polls 2, 10 and 19: gaps of 2000 and 2250 ms, and 500 ms open at the close.
        val closed = firstWindowLine(setOf(2, 10, 19))
        assertEquals(closed, 2_250L, keyGapMaxOf(closed))
        // One key at poll 2 (500 ms) and none after it: the gap still open at the close, 4750 ms, is the worst of the window.
        val open = firstWindowLine(setOf(2))
        assertEquals(open, 4_750L, keyGapMaxOf(open))
        // No keyframe came out at all: nothing to measure.
        val none = firstWindowLine(emptySet())
        assertEquals(none, 0L, keyGapMaxOf(none))
        assertTrue(closed, closed.indexOf(" idr/s=") < closed.indexOf(" keygap_max="))
    }

    @Test
    fun `the gap is counted from a keyframe of the window before, and idrcap stays the last field`() {
        val g = config.governor()
        g.start(0)
        var now = 0L
        val lines = ArrayList<String>()
        for (n in 1..61) {
            now += GovernorBench.POLL_MS
            val actions = g.onPoll(
                StreamGovernor.Poll(
                    nowMs = now, compositor = com.reau.app.video.DashCompositor.Stats(sourceFrames = 1, drawn = 1, repeated = 0, composeNs = 2_000_000L), framesOut = 1, bytesOut = 1_000L,
                    keyframes = if (n == 2 || n == 30) 1 else 0, lateFrames = 0, encodeNs = 8_000_000L, dashAcks = 0, firstFrameConfirmed = true, thermalOk = true, keyframeCapFactor = 0.9,
                ),
            )
            actions.filterIsInstance<Action.Log>().filter { it.line.startsWith(GovernorTrace.WINDOW_LINE) }.forEach { lines += it.line }
        }
        // Windows close at polls 21, 41 and 61 (5250, 10250, 15250 ms): the second one has the key of poll 30 (7500 ms) after the 500 ms one: a gap of 7000 ms.
        assertEquals(lines.toString(), 3, lines.size)
        assertEquals(lines[1], 7_000L, keyGapMaxOf(lines[1]))
        assertTrue(lines[1], lines[1].endsWith(" idrcap=0.90"))
        // The third window has no key of its own: the gap open at its close, from poll 30 to poll 61 (7500 to 15250 ms), is counted.
        assertEquals(lines[2], 7_750L, keyGapMaxOf(lines[2]))
    }

    @Test
    fun `a request that nobody answered is not waited for for ever, the keyframe long after it is the encoder's own`() {
        val line = firstWindowLine(setOf(14))
        assertTrue(line, "[encoder:1,asked:0]" in line)
    }

    @Test
    fun `a request answered once is not waited for again`() {
        val line = firstWindowLine(setOf(3, 4, 5))
        assertTrue(line, "[encoder:2,asked:1]" in line)
    }

    @Test
    fun `the window's line says the keyframes a second and who made them`() {
        var seenEncoder = false
        var seenAsked = false
        for (phase in 0 until PHASES) {
            val (run, _, _) = profileB(Codec.COUNT_KEPT, seconds = 30, phasePolls = phase)
            for (line in run.lines.takeLast(5)) {
                val m = Regex("""idr=(\d+)\(.*idr/s=(\d+\.\d+)\[encoder:(\d+),asked:(\d+)]""").find(line)
                assertTrue("the line has the fields: $line", m != null)
                val (idr, rate, encoder, asked) = m!!.destructured
                assertEquals("both origins are all the keyframes of the window: $line", idr.toInt(), encoder.toInt() + asked.toInt())
                assertTrue("the rate is of the window's keyframes: $line", rate.toDouble() in 0.6..1.4)
                seenEncoder = seenEncoder || encoder.toInt() > 0
                seenAsked = seenAsked || asked.toInt() > 0
            }
        }
        assertTrue("some window had keyframes of the encoder's own", seenEncoder)
        assertTrue("some window had keyframes asked for", seenAsked)
    }

    @Test
    fun `a codec that ignores the interval has all its keyframes told as asked for`() {
        val (run, _, _) = profileB(Codec.IGNORES_INTERVAL, seconds = 30)
        val line = run.lines.last()
        assertTrue(line, Regex("""idr/s=\d+\.\d+\[encoder:0,asked:\d+]""").containsMatchIn(line))
    }

    @Test
    fun `paceAskDue counts from the last request or from the last keyframe that came out, and the grace past the interval after the encoder's own only`() {
        // The last was a request (the keyframe is older or none): the interval, no more.
        assertFalse(DashLogic.paceAskDue(1_999, 1_000, -1, false, 1_000))
        assertTrue(DashLogic.paceAskDue(2_000, 1_000, -1, false, 1_000))
        assertTrue(DashLogic.paceAskDue(2_000, 1_000, 500, true, 1_000))
        // The last was the encoder's own: the interval and the grace.
        assertFalse(DashLogic.paceAskDue(3_000, 1_000, 2_000, true, 1_000))
        assertFalse(DashLogic.paceAskDue(3_249, 1_000, 2_000, true, 1_000))
        assertTrue(DashLogic.paceAskDue(3_250, 1_000, 2_000, true, 1_000))
        // A longer interval of the rider's.
        assertFalse(DashLogic.paceAskDue(3_249, 1_000, 2_000, true, 2_000))
        assertTrue(DashLogic.paceAskDue(4_250, 1_000, 2_000, true, 2_000))
        // B3: the keyframe that came out after the request, answer or not, is what the interval is counted from; the grace is for the encoder's own only.
        assertFalse(DashLogic.paceAskDue(2_599, 1_000, 1_600, false, 1_000))
        assertTrue(DashLogic.paceAskDue(2_600, 1_000, 1_600, false, 1_000))
        assertFalse(DashLogic.paceAskDue(2_849, 1_000, 1_600, true, 1_000))
        assertTrue(DashLogic.paceAskDue(2_850, 1_000, 1_600, true, 1_000))
    }

    @Test
    fun `B3 a keyframe of the encoder's own that comes while a request is waited for moves the pace's clock to itself, whoever it is told as`() {
        // The codec puts the request off to its next keyframe of its own, 0.25 to 1.75 s after it (the count of 6 frames at 3 fps): that keyframe is told as the request's answer,
        // and the clock counted from the request, so another request came a second after it, half a second (or less) after the keyframe that had just come out.
        for (phase in 0 until PHASES) {
            val run = Run(GovernorBench(config.governor(), config, Codec.COUNT_KEPT, defersRequests = true)).also { it.bench.start() }
            run.hold(3, full.copy(confirmed = false))
            repeat(phase) { run.poll(full.copy(confirmed = false)) }
            run.hold(15, reduced)
            assertEquals("the stream is at profile B", 3, run.bench.governor.fps)
            val from = run.bench.nowMs
            run.hold(40, reduced)
            assertTrue("phase $phase: the pace asked, and the encoder made keyframes", run.asksAfter(from, "pace") > 5 && run.keysAfter(from).size > 10)
            assertNoAskUnderAnIntervalAfterAKeyframe(run, from, "phase $phase")
        }
    }

    @Test
    fun `B3 told as the answer, the keyframe of the encoder's own is in the line as asked and not as the encoder's`() {
        // The window's line is untouched by the clock: with a request waited for, the first keyframe is its answer, the next one is the encoder's own.
        val line = firstWindowLine(setOf(2, 6))
        assertTrue(line, "[encoder:1,asked:1]" in line)
    }

    @Test
    fun `the grace past the interval is a poll and an answer is waited for 2 s`() {
        assertEquals(250L, DashLogic.OWN_KEYFRAME_GRACE_MS)
        assertEquals(2_000L, DashLogic.ASK_ANSWER_MS)
    }

    private companion object {
        /** The stream gets to profile B at one of this many phases of the encoder's count (a poll of 250 ms apart), to see the requests and the encoder's own meet at every one. */
        const val PHASES = 8
    }
}
