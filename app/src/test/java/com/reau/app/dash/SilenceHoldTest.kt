package com.reau.app.dash

import com.reau.app.dash.SilenceHold.Step
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * What the session does while the dash is quiet and still joined ([SilenceHold]), with the silences of the ride of 04/12/2026: the 2nd drop (the dash last spoke at
 * 08:56:44.6, watchdog at 08:56:49.5, 9.3 s without the picture, with 150 to 170 datagrams of video sent to it meanwhile) and the four silences of 2.7 to 3.5 s at 08:47
 * that mended by themselves. The looks are those of the heartbeat loop, once a second, with the heartbeats counted since the dash last spoke ([HeartbeatsSinceRx]).
 */
class SilenceHoldTest {
    private val hold = SilenceHold()

    /** The loop of the session over a silence that begins at [lastRxMs] (the dash's last packet) and has its laps at [lapMs] after it: the steps asked, by lap. */
    private fun laps(hold: SilenceHold, lastRxMs: Long, vararg lapMs: Long): List<Step> {
        val sinceRx = HeartbeatsSinceRx()
        return lapMs.map { hold.look(true, lastRxMs, lastRxMs + it, sinceRx.tick(lastRxMs)).step }
    }

    @Test
    fun `the 2nd drop of 04 12 holds the video at the third second of silence, and keeps holding until the dash speaks`() {
        // The last packet of the dash at 08:56:44.6; the laps of the heartbeat each second, 0.9 s after it, 1.9, 2.9...
        val steps = laps(hold, 44_600, 900, 1_900, 2_900, 3_900, 4_900, 5_900, 6_900)
        assertEquals(listOf(Step.NONE, Step.NONE, Step.PAUSE, Step.NONE, Step.NONE, Step.NONE, Step.NONE), steps)
        assertTrue(hold.paused)
    }

    @Test
    fun `the video is held from 2 s of silence, to the millisecond, once the phone has sent two heartbeats since`() {
        assertEquals(Step.NONE, hold.look(true, 1_000, 2_999, heartbeatsSinceRx = 5).step)
        assertEquals(Step.PAUSE, hold.look(true, 1_000, 3_000, heartbeatsSinceRx = 5).step)
        val few = SilenceHold()
        assertEquals("a phone that was itself asleep says nothing of the dash", Step.NONE, few.look(true, 1_000, 9_000, heartbeatsSinceRx = 1).step)
        assertFalse(few.paused)
        assertEquals(Step.PAUSE, few.look(true, 1_000, 10_000, heartbeatsSinceRx = 2).step)
    }

    @Test
    fun `the pause says the silence it was held at, and the resume how long the video was held`() {
        assertEquals(SilenceHold.Look(Step.PAUSE, 2_900), hold.look(true, 44_600, 47_500, 3))
        assertEquals(SilenceHold.Look(Step.NONE), hold.look(true, 44_600, 50_500, 6))
        assertEquals("any packet of the dash after the pause ends it", SilenceHold.Look(Step.RESUME, 4_000), hold.look(true, 51_000, 51_500, 1))
        assertFalse(hold.paused)
    }

    @Test
    fun `the silences of 08 47, 2 to 3 5 s, are held for the second or so they last and end by themselves, never a drop`() {
        // The 08:47:32 stats line said last-rx 3 489 ms ago, then 2 672 ms ago five seconds later (a second silence), then the dash spoke.
        for (silence in listOf(3_489L, 2_672L, 3_000L, 2_100L, 1_900L)) {
            val h = SilenceHold()
            val lastRx = 100_000L
            val sinceRx = HeartbeatsSinceRx()
            val asked = generateSequence(lastRx + 900) { it + 1_000 }.takeWhile { it < lastRx + silence }.map { h.look(true, lastRx, it, sinceRx.tick(lastRx)).step }.toList()
            val spoke = lastRx + silence
            val after = h.look(true, spoke, spoke + 400, 1).step
            assertEquals("$silence ms", if (Step.PAUSE in asked) Step.RESUME else Step.NONE, after)
            assertFalse("never a drop: the watchdog's 10 s are far", DashSession.rxSilenceFails(DashState.STREAMING, lastRx, spoke, DashSession.RX_WATCHDOG_MS, 6))
            assertFalse(h.paused)
        }
    }

    @Test
    fun `a dash that goes on speaking is never held, and one that spoke and was silent again is held again`() {
        assertEquals(listOf(Step.NONE, Step.NONE, Step.NONE), listOf(1_000L, 2_000L, 3_000L).map { hold.look(true, it, it + 300, 1).step })
        assertEquals(Step.PAUSE, hold.look(true, 3_000, 5_000, 2).step)
        assertEquals(Step.RESUME, hold.look(true, 6_000, 6_200, 1).step)
        assertEquals("a new silence is a new pause", Step.PAUSE, hold.look(true, 6_000, 8_000, 2).step)
    }

    @Test
    fun `nothing is held outside the streaming or before the dash ever spoke, and a pause ends with the session`() {
        assertEquals(Step.NONE, hold.look(false, 1_000, 60_000, 50).step)
        assertEquals(Step.NONE, hold.look(true, 0, 60_000, 50).step)
        hold.look(true, 1_000, 4_000, 3)
        assertTrue(hold.paused)
        assertEquals("the session left STREAMING", Step.NONE, hold.look(false, 1_000, 9_000, 8).step)
        assertFalse(hold.paused)
        hold.look(true, 1_000, 4_000, 3)
        hold.reset()
        assertFalse(hold.paused)
    }

    // ── The silence counts from the start of the stream ─────────────────────────────────────────────────

    /** The loop of the session over a stream that starts at [startMs] with the dash's last packet at [lastRxMs]: the steps asked at each lap, as the session asks them. */
    private fun lapsOfAStream(hold: SilenceHold, lastRxMs: Long, startMs: Long, vararg lapMs: Long): List<Step> {
        val sinceRx = HeartbeatsSinceRx()
        return lapMs.map { hold.look(true, SilenceHold.silentSince(lastRxMs, startMs), startMs + it, sinceRx.tick(lastRxMs)).step }
    }

    @Test
    fun `a dash quiet when the stream begins is not held before the silence of the stream itself passes the limit`() {
        // The entry into the navigation takes about 2 s after the last packet of the authentication: the first lap of the stream finds the dash quiet for 2.1 s.
        val lastRx = 10_000L
        val start = lastRx + 2_100
        val steps = lapsOfAStream(hold, lastRx, start, 100, 600, 1_100, 1_600, 1_900, 2_000, 2_100)
        assertEquals(listOf(Step.NONE, Step.NONE, Step.NONE, Step.NONE, Step.NONE, Step.PAUSE, Step.NONE), steps)
        assertEquals("the silence is told from the start of the stream", SilenceHold.Look(Step.NONE), SilenceHold().look(true, SilenceHold.silentSince(lastRx, start), start + 1_999, 9))
        assertEquals(SilenceHold.Look(Step.PAUSE, 2_000), SilenceHold().look(true, SilenceHold.silentSince(lastRx, start), start + 2_000, 9))
        assertTrue(hold.paused)
    }

    @Test
    fun `the old count, from the last packet, held the video in the first lap of the stream`() {
        assertEquals("what the silence from the last packet said", Step.PAUSE, SilenceHold().look(true, 10_000, 10_000 + 2_100 + 100, 4).step)
    }

    @Test
    fun `a silence after the start of the stream still holds the video, and any packet of the dash after it ends the hold`() {
        val lastRx = 10_000L
        val start = lastRx + 2_100
        assertEquals("the dash spoke after the start: the silence is counted from its packet", Step.NONE, hold.look(true, SilenceHold.silentSince(start + 500, start), start + 2_400, 5).step)
        assertEquals(Step.PAUSE, hold.look(true, SilenceHold.silentSince(start + 500, start), start + 2_500, 5).step)
        assertEquals(Step.NONE, hold.look(true, SilenceHold.silentSince(start + 500, start), start + 4_000, 7).step)
        assertEquals(Step.RESUME, hold.look(true, SilenceHold.silentSince(start + 4_100, start), start + 4_300, 1).step)
        // A reconnection is another stream: the silence of the one before does not count in it.
        val again = start + 20_000
        assertEquals(Step.NONE, SilenceHold().look(true, SilenceHold.silentSince(start + 4_100, again), again + 300, 12).step)
    }

    @Test
    fun `the silence is counted from the later of the last packet and the start, and from nothing for a dash that never spoke`() {
        assertEquals(12_100L, SilenceHold.silentSince(10_000, 12_100))
        assertEquals(12_100L, SilenceHold.silentSince(12_100, 12_100))
        assertEquals("a packet after the start", 13_000L, SilenceHold.silentSince(13_000, 12_100))
        assertEquals("never spoke: nothing is held, the start does not make it a silence", 0L, SilenceHold.silentSince(0, 12_100))
        assertEquals(Step.NONE, SilenceHold().look(true, SilenceHold.silentSince(0, 12_100), 60_000, 40).step)
    }

    @Test
    fun `the log lines say what the app did, with the Wi-Fi joined or not`() {
        assertEquals("dash silent 2 s with the Wi-Fi joined: video paused, heartbeat kept", SilenceHold.pausedLine(2_900, true))
        assertEquals("dash silent 3 s: video paused, heartbeat kept", SilenceHold.pausedLine(3_400, false))
        assertEquals("dash spoke again after the video was held 4 s: video resumes with a small keyframe, no reconnection", SilenceHold.resumedLine(4_700))
    }

    @Test
    fun `the numbers of the ride`() {
        assertEquals(2_000L, SilenceHold.PAUSE_AFTER_MS)
        assertEquals(2, SilenceHold.MIN_HEARTBEATS)
        assertEquals("the old watchdog is what a release keeps", 4_000L, DashSession.RX_WATCHDOG_MS)
        assertEquals(10_000L, DashSession.QUIET_WATCHDOG_MS)
        val defaults = DashSession.Timing()
        assertEquals(4_000L, defaults.rxWatchdogMs)
        assertEquals(10_000L, defaults.quietWatchdogMs)
        assertEquals(2_000L, defaults.silencePauseMs)
        assertTrue("2nd drop of 04/12: with the reaction on a silence of 4.9 s no longer ends the session, 10 s do", !DashSession.rxSilenceFails(DashState.STREAMING, 44_600, 49_500, defaults.quietWatchdogMs, 5))
        assertTrue(DashSession.rxSilenceFails(DashState.STREAMING, 44_600, 54_700, defaults.quietWatchdogMs, 10))
        assertTrue("with it off, as it was", DashSession.rxSilenceFails(DashState.STREAMING, 44_600, 49_500, defaults.rxWatchdogMs, 5))
    }

    @Test
    fun `the ride log says which reaction is in force`() {
        assertEquals("reaction to a quiet dash: new (video held from 2 s, heartbeat kept, the session redone after 10 s of silence)", SilenceHold.reactionLine(true))
        assertEquals("reaction to a quiet dash: old (video not held, the session redone after 4 s of silence)", SilenceHold.reactionLine(false))
    }

    // ── The wiring, read from the source ────────────────────────────────────────────────────────────────

    private val dir = "src/main/java/com/reau/app/"
    private val session = File(dir + "dash/DashSession.kt").readText()
    private val loop = File(dir + "stream/VideoLoop.kt").readText()

    @Test
    fun `the session holds the video by the output's gate, not packet by packet, and looks at the silence before the watchdog`() {
        val send = session.substringAfter("fun sendRtp(packet: ByteArray, extraGapNs: Long) {").substringBefore("\n    }\n")
        assertTrue("a packet at a time would leave half a frame", "silenceHold" !in send && "if (routeHold.isProjectionOff) return" in send)
        val heartbeat = session.substringAfter("private fun launchStatusHeartbeat(").substringBefore("if (rtpStallFails(sock, mine)) break")
        assertTrue(heartbeat.indexOf("noteSilence(heartbeatsSinceRx)") in 0 until heartbeat.indexOf("if (rxSilenceFails("))
        assertTrue("the watchdog's limit is the one of the reaction in force", "MonotonicClock.nowMs(), rxLimitMs(), heartbeatsSinceRx" in heartbeat)
        assertTrue("the heartbeat's own sends are not touched by the hold", "sendStatus(sock, status)" in heartbeat && "sendClock(sock)" in heartbeat)
        val note = session.substringAfter("private fun noteSilence(").substringBefore("\n    }\n")
        assertTrue("the silence counts from the start of the stream, not from the packet of the authentication", "SilenceHold.silentSince(lastRxMs, streamingStartMs)" in note)
        assertTrue(note, note.indexOf("onVideoHold?.invoke()") in 0 until note.indexOf("SilenceHold.pausedLine("))
        assertTrue("the failures before the hold do not count against the first send after it", Regex("""rtpStall\?\.sent\(\)""").findAll(note).count() == 2)
        assertTrue(note, "SilenceHold.resumedLine(look.ms)" in note && "onVideoResume?.invoke()" in note)
        assertTrue("with the reaction off nothing is held, and what was held goes again", note.substringBefore("val look").let { "if (!quietNow())" in it && "silenceHold.reset()" in it && "onVideoResume" in it })
    }

    @Test
    fun `the ride log is told which reaction is in force when the session begins and each time the switch changes`() {
        val quiet = session.substringAfter("private fun quietNow(): Boolean {").substringBefore("\n    }\n")
        assertTrue(quiet, "if (on != quietSaid) {" in quiet && "quietSaid = on" in quiet && "RideDiagnostics.log(\"session\", SilenceHold.reactionLine(on))" in quiet)
        assertTrue("a failure of the reader of the switch reads as off", "runCatching { quietReaction() }.getOrDefault(false)" in quiet)
    }

    @Test
    fun `the hold of the output is closed before the heartbeat says anything of it, and the resume opens nothing`() {
        val hold = loop.substringAfter("fun holdVideo() {").substringBefore("\n    }\n")
        assertEquals("output?.suspend()", hold.trim())
        val resume = loop.substringAfter("fun resumeAfterSilence(").substringBefore("\n    }\n")
        // The ramp first (the keyframe made next is already small), then the output is heard with its gate closed, then the keyframe is asked: the gate opens on it alone.
        assertTrue(resume, resume.indexOf("encoder?.startRamp()") in 0 until resume.indexOf("output?.resume()"))
        assertTrue(resume, resume.indexOf("output?.resume()") in 0 until resume.indexOf("restartStream(reason)"))
        val output = File(dir + "stream/RtpOutput.kt").readText()
        assertTrue("a frame at a time, under the output's lock", "@Synchronized\n    fun suspend()" in output && "@Synchronized\n    fun resume(): Int" in output)
        assertTrue("the gate is closed again by the resume: only the keyframe asked for opens it", output.substringAfter("fun resume()").substringBefore("return droppedWhileSuspended").contains("gate.close()"))
        assertTrue("whole buffers only, parameter sets kept", "if (suspended && !KeyframeGate.isParameterSetsOnly(annexB, key)) {" in output)
    }

    @Test
    fun `a loop built after the session fell with the video held starts with its output not held, and the hold is the output's own`() {
        val start = loop.substringAfter("fun start(): Boolean {").substringBefore("output = out")
        assertTrue("a new stream gets a new output, not held", "val out = RtpOutput(" in start)
        assertFalse("nothing suspends the output a loop builds: its gate starts closed, and the keyframe opens it", "suspend()" in start)
        val out = File(dir + "stream/RtpOutput.kt").readText()
        assertFalse("not held at birth", Regex("""private var suspended = true""").containsMatchIn(out))
        assertTrue("private var suspended = false" in out)
    }

    @Test
    fun `a stream that starts, or a session that fails, clears the hold, and the first loop of a reconnection is the one that ramps`() {
        val streaming = session.substringAfter("fun startStreaming()").substringBefore("TimeToPicture")
        assertTrue(streaming, "silenceHold.reset()" in streaming && "restreamPending = streamsStarted > 0" in streaming && "streamsStarted++" in streaming)
        val fail = session.substringAfter("internal fun fail(msg: String").substringBefore("ImageGap.clock.lost(")
        assertTrue(fail, "silenceHold.reset()" in fail)
        assertTrue("once for each reconnection", "fun takeRestream(): Boolean = restreamPending.also { restreamPending = false }" in session)
    }

    @Test
    fun `the service holds and resumes the video of the running loop, and only the first loop of a reconnection is built with the ramp`() {
        val live = File(dir + "service/LiveSides.kt").readText()
        assertTrue("session.onVideoHold = { loops.loop?.holdVideo() }" in live)
        assertTrue("session.onVideoResume = {\n            loops.loop?.resumeAfterSilence(\"the dash spoke again\")" in live)
        assertTrue("session.quietReaction = { tuned?.quietReactionInUse() == true }" in live)
        assertTrue("val loopSettings = if (session.takeRestream()) videoSettings.copy(rampKeyframes = true) else videoSettings" in live)
        assertTrue("VideoLoop(compositor, dash, loopSettings, thermalStatus," in live)
        assertTrue("if (settings.rampKeyframes) rampTheKeyframes()" in loop && "keyframeCap.startRamp()?.let { log(\"stream restart" in loop)
        val ramp = File(dir + "dash/video/DashEncoder.kt").readText().substringAfter("fun startRamp() {").substringBefore("\n    }\n")
        assertTrue(ramp, "keyframeCap.startRamp() ?: return" in ramp && "val bps = applyBitrate()" in ramp && "KeyframeCap.changeLine(change, bps)" in ramp)
    }

    @Test
    fun `the steady stream resets the silent run only while the dash talks and the video is not held, and never throws`() {
        val steady = session.substringAfter("private fun noteSteadyStream() {").substringBefore("\n    }\n")
        assertTrue(steady, "val heard = lastRxMs > 0L && now - lastRxMs <= STEADY_HEARD_MS" in steady)
        assertTrue(steady, "val talking = heard && !silenceHold.paused" in steady)
        assertTrue(steady, "if (_state.value == DashState.STREAMING && since > 0L && talking) runCatching { silentDash.steady(now - since) }" in steady)
    }
}
