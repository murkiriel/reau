package com.reau.app.dash.video

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * R01, the contained transitions are fed and applied where the stream is (the codec is not on the JVM: these read the source, as the project does for its wiring). What the guard decides is
 * [TransitionGuardTest]'s. Here: the floor is in the format of an opening, the refresh is never on when a restart asks for its keyframe, the keyframe gate and the 1 s keyframe are as they were,
 * and the ride log says what the codec accepted and what the transitions made.
 */
class TransitionIsWiredTest {
    private fun source(path: String) = File("src/main/java/com/reau/app/$path").readText()
    private val encoder = source("dash/video/DashEncoder.kt")
    private val loop = source("stream/VideoLoop.kt")
    private val live = source("service/LiveSides.kt")

    private fun String.between(from: String, to: String) = substringAfter(from).substringBefore(to)

    @Test
    fun `an opening with the hard cap has the floor in its format before it is configured, and a codec that refuses it is tried again without`() {
        val start = encoder.between("private fun startCodec(", "private fun modeOffered(")
        assertTrue(start, start.indexOf("val accepts = EncoderKeys.accepts(c)") in 0 until start.indexOf("configureNoting(c, format, floor)"))
        assertTrue(start, "TransitionPolicy.containment(openingKind, accepts) == Containment.HARD_CAP && !floorRefused" in start)
        assertTrue(start, start.indexOf("TransitionPolicy.floorFormatKeys().forEach") in 0 until start.indexOf("configureNoting(c, format, floor)"))
        val noting = encoder.between("private fun configureNoting(", "/** Whether the encoder [name]")
        assertTrue(noting, "c.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)" in noting && "if (done.isFailure && floor) floorRefused = true" in noting && "done.getOrThrow()" in noting)
        assertTrue("the guard knows the opening before the codec starts", start.indexOf("transitions.opened(") in 0 until start.indexOf("c.start()"))
        assertTrue("in every build: the line of what the codec accepted", "TransitionPolicy.sessionLine(" in start && "RideDiagnostics.log(" in start)
    }

    @Test
    fun `each keyframe out is told to the guard, and the window ends from the loop's poll`() {
        val regulate = encoder.between("private fun regulateKeyframe(", "fun startRamp()")
        assertTrue(regulate, "transitions.keyframe(SystemClock.elapsedRealtime(), sent)" in regulate)
        val poll = loop.between("private fun poll()", "val timed = encoded.getOrNull()")
        assertTrue(poll, "encoder?.transitionTick()" in poll)
        assertTrue(encoder, "fun transitionTick()" in encoder && "transitions.tick(" in encoder)
    }

    @Test
    fun `the floor or the refresh goes to the codec in one call with the sync frame, so it is in force when the keyframe is made`() {
        val apply = encoder.between("private fun applyActs(", "/** Asks the codec for what the others want")
        assertTrue(apply, "TransitionPolicy.parameters(acts, refreshPeriodFrames)" in apply)
        assertTrue(apply, "PARAMETER_KEY_REQUEST_SYNC_FRAME" in apply && "c.setParameters(" in apply)
        assertTrue("never throws into the frame path", "runCatching" in apply)
    }

    @Test
    fun `a restart asks for its keyframe after the transition begins, which turns a refresh off first`() {
        val restart = loop.between("fun restartStream(reason: String) {", "log(\"stream restart (\$reason)")
        assertTrue(restart, restart.indexOf("encoder?.beginTransition(TransitionKind.RECONNECTION, ramp = false)") in 0 until restart.indexOf("encoder?.requestSyncFrame()"))
        assertTrue(restart, restart.indexOf("output?.holdUntilKeyframe()") in 0 until restart.indexOf("beginTransition"))
        // The restart's kind is not in the stream: the containment can never be the gradual one.
        assertFalse(TransitionKind.RECONNECTION.inStream)
        assertFalse(TransitionKind.OPENING.inStream)
        assertFalse(TransitionKind.ANALOG_RETURN.inStream)
    }

    @Test
    fun `no keyframe is asked in the middle of the gradual refresh, and the black screen's return begins before the 400 ms`() {
        val ask = loop.between("fun requestKeyframe(reason: String): Boolean {", "running.requestSyncFrame()")
        assertTrue(ask, "if (running.gradualOn)" in ask)
        val back = loop.between("fun beginBlackScreenReturn(): Boolean {", "return true")
        assertTrue(back, "running.beginTransition(TransitionKind.BLACK_SCREEN_RETURN, ramp = true)" in back)
        assertTrue("the focus return calls it at once", "early = { loops.loop?.beginBlackScreenReturn() }" in live)
    }

    @Test
    fun `the stream's loop makes one guard for the stream, shared by its encoders, and the first encoder opens as the stream does`() {
        assertTrue("private var transitions = TransitionGuard()" in loop)
        val start = loop.between("fun start(): Boolean {", "val status = thermalStatus()")
        assertTrue(start, "transitions = TransitionGuard()" in start && "nextOpeningKind = settings.openingKind" in start)
        assertTrue(start, "if (settings.rampKeyframes) rampTheKeyframes()" in start && "else if (settings.analogReturn) rampTheKeyframes()" in start)
        assertTrue("created.openingKind = nextOpeningKind" in loop)
        assertTrue("the summary goes to the log when the stream stops", "transitions.summary()?.let(log)" in loop)
        assertEquals("only the loop builds the encoder", 1, Regex("""DashEncoder\(""").findAll(loop).count())
    }

    @Test
    fun `the loop built for the return from the analog screen says so, and a reconnection says its own kind first`() {
        assertTrue("live.analogReturnNext = true" in live)
        val new = live.between("fun newLoop(): VideoLoop? {", "return fresh")
        assertTrue(new, new.indexOf("val fresh = VideoLoop(") in 0 until new.indexOf("if (analogReturnNext) fresh.returningFromAnalog()"))
        assertTrue(new, new.indexOf("if (analogReturnNext) fresh.returningFromAnalog()") in 0 until new.indexOf("if (fresh.start())"))
        assertTrue("a reconnection's own kind is kept", "if (session.takeRestream()) videoSettings.copy(rampKeyframes = true) else videoSettings" in new)
    }

    @Test
    fun `the keyframe gate and the 1 s keyframe are as they were - the guard never touches the output or the interval`() {
        val guard = source("dash/video/TransitionGuard.kt")
        assertFalse("the guard knows nothing of the gate or the output", "KeyframeGate" in guard.substringAfter("*/\nclass TransitionGuard") || "RtpOutput" in guard.substringAfter("*/\nclass TransitionGuard"))
        assertFalse("nor of the keyframe interval", "KEY_I_FRAME_INTERVAL" in guard || "iFrameInterval" in guard)
        val gate = source("stream/KeyframeGate.kt")
        assertTrue("the gate opens only with an IDR picture", "val key = isKey && carriesIdr(annexB)" in gate)
        assertTrue("the encoder is still asked for a 1 s interval", "setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, ask.iFrameIntervalSec)" in encoder)
        assertTrue("the gradual refresh is only ever set live, never in the format", "KEY_INTRA_REFRESH_PERIOD" !in encoder)
    }
}
