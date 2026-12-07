package com.reau.app.dash.video

import android.os.Build
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * R01, the contained transitions (the owner's decision of 06/12/2026): the cap of a keyframe stays at 50 kB, and where the picture changes all at once (the return from Android Auto's black
 * screen, from the analog screen, the reconnection, the opening of the stream) the big keyframe must not come out: the gradual refresh inside a stream already open where the codec accepts it,
 * a floor under the keyframe's quantiser where it takes `qp-bounds`, nothing else of the codec otherwise. This is the pure part of it, with no codec: which strategy a codec gets, what each
 * window asks of it and when, and what the ride log writes.
 */
class TransitionGuardTest {
    private val both = CodecAccepts(intraRefresh = true, qpBounds = true)
    private val refreshOnly = CodecAccepts(intraRefresh = true, qpBounds = false)
    private val boundsOnly = CodecAccepts(intraRefresh = false, qpBounds = true)
    private val neither = CodecAccepts.NONE

    private fun guard(accepts: CodecAccepts) = TransitionGuard().also { it.accepts = accepts }

    /** A guard whose stream is open: its opening and first keyframe went by. */
    private fun open(accepts: CodecAccepts): TransitionGuard = guard(accepts).also {
        it.opened(TransitionKind.OPENING, TransitionPolicy.containment(TransitionKind.OPENING, accepts), 0)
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
        val g = guard(both)
        g.opened(TransitionKind.ANALOG_RETURN, Containment.HARD_CAP, 0)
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
        assertEquals(listOf(TransitionAct.REFRESH_ON), begun.acts)
        assertFalse("no big keyframe is asked for", begun.askSync)
        assertTrue(g.gradualOn)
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
        assertEquals(listOf(TransitionAct.REFRESH_OFF, TransitionAct.SYNC_FRAME), end.acts)
        assertNotNull(end.line)
        assertFalse(gradual.gradualOn)
    }

    @Test
    fun `a restart in the middle of the gradual refresh turns it off before the keyframe the restart needs, and never turns it on`() {
        val g = open(both)
        g.begin(TransitionKind.BLACK_SCREEN_RETURN, 20_000)
        val restart = g.begin(TransitionKind.RECONNECTION, 20_500)
        assertEquals(Containment.HARD_CAP, restart.containment)
        assertEquals("the refresh is off first, then the floor is up", listOf(TransitionAct.REFRESH_OFF, TransitionAct.QP_FLOOR_ON), restart.acts)
        assertFalse(restart.askSync) // the caller of a restart asks for its keyframe itself
        assertFalse(g.gradualOn)
        val noFloor = open(refreshOnly)
        noFloor.begin(TransitionKind.BLACK_SCREEN_RETURN, 20_000)
        assertEquals(listOf(TransitionAct.REFRESH_OFF), noFloor.begin(TransitionKind.RECONNECTION, 20_100).acts)
    }

    @Test
    fun `the opening never gets the refresh, whatever the codec says, and its floor window starts at the first keyframe`() {
        val g = guard(both)
        g.opened(TransitionKind.OPENING, TransitionPolicy.containment(TransitionKind.OPENING, both), 0)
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
        g.opened(TransitionKind.OPENING, TransitionPolicy.containment(TransitionKind.OPENING, refreshOnly), 0)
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
        val g = guard(boundsOnly)
        assertNull(g.summary())
        g.opened(TransitionKind.ANALOG_RETURN, Containment.HARD_CAP, 0)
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
    fun `the cap stays at 50 kB`() {
        assertEquals(50_000, KeyframeCap.CAP_BYTES)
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
        assertTrue(TransitionPolicy.sessionLine("x", both, TransitionKind.OPENING, null).contains("black screen return: gradual refresh; opening, reconnection, analog return: hard cap"))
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
        g.opened(TransitionKind.ANALOG_RETURN, Containment.HARD_CAP, 30_000)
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
}
