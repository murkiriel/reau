package com.reau.app.service

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The service, the Android Auto transport and the dash's session need Android to run, which a JVM test does not have, so the lines that wire the decisions of [AnalogHoldTest],
 * AnalogWatchersTest and FocusReturnKeyframeTest are read from the source, as DashRecoveryIsWiredTest does: the dash's analog screen holds the video and the focus, and nothing that watches the
 * picture (the stuck-picture watch, the nudge of a debug build, the recovery tool, the silent-session watch, the first-ack watch) takes the pause for a fault.
 */
class AnalogHoldIsWiredTest {
    private val live = File("src/main/java/com/reau/app/service/LiveSides.kt").readText()
    private val session = File("src/main/java/com/reau/app/dash/DashSession.kt").readText()
    private val transport = File("src/main/java/com/reau/app/aa/AapTransport.kt").readText()
    private val control = File("src/main/java/com/reau/app/aa/AapControl.kt").readText()
    private val receiver = File("src/main/java/com/reau/app/aa/AaReceiver.kt").readText()
    private val loop = File("src/main/java/com/reau/app/stream/VideoLoop.kt").readText()

    private fun String.between(start: String, end: String): String {
        assertTrue("the anchor is gone: $start", contains(start))
        val rest = substringAfter(start)
        assertTrue("the end anchor is gone after '$start': $end", rest.contains(end))
        return rest.substringBefore(end)
    }

    @Test
    fun `the dash's screen goes to the hold, which is done one thing at a time by a coroutine of its own`() {
        assertTrue("session.onPanelScreen = analogHold::onScreen" in live)
        assertTrue("analogSignal.consumeEach {" in live && "analogHold.reconcile(analogActuator)" in live)
        assertTrue("changed = { analogSignal.trySend(Unit) }" in live)
        val consumer = live.between("analogSignal.consumeEach {", "analogHold.reconcile(analogActuator)")
        assertTrue("the screen and the notification are told what the hold says", "report(ProjectionEvent.DashAnalog(analogHold.holding))" in consumer)
        assertFalse("no switch and no kind of build decides it (01/12/2026)", "switchOn" in live || "analogStopsVideo" in live)
        assertTrue("the quick keyframe is built in every build", "private val focusReturn = com.reau.app.stream.FocusReturnKeyframe(\n" in live)
    }

    @Test
    fun `the actuator takes the focus, tells the session and the gap, and starts and stops the loop`() {
        val actuator = live.between("private val analogActuator = object : AnalogHold.Actuator {", "\n    }\n")
        for (part in listOf(
            "receiver?.holdVideoFocus(held)", "session.videoWithheldByPanel(held)", "com.reau.app.dash.ImageGap.clock.analogHold(held)",
            "com.reau.app.dash.TimeToPicture.marks.analogHold(held, com.reau.app.util.MonotonicClock.nowMs())",
            "if (held) focusReturn.forget()", "override fun videoRunning() = loops.loop != null", "videoRestarts(session.projectionPaused, started, session.state.value)",
            "loops.stop()", "loops.start { live.newLoop(it) }",
        )) {
            assertTrue("the actuator lacks: $part", part in actuator)
        }
    }

    @Test
    fun `a link that starts to stream gets no loop while the dash is analog, and looks again after building one`() {
        val start = live.between("override fun startVideo() {", "override fun stopVideo()")
        assertTrue(start, "if (!videoWanted(session.projectionPaused, analogHold.holding)) return loops.stop()" in start)
        assertTrue(start, start.indexOf("loops.start { live.newLoop(it) }") < start.indexOf("analogSignal.trySend(Unit)"))
        val paused = live.between("private fun projectionPaused(paused: Boolean) {", "\n    }\n")
        assertTrue("a new guidance starts no stream for an analog dash", "videoRestarts(paused, started, session.state.value, analogHold.holding)" in paused)
        assertTrue(paused, "if (session.projectionPaused || analogHold.holding) return@launch" in paused)
        assertTrue("the recovery tool starts no stream either", "videoRestarts(session.projectionPaused, started, session.state.value, analogHold.holding)" in live.between("override fun resumeVideo() {", "override fun release()"))
        assertTrue("and does not run with the video held", "override fun ready() = session.recoveryReady() && !analogHold.holding" in live)
    }

    @Test
    fun `the stuck-picture watch and the nudge do not look while the dash is analog, before they would`() {
        val watch = live.between("private suspend fun kotlinx.coroutines.CoroutineScope.watchAppVideo() {", "A few times a second")
        val hold = watch.indexOf("if (analogHold.holding) {")
        assertTrue(watch, hold > 0)
        assertTrue("the pause comes before the check", hold < watch.indexOf("stale.check(now, nowUnits, kmh)"))
        assertTrue("and before the nudge", hold < watch.indexOf("aaNudge?.tick("))
        val branch = watch.substring(hold, watch.indexOf("stale.check(now, nowUnits, kmh)"))
        for (part in listOf("stale.pause()", "aaNudge?.pause()", "badgeStale = false", "report(ProjectionEvent.AndroidAutoImageStale(false))", "continue")) {
            assertTrue("the branch lacks: $part", part in branch)
        }
    }

    @Test
    fun `the waiting watch is told the dash is analog, with the same word as the log line`() {
        val waiting = live.between("private suspend fun kotlinx.coroutines.CoroutineScope.watchWaiting() {", "override fun release()")
        assertTrue(waiting, "analogHold.analogScreen,\n            ) ?: continue" in waiting)
        assertTrue(waiting, "dashShowing && analogHold.analogScreen -> " in waiting)
        assertTrue("the screen is read from the dash's 09 07, not from the debug switch", "val analogScreen: Boolean get() = screen == PanelScreen.ANALOG" in File("src/main/java/com/reau/app/service/AnalogHold.kt").readText())
    }

    @Test
    fun `the focus is held in the transport, and nothing gives it back while it is`() {
        assertTrue(transport.between("internal fun triggerFocusCycleRecovery() {", "val now =").contains("if (videoFocusHeld) return"))
        assertTrue(transport.between("internal fun keyframeTick() {", "cycleVideoFocus()").contains("!videoFocusHeld && keyframeGate.takePending("))
        assertTrue("the gain after the gap is held back too", transport.between("sendHandler?.postDelayed({", "}, gapMs)").contains("if (isAlive && !videoFocusHeld)"))
        assertEquals("Android Auto's own request and the channel's setup ask the transport", 2, Regex("""mayGrantVideoFocus\(""").findAll(control).count())
        assertTrue("the transport answers through the pure hold", "if (focusHold.mayGrant()) return true" in transport && "if (!focusHold.hold()) return" in transport && "if (!focusHold.release()) return" in transport)
        assertTrue(control.between("VIDEO_FOCUS_PROJECTED) {", "return 0").contains("if (aapTransport.mayGrantVideoFocus(\"Video Focus PROJECTED request\"))"))
        assertTrue(control.between("if (channel == Channel.ID_VID) {", "return 0").contains("if (aapTransport.mayGrantVideoFocus(\"Video channel setup\"))"))
        assertFalse("the NATIVE request (the rider's exit) is not held back", control.between("VIDEO_FOCUS_NATIVE) {", "} else if").contains("mayGrantVideoFocus"))
    }

    @Test
    fun `the receiver gives the focus to the sessions that begin while it is held, and does not call a held session silent`() {
        assertTrue("if (focusHeld) transport.holdVideoFocus() else transport.releaseVideoFocus()" in receiver.between("private fun followFocusHold(", "\n    }\n"))
        assertEquals("at the transport's making and after it is the session's", 2, Regex("""\bfollowFocusHold\(transport\)""").findAll(receiver).count())
        val silent = receiver.between("private fun lookForSilence(", "\n    }\n")
        assertTrue(silent, silent.indexOf("if (silenceOnPurpose(transport, silence, tell)) return") in 0 until silent.indexOf("silence.check("))
        assertTrue("the look is the one a second", "{ lookForSilence(transport, silence, stats, tell) }, SILENCE_CHECK_MS, SILENCE_CHECK_MS" in receiver)
        val onPurpose = receiver.between("private fun silenceOnPurpose(", "\n    }\n")
        assertTrue(onPurpose, "if (!transport.videoFocusHeld) return false" in onPurpose && "if (silence.restart(SystemClock.elapsedRealtime())) tell(false)" in onPurpose)
        assertTrue("transport.onFocusBack = { why -> onVideoFocusBack?.invoke(why) }" in receiver)
    }

    @Test
    fun `the first-ack watch is told not to wait for a frame while the video is withheld`() {
        assertTrue("loggedFirstAck || aliveWithoutAck, streamingStartMs," in session)
        assertTrue(session.between("internal fun videoWithheldByPanel(on: Boolean) {", "\n    }\n").contains("if (on) aliveWithoutAck = true"))
    }

    @Test
    fun `the quick keyframe hangs on every return of the focus, and its time is told by the first keyframe that goes out`() {
        assertTrue("onFocusBack?.invoke(\"a keyframe cycle\")" in transport)
        assertTrue("onFocusBack?.invoke(\"the analog screen ended\")" in transport)
        assertTrue("aapTransport.onFocusBack?.invoke(\"Android Auto asked for the projection\")" in control)
        assertTrue("receiver?.onVideoFocusBack = { why -> focusReturn.focusBack(why) }" in live)
        assertTrue("ask = { loops.loop?.requestKeyframe(\"video focus back\") == true }" in live)
        assertTrue("the wait, and the transition that goes before it, run in the service's scope and not on the thread that reports the focus (R01)", "after = { delayMs, action -> scope.launch { delay(delayMs); action() } }," in live)
        assertTrue("onKeyframeOut = { focusReturn.keyframeOut(android.os.SystemClock.elapsedRealtime()) }" in live)
        assertTrue("onKeyframe = ::keyframeWentOut," in loop)
        assertTrue(loop.between("private fun keyframeWentOut(bytes: Int, packets: Int) {", "\n    }\n").contains("onKeyframeOut()"))
        val request = loop.between("fun requestKeyframe(reason: String): Boolean {", "\n    }\n")
        assertTrue("the stream goes on: no hold of the output", "holdUntilKeyframe" !in request && "running.requestSyncFrame()" in request)
    }
}
