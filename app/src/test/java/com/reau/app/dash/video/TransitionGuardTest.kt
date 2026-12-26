package com.reau.app.dash.video

import android.os.Build
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * R01, the contained transitions (the owner's decision of 06/12/2026): a keyframe has its cap ([KeyframeCap.CAP_BYTES]), and where the picture changes all at once (the return from Android Auto's black
 * screen, from the analog screen, the reconnection, the opening of the stream) the big keyframe must not come out: the gradual refresh inside a stream already open where the codec accepts it,
 * a floor under the keyframe's quantiser where it takes `qp-bounds`, nothing else of the codec otherwise. This is the pure part of it, with no codec: which strategy a codec gets, what each
 * window asks of it and when, and what the ride log writes.
 */
class TransitionGuardTest {
    // The lines of the guard are written for a cap of 50 kB here; the app's own is [KeyframeCap.CAP_BYTES].
    private val CAP = 50_000

    private val both = CodecAccepts(intraRefresh = true, qpBounds = true)
    private val refreshOnly = CodecAccepts(intraRefresh = true, qpBounds = false)
    private val boundsOnly = CodecAccepts(intraRefresh = false, qpBounds = true)
    private val neither = CodecAccepts.NONE

    /** A guard of an encoder that just opened (its stream not open yet: no keyframe out) on a codec that accepts [accepts]. */
    private fun guard(accepts: CodecAccepts, safetyAsks: Boolean = true) = TransitionGuard(capBytes = CAP, safetyAsks = safetyAsks).also {
        it.opened(TransitionKind.OPENING, TransitionPolicy.containment(TransitionKind.OPENING, accepts), accepts, TransitionPolicy.QP_I_MIN_RELAXED, 0)
    }

    /** A guard whose stream is open: its opening and first keyframe went by. */
    private fun open(accepts: CodecAccepts, safetyAsks: Boolean = true): TransitionGuard = guard(accepts, safetyAsks).also {
        it.keyframe(100, 9_000)
        it.tick(10_000)
    }

    @Test
    fun `the strategy of each kind comes from what the codec accepts, the gradual one only inside an open stream`() {
        for (kind in TransitionKind.entries) {
            assertEquals("$kind both", if (kind.inStream) Containment.GRADUAL else Containment.HARD_CAP, TransitionPolicy.containment(kind, both))
            assertEquals("$kind refresh only", if (kind.inStream) Containment.GRADUAL else Containment.NONE, TransitionPolicy.containment(kind, refreshOnly))
            assertEquals("$kind bounds only", Containment.HARD_CAP, TransitionPolicy.containment(kind, boundsOnly))
            assertEquals("$kind neither", Containment.NONE, TransitionPolicy.containment(kind, neither))
        }
    }

    @Test
    fun `only the return from the black screen is inside a stream, the opening, the reconnection and the analog return are not`() {
        assertEquals(listOf(TransitionKind.BLACK_SCREEN_RETURN), TransitionKind.entries.filter { it.inStream })
    }

    @Test
    fun `a stream whose first keyframe has not gone out is not open - its picture's return is not gradual`() {
        assertEquals(Containment.HARD_CAP, TransitionPolicy.containment(TransitionKind.BLACK_SCREEN_RETURN, both, streamOpen = false))
        assertEquals(Containment.GRADUAL, TransitionPolicy.containment(TransitionKind.BLACK_SCREEN_RETURN, both, streamOpen = true))
        val g = TransitionGuard(capBytes = CAP)
        g.opened(TransitionKind.ANALOG_RETURN, Containment.HARD_CAP, both, 10, 0)
        val begun = g.begin(TransitionKind.BLACK_SCREEN_RETURN, 50)
        assertEquals("the analog return's own focus-back must not take the opening's floor off", Containment.HARD_CAP, begun.containment)
        assertEquals(emptyList<TransitionAct>(), begun.acts)
        assertFalse(g.gradualOn)
    }

    @Test
    fun `the black screen's return on a codec with the refresh turns it on and asks for no keyframe`() {
        val g = open(both)
        val begun = g.begin(TransitionKind.BLACK_SCREEN_RETURN, 20_000)
        assertEquals(Containment.GRADUAL, begun.containment)
        assertEquals("the refresh runs under the floor where the codec takes both", listOf(TransitionAct.REFRESH_ON, TransitionAct.QP_FLOOR_ON), begun.acts)
        assertFalse("no big keyframe is asked for", begun.askSync)
        assertTrue(g.gradualOn)
        val alone = open(refreshOnly).begin(TransitionKind.BLACK_SCREEN_RETURN, 20_000)
        assertEquals("with no bounds, the refresh alone", listOf(TransitionAct.REFRESH_ON), alone.acts)
    }

    @Test
    fun `the black screen's return on a codec with only the bounds puts the floor up and still asks for the keyframe`() {
        val begun = open(boundsOnly).begin(TransitionKind.BLACK_SCREEN_RETURN, 20_000)
        assertEquals(Containment.HARD_CAP, begun.containment)
        assertEquals(listOf(TransitionAct.QP_FLOOR_ON), begun.acts)
        assertTrue(begun.askSync)
    }

    @Test
    fun `on a codec with neither nothing is asked of it and the keyframe is asked for as before`() {
        val begun = open(neither).begin(TransitionKind.BLACK_SCREEN_RETURN, 20_000)
        assertEquals(Containment.NONE, begun.containment)
        assertEquals(emptyList<TransitionAct>(), begun.acts)
        assertTrue(begun.askSync)
    }

    @Test
    fun `the window ends after its time - the floor goes back, or the refresh goes off with one sync frame`() {
        val floor = open(boundsOnly)
        floor.begin(TransitionKind.BLACK_SCREEN_RETURN, 20_000)
        assertEquals(emptyList<TransitionAct>(), floor.tick(20_000 + TransitionPolicy.WINDOW_MS - 1).acts)
        assertEquals(listOf(TransitionAct.QP_FLOOR_OFF), floor.tick(20_000 + TransitionPolicy.WINDOW_MS).acts)
        assertEquals("and only once", emptyList<TransitionAct>(), floor.tick(30_000).acts)

        val gradual = open(both)
        gradual.begin(TransitionKind.BLACK_SCREEN_RETURN, 20_000)
        assertEquals(emptyList<TransitionAct>(), gradual.tick(21_000).acts)
        val end = gradual.tick(20_000 + TransitionPolicy.WINDOW_MS)
        assertEquals(listOf(TransitionAct.REFRESH_OFF, TransitionAct.QP_FLOOR_OFF, TransitionAct.SYNC_FRAME), end.acts)
        val refreshAlone = open(refreshOnly)
        refreshAlone.begin(TransitionKind.BLACK_SCREEN_RETURN, 20_000)
        assertEquals(listOf(TransitionAct.REFRESH_OFF, TransitionAct.SYNC_FRAME), refreshAlone.tick(22_500).acts)
        assertNotNull(end.line)
        assertFalse(gradual.gradualOn)
    }

    @Test
    fun `a restart in the middle of the gradual refresh turns it off before the keyframe the restart needs, and never turns it on`() {
        val g = open(both)
        g.begin(TransitionKind.BLACK_SCREEN_RETURN, 20_000)
        val restart = g.begin(TransitionKind.RECONNECTION, 20_500)
        assertEquals(Containment.HARD_CAP, restart.containment)
        assertEquals("the refresh is off, the floor that was under it stays", listOf(TransitionAct.REFRESH_OFF), restart.acts)
        assertFalse(restart.askSync) // the caller of a restart asks for its keyframe itself
        assertFalse(g.gradualOn)
        val noFloor = open(refreshOnly)
        noFloor.begin(TransitionKind.BLACK_SCREEN_RETURN, 20_000)
        assertEquals(listOf(TransitionAct.REFRESH_OFF), noFloor.begin(TransitionKind.RECONNECTION, 20_100).acts)
    }

    @Test
    fun `the opening never gets the refresh, whatever the codec says, and its floor window starts at the first keyframe`() {
        val g = guard(both)
        assertFalse(g.gradualOn)
        // However long the first picture takes to exist, the floor stays up until its keyframe is out and the window has run.
        assertEquals(emptyList<TransitionAct>(), g.tick(60_000).acts)
        g.keyframe(61_000, 20_000)
        assertEquals(emptyList<TransitionAct>(), g.tick(61_000 + TransitionPolicy.WINDOW_MS - 1).acts)
        assertEquals(listOf(TransitionAct.QP_FLOOR_OFF), g.tick(61_000 + TransitionPolicy.WINDOW_MS).acts)
    }

    @Test
    fun `an opening on a codec without the bounds has no window at all`() {
        val g = guard(refreshOnly)
        g.keyframe(100, 12_000)
        assertEquals(emptyList<TransitionAct>(), g.tick(100_000).acts)
    }

    @Test
    fun `a second begin with the same strategy keeps what is up and starts the window again`() {
        val g = open(boundsOnly)
        g.begin(TransitionKind.BLACK_SCREEN_RETURN, 20_000)
        val again = g.begin(TransitionKind.RECONNECTION, 21_000)
        assertEquals(emptyList<TransitionAct>(), again.acts)
        assertEquals(emptyList<TransitionAct>(), g.tick(20_000 + TransitionPolicy.WINDOW_MS).acts)
        assertEquals(listOf(TransitionAct.QP_FLOOR_OFF), g.tick(21_000 + TransitionPolicy.WINDOW_MS).acts)
    }

    @Test
    fun `the first keyframe after a transition says its size against the cap, once, and the next ones say nothing`() {
        val g = open(boundsOnly)
        g.begin(TransitionKind.BLACK_SCREEN_RETURN, 20_000)
        val line = g.keyframe(20_500, 21_345).line
        assertEquals("transition keyframe: black screen return, hard cap: 21345 B (cap 50000 B)", line)
        assertNull(g.keyframe(21_500, 8_000).line)
        g.begin(TransitionKind.RECONNECTION, 40_000)
        assertEquals("transition keyframe: reconnection, hard cap: 52000 B (cap 50000 B), OVER the cap", g.keyframe(40_100, 52_000).line)
    }

    @Test
    fun `the summary counts each kind and the keyframes of the transitions against the cap`() {
        val g = TransitionGuard(capBytes = CAP)
        assertNull(g.summary())
        g.opened(TransitionKind.ANALOG_RETURN, Containment.HARD_CAP, boundsOnly, 10, 0)
        g.keyframe(100, 30_000)
        g.tick(10_000)
        g.begin(TransitionKind.BLACK_SCREEN_RETURN, 20_000)
        g.keyframe(20_300, 55_000)
        g.begin(TransitionKind.BLACK_SCREEN_RETURN, 40_000)
        g.keyframe(40_300, 9_000)
        assertEquals(
            "transitions: opening 0, reconnection 0, analog return 1, black screen return 2; keyframes of the transitions seen 3, largest 55000 B, over the 50000 B cap 1",
            g.summary(),
        )
    }

    @Test
    fun `the parameters of each act, and the sync frame only where it is an act`() {
        val (on, onSync) = TransitionPolicy.parameters(listOf(TransitionAct.QP_FLOOR_ON), 6)
        assertEquals(mapOf("video-qp-i-min" to 30), on)
        assertFalse(onSync)
        val (off, _) = TransitionPolicy.parameters(listOf(TransitionAct.QP_FLOOR_OFF), 6)
        assertEquals(mapOf("video-qp-i-min" to 10), off)
        val (refresh, _) = TransitionPolicy.parameters(listOf(TransitionAct.REFRESH_ON), 6)
        assertEquals(mapOf("intra-refresh-period" to 6), refresh)
        val (end, endSync) = TransitionPolicy.parameters(listOf(TransitionAct.REFRESH_OFF, TransitionAct.SYNC_FRAME), 6)
        assertEquals(mapOf("intra-refresh-period" to 0), end)
        assertTrue(endSync)
        assertEquals("a period is never under one frame", 1, TransitionPolicy.parameters(listOf(TransitionAct.REFRESH_ON), 0).first.getValue("intra-refresh-period"))
    }

    @Test
    fun `the floor is a real quantiser and leaves the usual range alone`() {
        assertTrue(TransitionPolicy.QP_I_MIN_FLOOR in 1..51)
        assertTrue(TransitionPolicy.QP_I_MIN_RELAXED < TransitionPolicy.QP_I_MIN_FLOOR)
        assertEquals(mapOf("video-qp-i-min" to TransitionPolicy.QP_I_MIN_FLOOR), TransitionPolicy.floorFormatKeys())
        assertEquals("the key is the framework's own, written out for the minimum API", android.media.MediaFormat.KEY_VIDEO_QP_I_MIN, TransitionPolicy.KEY_QP_I_MIN)
    }

    @Test
    fun `the window is 2 5 s and the floor 30, the numbers the log and the changelog speak of`() {
        assertEquals(2_500L, TransitionPolicy.WINDOW_MS)
        assertEquals(30, TransitionPolicy.QP_I_MIN_FLOOR)
        assertEquals(10, TransitionPolicy.QP_I_MIN_RELAXED)
    }

    @Test
    fun `the guard's own cap is the regulator's, 16 kB`() {
        assertEquals(16_000, KeyframeCap.CAP_BYTES)
        val g = TransitionGuard()
        g.opened(TransitionKind.OPENING, Containment.NONE, CodecAccepts.NONE, 10, 0)
        assertTrue(g.keyframe(100, 16_001).line.orEmpty().endsWith("(cap 16000 B), OVER the cap"))
    }

    @Test
    fun `what a codec accepts - qp-bounds only from API 31, and an answer that is missing is a no`() {
        assertEquals(CodecAccepts(intraRefresh = true, qpBounds = true), EncoderKeys.acceptsFrom(Build.VERSION_CODES.S, true, true))
        assertEquals(CodecAccepts(intraRefresh = true, qpBounds = false), EncoderKeys.acceptsFrom(Build.VERSION_CODES.R, true, true))
        assertEquals(CodecAccepts.NONE, EncoderKeys.acceptsFrom(Build.VERSION_CODES.S, null, null))
        assertEquals(CodecAccepts.NONE, EncoderKeys.acceptsFrom(Build.VERSION_CODES.S, false, false))
    }

    @Test
    fun `the ride log's line says what the codec accepted and what each kind gets, in every build`() {
        assertEquals(
            "transition containment: c2.qti.avc.encoder accepts qp-bounds=yes intra-refresh=no; black screen return: hard cap; " +
                "opening, reconnection, analog return: hard cap (floor echoed by the codec: no); opening kind: reconnection",
            TransitionPolicy.sessionLine("c2.qti.avc.encoder", boundsOnly, TransitionKind.RECONNECTION, floorEchoed = false),
        )
        assertEquals(
            "transition containment: c2.android.avc.encoder accepts qp-bounds=no intra-refresh=no; black screen return: none; " +
                "opening, reconnection, analog return: none; opening kind: opening",
            TransitionPolicy.sessionLine("c2.android.avc.encoder", neither, TransitionKind.OPENING, floorEchoed = null),
        )
        assertTrue(TransitionPolicy.sessionLine("x", both, TransitionKind.OPENING, null).contains("black screen return: gradual refresh under the floor; opening, reconnection, analog return: hard cap"))
        assertTrue(TransitionPolicy.sessionLine("x", refreshOnly, TransitionKind.OPENING, null).contains("black screen return: gradual refresh; opening, reconnection, analog return: none"))
    }

    @Test
    fun `after a restart the stream is not open until its keyframe - a picture's return in that gap is not gradual`() {
        val g = open(both)
        g.begin(TransitionKind.RECONNECTION, 20_000)
        val early = g.begin(TransitionKind.BLACK_SCREEN_RETURN, 20_100)
        assertEquals(Containment.HARD_CAP, early.containment)
        assertFalse(g.gradualOn)
        g.keyframe(20_300, 9_000)
        assertEquals("with the keyframe out the stream is open again", Containment.GRADUAL, g.begin(TransitionKind.BLACK_SCREEN_RETURN, 25_000).containment)
    }

    @Test
    fun `a new opening closes the stream again, and the opening's own floor is not undone by a return that comes at once`() {
        val g = open(both)
        g.opened(TransitionKind.ANALOG_RETURN, Containment.HARD_CAP, both, 10, 30_000)
        val begun = g.begin(TransitionKind.BLACK_SCREEN_RETURN, 30_050)
        assertEquals(Containment.HARD_CAP, begun.containment)
        assertEquals(emptyList<TransitionAct>(), begun.acts)
    }

    @Test
    fun `the kind of a stream's opening - a reconnection first, then the return from the analog screen, else a plain opening`() {
        val s = com.reau.app.stream.VideoLoop.Settings()
        assertEquals(TransitionKind.OPENING, s.openingKind)
        assertEquals(TransitionKind.RECONNECTION, s.copy(rampKeyframes = true).openingKind)
        assertEquals(TransitionKind.ANALOG_RETURN, s.copy(analogReturn = true).openingKind)
        assertEquals(TransitionKind.RECONNECTION, s.copy(rampKeyframes = true, analogReturn = true).openingKind)
    }

    @Test
    fun `a keyframe of exactly the cap is not over it, one byte more is`() {
        val g = open(boundsOnly)
        g.begin(TransitionKind.BLACK_SCREEN_RETURN, 20_000)
        assertEquals("transition keyframe: black screen return, hard cap: 50000 B (cap 50000 B)", g.keyframe(20_100, 50_000).line)
        g.begin(TransitionKind.BLACK_SCREEN_RETURN, 40_000)
        assertEquals("transition keyframe: black screen return, hard cap: 50001 B (cap 50000 B), OVER the cap", g.keyframe(40_100, 50_001).line)
        assertTrue("only the second is counted over the cap", g.summary()!!.endsWith("over the 50000 B cap 1"))
    }

    // ---- M1: the ramp is not begun again by a run of returns

    @Test
    fun `a return of the picture begins a ramp only when none began in the last 10 s, whoever began it`() {
        val g = open(boundsOnly)
        assertTrue("none yet", g.rampWanted(1_000))
        assertNull(g.sinceRampMs(1_000))
        g.rampStarted(20_000)
        assertFalse(g.rampWanted(20_000))
        assertFalse(g.rampWanted(29_999))
        assertTrue("at exactly the quiet time it may begin again", g.rampWanted(30_000))
        assertEquals(4_200L, g.sinceRampMs(24_200))
        assertEquals(10_000L, TransitionPolicy.RAMP_QUIET_MS)
    }

    // ---- M2: a codec that refuses the gradual refresh is taken down one way, and its keyframe is asked for

    @Test
    fun `a codec that refuses the refresh goes to the hard cap where it takes the bounds, and the keyframe is asked for`() {
        val g = open(both)
        assertEquals(listOf(TransitionAct.REFRESH_ON, TransitionAct.QP_FLOOR_ON), g.begin(TransitionKind.BLACK_SCREEN_RETURN, 20_000).acts)
        assertTrue(g.gradualOn)
        val fell = g.fallback(20_000)
        assertEquals(Containment.HARD_CAP, fell.containment)
        assertEquals("nothing of the refused bundle is taken as in force, so the floor is asked again alone", listOf(TransitionAct.QP_FLOOR_ON), fell.acts)
        assertTrue("the keyframe the gradual way had swallowed is asked for", fell.askSync)
        assertFalse("the loop's own keyframe request is no longer swallowed", g.gradualOn)
        assertTrue(fell.line, "refused by the codec" in fell.line)
        assertEquals("and it is not tried again in this stream", Containment.HARD_CAP, g.begin(TransitionKind.BLACK_SCREEN_RETURN, 30_000).containment)
    }

    @Test
    fun `a codec with only the refresh that refuses it, or one that refuses the floor, goes to none, and a new encoder is asked again`() {
        val g = open(refreshOnly)
        g.begin(TransitionKind.BLACK_SCREEN_RETURN, 20_000)
        val fell = g.fallback(20_000)
        assertEquals(Containment.NONE, fell.containment)
        assertEquals(emptyList<TransitionAct>(), fell.acts)
        assertTrue(fell.askSync)
        assertFalse(g.gradualOn)

        val bounds = open(boundsOnly)
        bounds.begin(TransitionKind.BLACK_SCREEN_RETURN, 20_000)
        assertEquals(Containment.NONE, bounds.fallback(20_000).containment)
        assertEquals("a floor that was refused is not asked again", Containment.NONE, bounds.begin(TransitionKind.BLACK_SCREEN_RETURN, 30_000).containment)
        bounds.opened(TransitionKind.RECONNECTION, Containment.HARD_CAP, boundsOnly, 10, 40_000)
        bounds.keyframe(40_100, 9_000)
        assertEquals("another encoder is another codec: it is asked again", Containment.HARD_CAP, bounds.begin(TransitionKind.BLACK_SCREEN_RETURN, 50_000).containment)
    }

    @Test
    fun `a restart whose floor is refused is not the gradual way's business - it falls to none and asks no more than it did`() {
        val g = open(boundsOnly)
        val restart = g.begin(TransitionKind.RECONNECTION, 20_000)
        assertEquals(Containment.HARD_CAP, restart.containment)
        val fell = g.fallback(20_000)
        assertEquals(Containment.NONE, fell.containment)
        assertFalse("the restart's caller asks for its own keyframe", fell.askSync)
    }

    // ---- B2: only the encoder that opened last counts

    @Test
    fun `the keyframes of an older encoder, still running while a new one is prepared, are not counted and do not start the new one's window`() {
        val g = TransitionGuard(capBytes = CAP)
        val old = g.opened(TransitionKind.OPENING, Containment.HARD_CAP, boundsOnly, 10, 0)
        val fresh = g.opened(TransitionKind.OPENING, Containment.HARD_CAP, boundsOnly, 10, 1_000)
        assertTrue(fresh != old)
        assertNull(g.keyframe(1_100, 12_000, from = old).line)
        assertEquals("the new encoder's floor has not begun its window", emptyList<TransitionAct>(), g.tick(60_000).acts)
        assertEquals("transition keyframe: opening, hard cap: 9000 B (cap 50000 B)", g.keyframe(61_000, 9_000, from = fresh).line)
        assertEquals(listOf(TransitionAct.QP_FLOOR_OFF), g.tick(63_500).acts)
    }

    // ---- M3: what the floor goes back to

    @Test
    fun `the floor goes back to the codec's own default when it says one under the floor, else to 10`() {
        assertEquals(10, TransitionPolicy.relaxedQp(null))
        assertEquals(8, TransitionPolicy.relaxedQp(8))
        assertEquals(0, TransitionPolicy.relaxedQp(0))
        assertEquals("a default at or over the floor would not be a release", 10, TransitionPolicy.relaxedQp(30))
        assertEquals(10, TransitionPolicy.relaxedQp(-1))
        val g = TransitionGuard(capBytes = CAP)
        g.opened(TransitionKind.OPENING, Containment.HARD_CAP, boundsOnly, 8, 0)
        assertEquals(8, g.relaxedQp)
        assertEquals(mapOf("video-qp-i-min" to 8), TransitionPolicy.parameters(listOf(TransitionAct.QP_FLOOR_OFF), 6, g.relaxedQp).first)
    }

    // ---- R01, the safety keyframe of the gradual window

    private val safetyLine = "transition: gradual refresh brought no whole picture in 1000 ms, safety keyframe asked"

    @Test
    fun `the safety is a second, well inside the window`() {
        assertEquals(1_000L, TransitionPolicy.SAFETY_KEYFRAME_MS)
        assertTrue(TransitionPolicy.SAFETY_KEYFRAME_MS < TransitionPolicy.WINDOW_MS)
    }

    @Test
    fun `a gradual window with no keyframe out for a second asks for one, once, and says so`() {
        val g = open(both)
        val begun = g.begin(TransitionKind.BLACK_SCREEN_RETURN, 20_000)
        assertEquals(Containment.GRADUAL, begun.containment)
        val early = g.tick(20_000 + TransitionPolicy.SAFETY_KEYFRAME_MS - 1)
        assertFalse("not before the second", early.safetyKeyframe)
        assertNull(early.line)
        val safe = g.tick(20_000 + TransitionPolicy.SAFETY_KEYFRAME_MS)
        assertTrue(safe.safetyKeyframe)
        assertEquals(safetyLine, safe.line)
        assertEquals("the refresh stays on: nothing is asked of the parameters", emptyList<TransitionAct>(), safe.acts)
        assertTrue(g.gradualOn)
        for (at in listOf(21_001L, 21_250L, 21_900L, 22_499L)) {
            val again = g.tick(at)
            assertFalse("not again in the same window ($at)", again.safetyKeyframe)
            assertNull(again.line)
        }
        val end = g.tick(20_000 + TransitionPolicy.WINDOW_MS)
        assertFalse(end.safetyKeyframe)
        assertEquals("the window still ends as before, with its own sync frame", listOf(TransitionAct.REFRESH_OFF, TransitionAct.QP_FLOOR_OFF, TransitionAct.SYNC_FRAME), end.acts)
    }

    @Test
    fun `a keyframe that went out inside the window is a whole picture, so the gradual refresh that does its work asks for nothing more`() {
        val g = open(refreshOnly)
        g.begin(TransitionKind.BLACK_SCREEN_RETURN, 20_000)
        assertNotNull(g.keyframe(20_300, 4_000).line)
        for (at in 20_500L..22_400L step 100) {
            val tick = g.tick(at)
            assertFalse("no safety keyframe at $at", tick.safetyKeyframe)
            assertNull(tick.line)
        }
        val end = g.tick(22_500)
        assertEquals("the window ends as before", listOf(TransitionAct.REFRESH_OFF, TransitionAct.SYNC_FRAME), end.acts)
        assertFalse(end.safetyKeyframe)
    }

    @Test
    fun `the keyframes of before the window, and of an older encoder, are not the window's whole picture`() {
        val g = open(both)
        g.begin(TransitionKind.BLACK_SCREEN_RETURN, 20_000)
        // The one of open() was at 100 ms, before the window; one of an encoder that is no longer the guard's is ignored.
        val stale = g.keyframe(20_400, 4_000, from = 0)
        assertNull(stale.line)
        assertTrue(g.tick(21_000).safetyKeyframe)
    }

    @Test
    fun `a new window has its own second, and a window that is not gradual has none`() {
        val g = open(both)
        g.begin(TransitionKind.BLACK_SCREEN_RETURN, 20_000)
        assertTrue(g.tick(21_000).safetyKeyframe)
        g.begin(TransitionKind.BLACK_SCREEN_RETURN, 30_000)
        assertFalse(g.tick(30_999).safetyKeyframe)
        assertTrue("the second window asks once more", g.tick(31_000).safetyKeyframe)

        val floor = open(boundsOnly)
        floor.begin(TransitionKind.BLACK_SCREEN_RETURN, 20_000)
        assertFalse("the hard cap has its keyframe asked by the loop already", floor.tick(21_500).safetyKeyframe)
        val none = open(neither)
        none.begin(TransitionKind.BLACK_SCREEN_RETURN, 20_000)
        assertFalse(none.tick(21_500).safetyKeyframe)
        val restart = open(both)
        restart.begin(TransitionKind.BLACK_SCREEN_RETURN, 20_000)
        restart.begin(TransitionKind.RECONNECTION, 20_400)
        assertFalse("a restart ended the refresh: its own keyframe is the loop's", restart.tick(21_500).safetyKeyframe)
    }

    @Test
    fun `a codec that refused the refresh is taken down and gets no safety`() {
        val g = open(both)
        g.begin(TransitionKind.BLACK_SCREEN_RETURN, 20_000)
        val fell = g.fallback(20_010)
        assertEquals(Containment.HARD_CAP, fell.containment)
        assertFalse(g.tick(21_100).safetyKeyframe)
    }

    @Test
    fun `a poll that comes only after the window's end ends it and asks nothing more`() {
        val g = open(both)
        g.begin(TransitionKind.BLACK_SCREEN_RETURN, 20_000)
        val late = g.tick(23_000)
        assertFalse(late.safetyKeyframe)
        assertTrue(TransitionAct.SYNC_FRAME in late.acts)
        assertFalse(g.tick(24_000).safetyKeyframe)
    }

    @Test
    fun `in a release the safety asks for nothing and only writes that it would have, once per window`() {
        val g = open(both, safetyAsks = false)
        g.begin(TransitionKind.BLACK_SCREEN_RETURN, 20_000)
        assertNull(g.tick(20_999).line)
        val seen = g.tick(21_000)
        assertFalse("no keyframe is asked in a release", seen.safetyKeyframe)
        assertEquals(emptyList<TransitionAct>(), seen.acts)
        assertEquals("transition: gradual refresh brought no whole picture in 1000 ms, safety keyframe would be asked (debug build only)", seen.line)
        for (at in listOf(21_250L, 22_000L, 22_499L)) {
            val again = g.tick(at)
            assertFalse(again.safetyKeyframe)
            assertNull("said once per window ($at)", again.line)
        }
        val end = g.tick(22_500)
        assertEquals("the window ends as before", listOf(TransitionAct.REFRESH_OFF, TransitionAct.QP_FLOOR_OFF, TransitionAct.SYNC_FRAME), end.acts)
        assertFalse(end.safetyKeyframe)
        g.begin(TransitionKind.BLACK_SCREEN_RETURN, 30_000)
        assertTrue("a new window says it again", g.tick(31_000).line != null)
    }

    @Test
    fun `in a release a keyframe in the window says nothing and the other windows say nothing`() {
        val g = open(refreshOnly, safetyAsks = false)
        g.begin(TransitionKind.BLACK_SCREEN_RETURN, 20_000)
        g.keyframe(20_300, 4_000)
        for (at in 20_500L..22_400L step 100) {
            assertNull(g.tick(at).line)
            assertFalse(g.tick(at).safetyKeyframe)
        }
        val floor = open(boundsOnly, safetyAsks = false)
        floor.begin(TransitionKind.BLACK_SCREEN_RETURN, 20_000)
        assertNull(floor.tick(21_500).line)
    }

    @Test
    fun `the safety asks only in the test build by default`() {
        val source = java.io.File("src/main/java/com/reau/app/dash/video/TransitionGuard.kt").readText()
        assertTrue("private val safetyAsks: Boolean = com.reau.app.BuildConfig.DEBUG," in source)
        assertEquals("the one place that asks, and it is the flag", 1, Regex("safetyKeyframe = ").findAll(source).count())
        assertTrue("safetyKeyframe = safetyAsks" in source)
    }
}
