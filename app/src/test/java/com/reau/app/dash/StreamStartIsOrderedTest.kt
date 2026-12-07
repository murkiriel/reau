package com.reau.app.dash

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The start of a stream in the session, for the reaction to a quiet dash (review of 07/12/2026): the heartbeat loop is another thread, so everything it reads about the stream (the time it
 * started, the count of heartbeats since the dash last spoke) is in place BEFORE the state says STREAMING, and the count begins again with each stream. The codec is not on the JVM and the
 * session is a big object: these read the source, as the project does for its wiring; what the counter does is [HeartbeatsSinceRxTest]'s.
 */
class StreamStartIsOrderedTest {
    private val session = File("src/main/java/com/reau/app/dash/DashSession.kt").readText()
    private val start = session.substringAfter("fun startStreaming() {").substringBefore("launchProjectionHeartbeat()")

    @Test
    fun `the time the stream started is written before the state says streaming`() {
        assertTrue(start, start.indexOf("streamingStartMs = MonotonicClock.nowMs()") in 0 until start.indexOf("_state.value = DashState.STREAMING"))
        assertEquals("written once", 1, Regex("""streamingStartMs = MonotonicClock\.nowMs\(\)""").findAll(start).count())
    }

    @Test
    fun `the quiet-dash hold and the count of heartbeats begin again before the state says streaming`() {
        assertTrue(start, start.indexOf("silenceHold.reset()") in 0 until start.indexOf("_state.value = DashState.STREAMING"))
        assertTrue(start, start.indexOf("sentSinceRx.reset()") in 0 until start.indexOf("_state.value = DashState.STREAMING"))
        assertTrue("the guard that a stream already running is not begun again stays first", start.indexOf("if (_state.value != DashState.READY) return") in 0 until start.indexOf("streamingStartMs ="))
    }

    @Test
    fun `the count is the session's, not the heartbeat loop's - one the stream can reset, begun again with each session too`() {
        assertTrue("private val sentSinceRx = HeartbeatsSinceRx()" in session)
        val heartbeat = session.substringAfter("private fun launchStatusHeartbeat(").substringBefore("if (rtpStallFails(sock, mine)) break")
        assertTrue("the loop reads the session's count", "val heartbeatsSinceRx = sentSinceRx.tick(lastRxMs)" in heartbeat)
        assertTrue("and makes none of its own", "HeartbeatsSinceRx()" !in heartbeat)
        val connect = session.substringAfter("streamingStartMs = 0L\n").substringBefore("lastRxMs = 0L")
        assertTrue("a new session begins it again", "sentSinceRx.reset()" in connect)
    }
}
