// Copied from open-headunit (AGPL-3.0): app/src/test/java/com/andrerinas/openheadunit/decoder/video/VideoFragmentAssemblerTest.kt, commit 93c065dd.
// Changes: package only.
package com.reau.app.aa

import com.reau.app.aa.VideoFragmentAssembler.Action
import com.reau.app.aa.VideoFragmentAssembler.Anomaly
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The transition table for video fragment reassembly.
 *
 * Issue #219 - the melting/smearing picture - is what reaching the codec with something that is not
 * a whole access unit looks like, and the three ways the stream can produce that are all in here.
 * The case worth naming is `a first fragment with no start code`: it used to leave the run open and
 * silently assemble the frame without its own beginning.
 */
class VideoFragmentAssemblerTest {

    private val single = VideoFragmentAssembler.FLAG_SINGLE
    private val first = VideoFragmentAssembler.FLAG_FIRST
    private val middle = VideoFragmentAssembler.FLAG_MIDDLE
    private val last = VideoFragmentAssembler.FLAG_LAST

    private val atTimestamp = VideoFragmentAssembler.OFFSET_TIMESTAMP_INDICATION
    private val atMedia = VideoFragmentAssembler.OFFSET_MEDIA_INDICATION

    /** A message whose payload begins at offset 10. */
    private fun VideoFragmentAssembler.timestampIndication(flags: Int) =
        onMessage(flags, payloadStartsAt10 = true, payloadStartsAt2 = false)

    /** A message whose payload begins at offset 2. */
    private fun VideoFragmentAssembler.mediaIndication(flags: Int) =
        onMessage(flags, payloadStartsAt10 = false, payloadStartsAt2 = true)

    /** A continuation fragment: no start code is expected anywhere in it. */
    private fun VideoFragmentAssembler.continuation(flags: Int) =
        onMessage(flags, payloadStartsAt10 = false, payloadStartsAt2 = false)

    // ---- the happy paths ----

    @Test
    fun `a complete frame decodes from the timestamp offset`() {
        val a = VideoFragmentAssembler()
        val d = a.timestampIndication(single)
        assertEquals(Action.DecodeWhole(atTimestamp), d.action)
        assertNull(d.anomaly)
        assertFalse("a single-message frame opens no run", a.isAssembling)
    }

    @Test
    fun `the timestamp offset wins when both offsets look like a start code`() {
        // Offset 2 can hold a false positive because a media indication and a timestamp indication
        // are the same message with different headers. 10 is checked first, as it always was.
        val d = VideoFragmentAssembler().onMessage(single, payloadStartsAt10 = true, payloadStartsAt2 = true)
        assertEquals(Action.DecodeWhole(atTimestamp), d.action)
    }

    @Test
    fun `a complete frame decodes from the media offset when there is nothing at ten`() {
        assertEquals(Action.DecodeWhole(atMedia), VideoFragmentAssembler().mediaIndication(single).action)
    }

    @Test
    fun `a two-fragment frame assembles and decodes`() {
        val a = VideoFragmentAssembler()
        assertEquals(Action.BeginAssembly(atTimestamp), a.timestampIndication(first).action)
        assertTrue(a.isAssembling)
        assertEquals(Action.AppendAndDecode, a.continuation(last).action)
        assertFalse("the run closes on its last fragment", a.isAssembling)
        assertFalse(a.hasAnomalies())
    }

    @Test
    fun `a long frame appends every middle fragment`() {
        val a = VideoFragmentAssembler()
        a.mediaIndication(first)
        repeat(5) { assertEquals(Action.Append, a.continuation(middle).action) }
        assertEquals(Action.AppendAndDecode, a.continuation(last).action)
        assertFalse(a.hasAnomalies())
    }

    @Test
    fun `back to back frames leave no state behind`() {
        val a = VideoFragmentAssembler()
        repeat(3) {
            a.timestampIndication(first)
            a.continuation(middle)
            assertEquals(Action.AppendAndDecode, a.continuation(last).action)
        }
        assertFalse(a.hasAnomalies())
        assertFalse(a.isFrameCorrupt)
    }

    // ---- truncation: a run that never gets its last fragment ----

    @Test
    fun `a first fragment during an open run reports the previous frame truncated`() {
        val a = VideoFragmentAssembler()
        a.timestampIndication(first)
        val d = a.timestampIndication(first)
        assertEquals(Anomaly.TRUNCATED_PREVIOUS, d.anomaly)
        assertEquals("the new frame still starts normally", Action.BeginAssembly(atTimestamp), d.action)
        assertTrue("and its run is open", a.isAssembling)
        assertFalse("the new frame is not itself corrupt", a.isFrameCorrupt)
    }

    @Test
    fun `a complete frame during an open run reports the previous frame truncated`() {
        val a = VideoFragmentAssembler()
        a.mediaIndication(first)
        val d = a.timestampIndication(single)
        assertEquals(Anomaly.TRUNCATED_PREVIOUS, d.anomaly)
        assertEquals(Action.DecodeWhole(atTimestamp), d.action)
        assertFalse(a.isAssembling)
    }

    @Test
    fun `a middle fragment does not itself count as truncation`() {
        val a = VideoFragmentAssembler()
        a.timestampIndication(first)
        assertNull(a.continuation(middle).anomaly)
    }

    // ---- orphans: a fragment with no run open ----

    @Test
    fun `a middle fragment with no run open is an orphan and is discarded`() {
        val a = VideoFragmentAssembler()
        val d = a.continuation(middle)
        assertEquals(Anomaly.ORPHANED_FRAGMENT, d.anomaly)
        assertEquals(Action.Discard(consumed = true), d.action)
        assertTrue(a.isFrameCorrupt)
    }

    @Test
    fun `a last fragment with no run open is an orphan and closes nothing`() {
        val a = VideoFragmentAssembler()
        val d = a.continuation(last)
        assertEquals(Anomaly.ORPHANED_FRAGMENT, d.anomaly)
        assertEquals(Action.Discard(consumed = true), d.action)
        assertFalse(a.isAssembling)
    }

    @Test
    fun `the rest of a corrupt frame is discarded, and the next frame recovers`() {
        val a = VideoFragmentAssembler()
        a.continuation(middle) // orphan, marks the frame corrupt
        assertEquals(Action.Discard(consumed = true), a.continuation(middle).action)
        assertEquals(Action.Discard(consumed = true), a.continuation(last).action)

        val recovered = a.timestampIndication(first)
        assertEquals(Action.BeginAssembly(atTimestamp), recovered.action)
        assertFalse("a new frame clears the mark", a.isFrameCorrupt)
        assertEquals(Action.AppendAndDecode, a.continuation(last).action)
    }

    // ---- the silent hole this class was extracted to close ----

    @Test
    fun `a first fragment with no start code is discarded, not assembled headless`() {
        val a = VideoFragmentAssembler()
        val d = a.continuation(first)

        assertEquals(Anomaly.HEADLESS_FIRST_FRAGMENT, d.anomaly)
        assertEquals(Action.Discard(consumed = false), d.action)
        assertFalse("the run must stay closed, or the followers get assembled without it", a.isAssembling)
        assertTrue(a.isFrameCorrupt)
    }

    @Test
    fun `the followers of a headless first fragment never reach the decoder`() {
        // The whole point. Before this class, these three appended into the reassembly buffer and
        // the 10 handed the codec an access unit missing its own first fragment, with nothing
        // logged. Now each is an orphan and each is discarded.
        val a = VideoFragmentAssembler()
        a.continuation(first)
        for (flags in listOf(middle, middle, last)) {
            val d = a.continuation(flags)
            assertEquals("flag $flags must not be appended", Action.Discard(consumed = true), d.action)
            assertEquals("flag $flags must be reported", Anomaly.ORPHANED_FRAGMENT, d.anomaly)
        }
    }

    @Test
    fun `a headless first fragment does not consume the message`() {
        // Preserved from the original: process() returned false here, which is what decides whether
        // a media ack goes out and whether the other channel handlers get a look.
        val a = VideoFragmentAssembler()
        assertEquals(Action.Discard(consumed = false), a.continuation(first).action)
    }

    @Test
    fun `a complete frame with no start code is dropped without asking for a keyframe`() {
        // Small ones are control traffic on the video channel, not lost picture - len=4 and len=6
        // arrive at session start on real units. No anomaly, so no keyframe request during setup.
        val a = VideoFragmentAssembler()
        val d = a.continuation(single)
        assertEquals(Action.Discard(consumed = false), d.action)
        assertNull(d.anomaly)
        assertFalse(a.hasAnomalies())
    }

    // ---- overflow, and the counters ----

    @Test
    fun `overflow marks the frame corrupt so the rest of it is skipped`() {
        val a = VideoFragmentAssembler()
        a.timestampIndication(first)
        assertEquals(Anomaly.OVERFLOW, a.onOverflow())
        assertTrue(a.isFrameCorrupt)
        assertEquals(Action.Discard(consumed = true), a.continuation(middle).action)
        assertEquals(Action.Discard(consumed = true), a.continuation(last).action)
    }

    @Test
    fun `every anomaly is counted and the counters reset independently of the state`() {
        val a = VideoFragmentAssembler()
        a.continuation(middle)      // orphan
        a.continuation(first)       // headless
        a.timestampIndication(first)
        a.timestampIndication(first) // truncated
        a.onOverflow()

        assertEquals(1, a.countOf(Anomaly.ORPHANED_FRAGMENT))
        assertEquals(1, a.countOf(Anomaly.HEADLESS_FIRST_FRAGMENT))
        assertEquals(1, a.countOf(Anomaly.TRUNCATED_PREVIOUS))
        assertEquals(1, a.countOf(Anomaly.OVERFLOW))
        assertTrue(a.hasAnomalies())

        a.resetCounts()
        assertFalse(a.hasAnomalies())
        assertTrue("resetCounts must not reopen or close the run", a.isAssembling)
    }

    @Test
    fun `a headless first fragment during an open run counts both anomalies`() {
        val a = VideoFragmentAssembler()
        a.timestampIndication(first)
        val d = a.continuation(first)
        assertEquals("the caller is told about the one that decides the action", Anomaly.HEADLESS_FIRST_FRAGMENT, d.anomaly)
        assertEquals(1, a.countOf(Anomaly.TRUNCATED_PREVIOUS))
        assertEquals(1, a.countOf(Anomaly.HEADLESS_FIRST_FRAGMENT))
    }

    @Test
    fun `reset returns the machine to its start state`() {
        val a = VideoFragmentAssembler()
        a.timestampIndication(first)
        a.onOverflow()
        a.reset()
        assertFalse(a.isAssembling)
        assertFalse(a.isFrameCorrupt)
        assertFalse(a.hasAnomalies())
        assertEquals("a 10 after a reset is an orphan, not a completion", Anomaly.ORPHANED_FRAGMENT, a.continuation(last).anomaly)
    }

    // ---- flags that are not video payload ----

    @Test
    fun `an unhandled flag is passed on without touching the run`() {
        val a = VideoFragmentAssembler()
        a.timestampIndication(first)
        val d = a.onMessage(0, payloadStartsAt10 = false, payloadStartsAt2 = false)
        assertEquals(Action.Discard(consumed = false), d.action)
        assertNull(d.anomaly)
        assertTrue("an unrelated flag must not close an open run", a.isAssembling)
        assertFalse(a.hasAnomalies())
    }

    // ---- the type of the message says which offset counts ----

    private val data = VideoFragmentAssembler.TYPE_MEDIA_DATA
    private val config = VideoFragmentAssembler.TYPE_CODEC_CONFIG

    @Test
    fun `a codec configuration with a start code at both offsets is read from 2`() {
        // An SPS of four bytes puts the PPS's start code at offset 10 of the configuration.
        for (flags in intArrayOf(single, first)) {
            val d = VideoFragmentAssembler().onMessage(flags, payloadStartsAt10 = true, payloadStartsAt2 = true, messageType = config)
            val expected = if (flags == single) Action.DecodeWhole(atMedia) else Action.BeginAssembly(atMedia)
            assertEquals("flags $flags", expected, d.action)
        }
    }

    @Test
    fun `a codec configuration with a start code only at 10 is still read from 10, as before`() {
        for (flags in intArrayOf(single, first)) {
            val d = VideoFragmentAssembler().onMessage(flags, payloadStartsAt10 = true, payloadStartsAt2 = false, messageType = config)
            val expected = if (flags == single) Action.DecodeWhole(atTimestamp) else Action.BeginAssembly(atTimestamp)
            assertEquals("flags $flags", expected, d.action)
        }
    }

    @Test
    fun `media data with a start code at both offsets is read from 10, as always`() {
        for (flags in intArrayOf(single, first)) {
            val d = VideoFragmentAssembler().onMessage(flags, payloadStartsAt10 = true, payloadStartsAt2 = true, messageType = data)
            val expected = if (flags == single) Action.DecodeWhole(atTimestamp) else Action.BeginAssembly(atTimestamp)
            assertEquals("flags $flags", expected, d.action)
        }
    }

    @Test
    fun `media data with a start code only at 2 is still read from 2, as before`() {
        for (flags in intArrayOf(single, first)) {
            val d = VideoFragmentAssembler().onMessage(flags, payloadStartsAt10 = false, payloadStartsAt2 = true, messageType = data)
            val expected = if (flags == single) Action.DecodeWhole(atMedia) else Action.BeginAssembly(atMedia)
            assertEquals("flags $flags", expected, d.action)
        }
    }

    @Test
    fun `with no start code at either offset a message is dropped whatever its type`() {
        for (type in intArrayOf(data, config, VideoFragmentAssembler.TYPE_UNKNOWN)) {
            assertEquals(Action.Discard(consumed = false), VideoFragmentAssembler().onMessage(single, false, false, type).action)
            val f = VideoFragmentAssembler()
            assertEquals(Anomaly.HEADLESS_FIRST_FRAGMENT, f.onMessage(first, false, false, type).anomaly)
            assertFalse(f.isAssembling)
        }
    }

    @Test
    fun `a type that is neither media data nor configuration keeps the order of 10 then 2`() {
        for (type in intArrayOf(VideoFragmentAssembler.TYPE_UNKNOWN, 0x8000, 0x8001, 2)) {
            val both = VideoFragmentAssembler().onMessage(single, true, true, type)
            assertEquals("type $type, both", Action.DecodeWhole(atTimestamp), both.action)
            val only2 = VideoFragmentAssembler().onMessage(single, false, true, type)
            assertEquals("type $type, only 2", Action.DecodeWhole(atMedia), only2.action)
            val only10 = VideoFragmentAssembler().onMessage(single, true, false, type)
            assertEquals("type $type, only 10", Action.DecodeWhole(atTimestamp), only10.action)
        }
    }

    @Test
    fun `the type does not matter to a middle or last piece`() {
        for (type in intArrayOf(data, config, VideoFragmentAssembler.TYPE_UNKNOWN)) {
            val a = VideoFragmentAssembler()
            a.onMessage(first, true, false, data)
            assertEquals(Action.Append, a.onMessage(middle, false, false, type).action)
            assertEquals(Action.AppendAndDecode, a.onMessage(last, false, false, type).action)
        }
    }
}

/**
 * The predicate the transport demux asks on the read thread, before it hands a message to the video
 * thread. It has to agree with what [VideoFragmentAssembler.onMessage] would consume, or control
 * traffic on the video channel stops reaching the control path and a sink never gets set up.
 */
class VideoFragmentAssemblerPayloadTest {

    private fun consumes(flags: Int, at10: Boolean, at2: Boolean, type: Int = VideoFragmentAssembler.TYPE_UNKNOWN): Boolean {
        val decision = VideoFragmentAssembler().onMessage(flags, at10, at2, type)
        val action = decision.action
        return if (action is VideoFragmentAssembler.Action.Discard) action.consumed else true
    }

    @Test
    fun `a payload message is one a fresh assembler would consume`() {
        // A fresh assembler is the read thread's view: it has no run state and neither does the
        // predicate. Middle and last fragments are excluded because on a fresh assembler they are
        // orphans, which the predicate deliberately still routes to the video thread.
        for (flags in intArrayOf(VideoFragmentAssembler.FLAG_SINGLE, VideoFragmentAssembler.FLAG_FIRST)) {
            for (at10 in booleanArrayOf(true, false)) {
                for (at2 in booleanArrayOf(true, false)) {
                    assertEquals(
                        "flags $flags at10=$at10 at2=$at2",
                        consumes(flags, at10, at2),
                        VideoFragmentAssembler.isPayload(flags, at10, at2)
                    )
                }
            }
        }
    }

    @Test
    fun `a payload message is one a fresh assembler would consume, whatever its type`() {
        val types = intArrayOf(VideoFragmentAssembler.TYPE_MEDIA_DATA, VideoFragmentAssembler.TYPE_CODEC_CONFIG, 0x8000)
        for (type in types) for (flags in intArrayOf(VideoFragmentAssembler.FLAG_SINGLE, VideoFragmentAssembler.FLAG_FIRST)) {
            for (at10 in booleanArrayOf(true, false)) for (at2 in booleanArrayOf(true, false)) {
                assertEquals(
                    "type $type flags $flags at10=$at10 at2=$at2",
                    consumes(flags, at10, at2, type),
                    VideoFragmentAssembler.isPayload(flags, at10, at2)
                )
            }
        }
    }

    @Test
    fun `a continuation fragment is always picture`() {
        assertTrue(VideoFragmentAssembler.isPayload(VideoFragmentAssembler.FLAG_MIDDLE, false, false))
        assertTrue(VideoFragmentAssembler.isPayload(VideoFragmentAssembler.FLAG_LAST, false, false))
    }

    @Test
    fun `control traffic on the video channel is not picture`() {
        // A Media Sink Setup arrives here as a single message with no start code. Answering true
        // would send it to the video thread and never set the sink up.
        assertFalse(VideoFragmentAssembler.isPayload(VideoFragmentAssembler.FLAG_SINGLE, false, false))
        assertFalse(VideoFragmentAssembler.isPayload(0, false, false))
        assertFalse(VideoFragmentAssembler.isPayload(7, true, true))
    }
}
