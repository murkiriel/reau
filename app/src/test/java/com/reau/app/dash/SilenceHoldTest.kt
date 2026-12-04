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
        assertEquals(10_000L, DashSession.RX_WATCHDOG_MS)
        assertTrue("2nd drop of 04/12: a silence of 4.9 s no longer ends the session, 10 s do", !DashSession.rxSilenceFails(DashState.STREAMING, 44_600, 49_500, DashSession.RX_WATCHDOG_MS, 5))
        assertTrue(DashSession.rxSilenceFails(DashState.STREAMING, 44_600, 54_700, DashSession.RX_WATCHDOG_MS, 10))
    }

    // ── The wiring, read from the source ────────────────────────────────────────────────────────────────

    private val dir = "src/main/java/com/reau/app/"
    private val session = File(dir + "dash/DashSession.kt").readText()

    @Test
    fun `the video is not sent while it is held, and the heartbeat is looked at before the watchdog`() {
        val send = session.substringAfter("fun sendRtp(packet: ByteArray) {").substringBefore("\n    }\n")
        assertTrue(send, "if (routeHold.isHeld || silenceHold.paused) return" in send)
        val heartbeat = session.substringAfter("private fun launchStatusHeartbeat(").substringBefore("if (rtpStallFails(sock, mine)) break")
        assertTrue(heartbeat.indexOf("noteSilence(heartbeatsSinceRx)") in 0 until heartbeat.indexOf("if (rxSilenceFails("))
        assertTrue("the heartbeat's own sends are not gated by the pause", "sendStatus(sock, status)" in heartbeat && "sendClock(sock)" in heartbeat)
        val note = session.substringAfter("private fun noteSilence(").substringBefore("\n    }\n")
        assertTrue(note, "SilenceHold.pausedLine(look.ms, networkUp(linkNetwork))" in note && "SilenceHold.resumedLine(look.ms)" in note && "onVideoResume?.invoke()" in note)
    }

    @Test
    fun `a stream that starts, or a session that fails, clears the hold, and a restream is the second stream of the session`() {
        val streaming = session.substringAfter("fun startStreaming()").substringBefore("TimeToPicture")
        assertTrue(streaming, "silenceHold.reset()" in streaming && "streamsStarted++" in streaming)
        val fail = session.substringAfter("internal fun fail(msg: String").substringBefore("ImageGap.clock.lost(")
        assertTrue(fail, "silenceHold.reset()" in fail)
        assertTrue("val isRestream: Boolean get() = streamsStarted > 1" in session)
    }

    @Test
    fun `the service starts the stream again on the running encoder when the dash speaks, and a reconnection's loop is built with the ramp`() {
        val live = File(dir + "service/LiveSides.kt").readText()
        assertTrue("session.onVideoResume = { loops.loop?.resumeAfterSilence(\"the dash spoke again\") }" in live)
        assertTrue("val loopSettings = if (session.isRestream) videoSettings.copy(rampKeyframes = true) else videoSettings" in live)
        assertTrue("VideoLoop(compositor, dash, loopSettings, thermalStatus," in live)
        val loop = File(dir + "stream/VideoLoop.kt").readText()
        val resume = loop.substringAfter("fun resumeAfterSilence(").substringBefore("\n    }\n")
        assertTrue(resume, "encoder?.startRamp()" in resume && "restartStream(reason)" in resume)
        assertTrue("if (settings.rampKeyframes) rampTheKeyframes()" in loop && "keyframeCap.startRamp()?.let { log(\"stream restart" in loop)
        val ramp = File(dir + "dash/video/DashEncoder.kt").readText().substringAfter("fun startRamp() {").substringBefore("\n    }\n")
        assertTrue(ramp, "keyframeCap.startRamp() ?: return" in ramp && "val bps = applyBitrate()" in ramp && "KeyframeCap.changeLine(change, bps)" in ramp)
    }
}
