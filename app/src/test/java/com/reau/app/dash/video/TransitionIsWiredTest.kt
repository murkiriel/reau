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
    fun `an opening with the hard cap has the floor in its format before it is configured`() {
        val once = encoder.between("private fun startOnce(", "private fun announceOpening(")
        assertTrue(once, once.indexOf("val accepts = EncoderKeys.accepts(c)") in 0 until once.indexOf("c.configure("))
        assertTrue(once, "allowFloor && TransitionPolicy.containment(openingKind, accepts) == Containment.HARD_CAP" in once)
        assertTrue(once, once.indexOf("TransitionPolicy.floorFormatKeys().forEach") in 0 until once.indexOf("c.configure("))
        assertTrue("what the codec says is read once per codec started", "EncoderKeys.accepts(c)" in once && "EncoderKeys.defaultQpIMin(c)" in once)
        assertTrue("startOnce never tells the guard: only a prepare that succeeded does", "transitions." !in once)
    }

    @Test
    fun `a codec that fails with the floor is tried again, the same candidate without it, and only then is the floor blamed`() {
        val start = encoder.between("private fun startCodec(", "private fun startOnce(")
        assertTrue(start, "if (!floorInFormat) throw failure" in start)
        assertTrue("the floor's presence in the format is what makes it a suspect", "floorInFormat = floor\n" in encoder.between("private fun startOnce(", "private fun announceOpening("))
        assertTrue(start, start.indexOf("format.removeKey(TransitionPolicy.KEY_QP_I_MIN)") in 0 until start.indexOf("startOnce(name, format, detail, allowFloor = false)"))
        assertTrue("blamed only after the second try went", start.indexOf("floorRefused = true") > start.indexOf("runCatching { startOnce(name, format, detail, allowFloor = false) }.getOrElse { throw failure }"))
        assertTrue("a failure the floor does not explain is thrown as it came", "getOrElse { throw failure }" in start)
        assertEquals("never marked anywhere else", 1, Regex("""floorRefused = true""").findAll(encoder).count())
        val prepare = encoder.between("    fun prepare(", "lastPrepareError = \"tried \"")
        assertTrue("each candidate of the ladder starts with the floor allowed", prepare.indexOf("for (name in names) {\n            floorRefused = false") > 0)
    }

    @Test
    fun `the guard hears of an encoder only when its prepare succeeded, and ignores the keyframes of an older one`() {
        assertEquals("only one place tells the guard", 1, Regex("""transitions\.opened\(""").findAll(encoder).count())
        val announce = encoder.between("private fun announceOpening(", "/** Whether the encoder [name]")
        assertTrue(announce, "guardToken = transitions.opened(" in announce && "TransitionPolicy.sessionLine(" in announce)
        val waits = announce.indexOf("if (waiting) return\n")
        assertTrue("nor of one that is open and has not yet the place of the encoder that runs", waits in 0 until announce.indexOf("transitions.opened("))
        val placed = "fun tookOver() {\n        waiting = false\n        openInfo?.let { announceOpening(it) }\n    }\n"
        assertTrue("it hears of it when the loop gives it the place", placed in announce)
        val prepare = encoder.between("    fun prepare(", "lastPrepareError = \"tried \"")
        assertTrue(prepare, "started.onSuccess" in prepare && prepare.indexOf("openInfo?.let { announceOpening(it) }") > prepare.indexOf("started.onSuccess"))
        assertTrue("a prepare begins with nothing to announce", prepare.indexOf("openInfo = null") in 0 until prepare.indexOf("started.onSuccess"))
        assertTrue("only one built to take another's place waits for it", "        waiting = onlyCodec != null\n" in prepare)
        assertTrue("each keyframe is told with its encoder's token", "transitions.keyframe(SystemClock.elapsedRealtime(), sent, guardToken)" in encoder)
    }

    @Test
    fun `each keyframe out is told to the guard, and the window ends from the loop's poll`() {
        val regulate = encoder.between("private fun regulateKeyframe(", "fun startRamp()")
        assertTrue(regulate, "transitions.keyframe(SystemClock.elapsedRealtime(), sent, guardToken)" in regulate)
        val poll = loop.between("private fun poll()", "val timed = encoded.getOrNull()")
        assertTrue(poll, "encoder?.transitionTick()" in poll)
        assertTrue(encoder, "fun transitionTick()" in encoder && "transitions.tick(" in encoder)
    }

    @Test
    fun `the safety keyframe of a gradual window is asked of the codec from the poll, once and apart from the window's end`() {
        val tick = encoder.between("fun transitionTick() {", "    /**\n     * The end of a window")
        assertTrue(tick, "if (tick.safetyKeyframe) requestSyncFrame()" in tick)
        assertTrue("the line of the log is the guard's, written as the others", "tick.line?.let { com.reau.app.data.RideDiagnostics.log(\"stream\", it) }" in tick)
        assertTrue("asked with no change of the codec's other parameters", "applyActs" !in tick.substringAfter("tick.safetyKeyframe"))
        assertEquals("one place asks it", 1, Regex("""tick\.safetyKeyframe""").findAll(encoder).count())
        assertTrue("the loop's guard is the build's too", Regex("""TransitionGuard\(\)""").findAll(loop).count() == 2 && "safetyAsks" !in loop && "safetyAsks" !in live)
        assertTrue("the encoder's own guard is the build's: a release only logs", "private val transitions: TransitionGuard = TransitionGuard()," in encoder)
    }

    @Test
    fun `the keys go to the codec in one call and the sync frame apart, so a bundle that throws does not lose it`() {
        val apply = encoder.between("private fun applyActs(", "/** Asks the codec for what the others want")
        assertTrue(apply, "TransitionPolicy.parameters(acts, refreshPeriodFrames, transitions.relaxedQp)" in apply)
        assertTrue(apply, "c.setParameters(" in apply && "PARAMETER_KEY_REQUEST_SYNC_FRAME" !in apply)
        assertTrue("the sync frame is its own request, whatever became of the keys", apply.indexOf("if (sync) requestSyncFrame()") > apply.indexOf("c.setParameters("))
        assertTrue("never throws into the frame path", "runCatching" in apply)
        assertTrue("and says whether the keys went", "}.isSuccess" in apply && "return sent" in apply)
    }

    @Test
    fun `the end of a window is tried once more when the codec refuses, and says what the codec echoes of the floor`() {
        val letGo = encoder.between("private fun letGo(", "/**\n     * Sends the keys")
        assertTrue(letGo, "if (!applyActs(acts)) {" in letGo && "applyActs(acts.filter { it != TransitionAct.SYNC_FRAME })" in letGo)
        assertTrue("told", "the codec refused to be let go, tried again" in letGo)
        assertTrue(letGo, "EncoderKeys.echoedInt(codec, TransitionPolicy.KEY_QP_I_MIN)" in letGo && "floor released, asked" in letGo)
        assertTrue("the tick lets go through it", "if (tick.acts.isNotEmpty()) letGo(tick.acts)" in encoder)
    }

    @Test
    fun `a codec that refuses the transition's parameters is taken down one way, and the log says it`() {
        val begin = encoder.between("fun beginTransition(", "private fun rampForTransition(")
        assertTrue(begin, "while (!sent && begun.containment != Containment.NONE && falls++ < MAX_FALLS) {" in begin)
        assertTrue(begin, "begun = transitions.fallback(now)" in begin && "RideDiagnostics.warn(\"stream\", begun.line)" in begin)
        assertTrue("the gradual refresh that took says so", "gradual refresh on, a period of" in begin)
    }

    @Test
    fun `a return of the picture begins no ramp when one began in the last 10 s, and says so`() {
        val ramp = encoder.between("private fun rampForTransition(", "/** Whether the gradual refresh is on now")
        assertTrue(ramp, "if (transitions.rampWanted(now)) {" in ramp && "startRamp()" in ramp && "ramp not begun again" in ramp)
        assertTrue("any ramp counts, the restart's and the stream's own too", "transitions.rampStarted(SystemClock.elapsedRealtime())" in encoder.between("fun startRamp() {", "val change = keyframeCap.startRamp()"))
        assertTrue("the loop's own start ramp counts", "transitions.rampStarted(SystemClock.elapsedRealtime())" in loop.between("private fun rampTheKeyframes() {", "keyframeCap.startRamp()"))
        assertTrue("only the return of the picture is held back, a restart's ramp is not", "if (ramp) rampForTransition(kind, now)" in encoder)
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
        assertTrue("created.openingKind = nextOpeningKind\n        nextOpeningKind = TransitionKind.OPENING" in loop)
        assertTrue("the summary goes to the log when the stream stops", "transitions.summary()?.let(log)" in loop)
        assertEquals("only the loop builds the encoder", 1, Regex("""DashEncoder\(""").findAll(loop).count())
    }

    @Test
    fun `the loop built for the return from the analog screen says so, and a reconnection says its own kind first`() {
        assertTrue("live.analogReturnNext = true" in live)
        assertTrue("the flag is put down whatever happens to the loop being built", "} finally {\n                live.analogReturnNext = false" in live)
        val new = live.between("fun newLoop(turn: Long): VideoLoop? {", "return fresh")
        assertTrue(new, new.indexOf("val fresh = VideoLoop(") in 0 until new.indexOf("if (analogReturnNext) fresh.returningFromAnalog()"))
        assertTrue(new, new.indexOf("if (analogReturnNext) fresh.returningFromAnalog()") in 0 until new.indexOf("if (fresh.start())"))
        assertTrue("a reconnection's own kind is kept", "if (session.takeRestream()) videoSettings.copy(rampKeyframes = true) else videoSettings" in new)
    }

    @Test
    fun `the keyframe gate and the 1 s keyframe are as they were - the guard never touches the output or the interval`() {
        val guard = source("dash/video/TransitionGuard.kt")
        assertFalse("the guard knows nothing of the gate or the output", "KeyframeGate" in guard.substringAfter("class TransitionGuard(") || "RtpOutput" in guard.substringAfter("class TransitionGuard("))
        assertFalse("nor of the keyframe interval", "KEY_I_FRAME_INTERVAL" in guard || "iFrameInterval" in guard)
        val gate = source("stream/KeyframeGate.kt")
        assertTrue("the gate opens only with an IDR picture", "val key = isKey && carriesIdr(annexB)" in gate)
        assertTrue("the encoder is still asked for a 1 s interval", "setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, ask.iFrameIntervalSec)" in encoder)
        assertTrue("the gradual refresh is only ever set live, never in the format", "KEY_INTRA_REFRESH_PERIOD" !in encoder)
    }
}
