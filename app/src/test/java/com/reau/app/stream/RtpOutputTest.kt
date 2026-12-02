package com.reau.app.stream

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The way out of the encoder: gate, NAL processing, RTP. Fed with hand-made encoder buffers, so what a real
 * encoder happens to do (answer a keyframe request at once, always open with a keyframe) cannot hide a hole.
 *
 * Written after the code it tests: the logic was first inside VideoLoop, where six mutations of it survived the
 * emulator tests for exactly that reason.
 */
class RtpOutputTest {
    private val packets = mutableListOf<ByteArray>()
    private val encoder = Any()
    private val output = RtpOutput { packets += it }.also { it.switchTo(encoder) }

    private val config = bytes(0, 0, 0, 1, 0x67, 0x42, 0xC0, 0x29, 0x11, 0, 0, 0, 1, 0x68, 0x22)
    private val idr = bytes(0, 0, 0, 1, 0x65, 0x33, 0x34)
    private fun pFrame(marker: Int) = bytes(0, 0, 0, 1, 0x41, marker)

    /** First payload byte of each packet: the NAL header. */
    private fun sentNalHeaders() = packets.map { it[12].toInt() and 0xFF }

    private fun timestamp(packet: ByteArray) = (0..3).fold(0L) { acc, i -> (acc shl 8) or (packet[4 + i].toLong() and 0xFF) }

    @Test
    fun `nothing reaches the dash before a keyframe, and the keyframe goes with its parameter sets in one unit`() {
        output.onEncoded(encoder, pFrame(1), isKey = false, ptsMs = 0)
        output.onEncoded(encoder, config, isKey = false, ptsMs = 0)
        output.onEncoded(encoder, pFrame(2), isKey = false, ptsMs = 62)
        assertEquals("frames before the keyframe are held back, the parameter sets are only kept", 0, packets.size)

        output.onEncoded(encoder, idr, isKey = true, ptsMs = 124)
        assertEquals(1, packets.size)
        val unit = packets.single().drop(12).map { it.toInt() and 0xFF }
        // SPS (constraint byte rewritten to 00 for the dash) + start code + PPS + start code + IDR.
        assertEquals(listOf(0x67, 0x42, 0x00, 0x29, 0x11, 0, 0, 0, 1, 0x68, 0x22, 0, 0, 0, 1, 0x65, 0x33, 0x34), unit)

        output.onEncoded(encoder, pFrame(3), isKey = false, ptsMs = 186)
        assertEquals(listOf(0x67, 0x41), sentNalHeaders())
        assertEquals(2, output.heldBack)
    }

    @Test
    fun `holding the output drops every frame until the next keyframe`() {
        output.onEncoded(encoder, config, isKey = false, ptsMs = 0)
        output.onEncoded(encoder, idr, isKey = true, ptsMs = 0)
        output.onEncoded(encoder, pFrame(1), isKey = false, ptsMs = 62)
        assertEquals(2, packets.size)

        output.holdUntilKeyframe()
        output.onEncoded(encoder, pFrame(2), isKey = false, ptsMs = 124)
        output.onEncoded(encoder, pFrame(3), isKey = false, ptsMs = 186)
        assertEquals("held back", 2, packets.size)
        output.onEncoded(encoder, idr, isKey = true, ptsMs = 248)
        output.onEncoded(encoder, pFrame(4), isKey = false, ptsMs = 310)
        assertEquals(listOf(0x67, 0x41, 0x67, 0x41), sentNalHeaders())
        assertEquals(2, output.heldBack)
    }

    @Test
    fun `after a switch only the new encoder is heard, from its first keyframe on`() {
        output.onEncoded(encoder, config, isKey = false, ptsMs = 0)
        output.onEncoded(encoder, idr, isKey = true, ptsMs = 0)
        val fresh = Any()
        output.switchTo(fresh)

        output.onEncoded(encoder, pFrame(1), isKey = false, ptsMs = 62) // the old encoder's last frame, still in flight
        output.onEncoded(encoder, idr, isKey = true, ptsMs = 124) // even a keyframe of the old one
        output.onEncoded(fresh, pFrame(2), isKey = false, ptsMs = 186) // the new one, before its keyframe
        assertEquals("nothing of these may go out", 1, packets.size)

        output.onEncoded(fresh, config, isKey = false, ptsMs = 186)
        output.onEncoded(fresh, idr, isKey = true, ptsMs = 248)
        output.onEncoded(fresh, pFrame(3), isKey = false, ptsMs = 310)
        assertEquals(listOf(0x67, 0x67, 0x41), sentNalHeaders())
    }

    @Test
    fun `with no encoder switched in nothing goes out`() {
        val idle = RtpOutput { packets += it }
        idle.onEncoded(encoder, config, isKey = false, ptsMs = 0)
        idle.onEncoded(encoder, idr, isKey = true, ptsMs = 0)
        assertEquals(0, packets.size)
    }

    @Test
    fun `every packet carries the time its frame was stamped with, on the 90 kHz clock`() {
        output.onEncoded(encoder, config, isKey = false, ptsMs = 0)
        output.onEncoded(encoder, idr, isKey = true, ptsMs = 1_000)
        output.onEncoded(encoder, pFrame(1), isKey = false, ptsMs = 1_062)
        // A frame too large for one packet: all its fragments share one time.
        output.onEncoded(encoder, bytes(0, 0, 0, 1, 0x41) + ByteArray(3_000) { 0x55 }, isKey = false, ptsMs = 1_124)

        val times = packets.map { timestamp(it) }
        assertTrue("the large frame must have been fragmented, got ${packets.size} packets", packets.size >= 5)
        assertEquals(62L * 90, (times[1] - times[0]) and 0xFFFFFFFFL)
        assertEquals(62L * 90, (times[2] - times[1]) and 0xFFFFFFFFL)
        assertEquals("fragments of one frame", setOf(times[2]), times.drop(2).toSet())
    }

    @Test
    fun `frames and bytes are counted as they go out, parameter sets and held frames are not`() {
        output.onEncoded(encoder, pFrame(1), isKey = false, ptsMs = 0) // held back
        output.onEncoded(encoder, config, isKey = false, ptsMs = 0) // not a frame
        output.onEncoded(encoder, idr, isKey = true, ptsMs = 0)
        output.onEncoded(encoder, pFrame(2), isKey = false, ptsMs = 62)
        assertEquals(
            RtpOutput.Counts(frames = 2, bytes = (idr.size + pFrame(2).size).toLong(), keyframes = 1, keyBytesMax = idr.size, keyPacketsMax = 1),
            output.takeCounts(),
        )
        assertEquals("the count starts again", RtpOutput.Counts(0, 0), output.takeCounts())
    }

    @Test
    fun `each keyframe that goes out is told with its bytes and its packets, the other frames and the held ones are not`() {
        val told = mutableListOf<Pair<Int, Int>>()
        val tellingOutput = RtpOutput(onKeyframe = { size, count -> told += size to count }) { packets += it }.also { it.switchTo(encoder) }
        tellingOutput.onEncoded(encoder, pFrame(1), isKey = false, ptsMs = 0) // held back
        tellingOutput.onEncoded(encoder, config, isKey = false, ptsMs = 0)
        tellingOutput.onEncoded(encoder, idr, isKey = true, ptsMs = 62)
        tellingOutput.onEncoded(encoder, pFrame(2), isKey = false, ptsMs = 124)
        val big = bytes(0, 0, 0, 1, 0x65) + ByteArray(3_000) { 0x55 }
        tellingOutput.onEncoded(encoder, big, isKey = true, ptsMs = 186)

        assertEquals(2, told.size)
        assertEquals(idr.size to 1, told[0])
        assertEquals(big.size, told[1].first)
        assertTrue("a keyframe too large for one packet is told with its packets: ${told[1]}", told[1].second >= 3)
    }

    @Test
    fun `a keyframe is announced before its packets go out and its end after, the other frames and the parameter sets are not`() {
        val events = mutableListOf<String>()
        val announcing = RtpOutput(
            onKeyframe = { _, _ -> events += "end" },
            onKeyframeStart = { events += "start" },
        ) { events += "rtp" }.also { it.switchTo(encoder) }
        announcing.onEncoded(encoder, config, isKey = false, ptsMs = 0)
        announcing.onEncoded(encoder, idr, isKey = true, ptsMs = 62)
        announcing.onEncoded(encoder, pFrame(2), isKey = false, ptsMs = 124)

        assertEquals(listOf("start", "rtp", "end", "rtp"), events)
    }

    @Test
    fun `each frame that goes out is told with its bytes, packets, key flag and the longest gap between its packets, the held ones and the parameter sets are not`() {
        val told = mutableListOf<List<Any>>()
        // Each packet reads the clock once: the first two packets of the big keyframe 4 ms apart (the longest gap), the next ones 1 ms after each other.
        var reads = 0
        val clock = { (if (reads++ == 0) 1L else 3L + reads) * 1_000_000L }
        val telling = RtpOutput(
            onFrame = { size, count, key, gap -> told += listOf(size, count, key, gap) },
            nanoTime = clock,
        ) { packets += it }.also { it.switchTo(encoder) }
        telling.onEncoded(encoder, pFrame(1), isKey = false, ptsMs = 0) // held back
        telling.onEncoded(encoder, config, isKey = false, ptsMs = 0) // not a frame
        val big = bytes(0, 0, 0, 1, 0x65) + ByteArray(3_000) { 0x55 }
        telling.onEncoded(encoder, big, isKey = true, ptsMs = 62)
        telling.onEncoded(encoder, pFrame(2), isKey = false, ptsMs = 124)

        assertEquals(2, told.size)
        assertEquals(big.size, told[0][0])
        assertEquals("the packets of the frame, not of the one after", packets.size - 1, told[0][1])
        assertTrue(packets.size >= 4)
        assertEquals(true, told[0][2])
        assertEquals("the gap is between the packets of one frame, not from the frame before", 4_000_000L, told[0][3])
        assertEquals("a frame of one packet has no gap", listOf(pFrame(2).size, 1, false, 0L), told[1])
    }

    @Test
    fun `the clock of the gaps is read before each packet goes out, so the gap is the one between two sends and the output waits for nothing`() {
        // 26/11/2026 (it was a source test of FineTailIsWiredTest): each read of the clock counts, and a send says how many reads came before it. A clock read after the
        // send would say 0, 1, 2... here, and the gap of a packet would be the time of the send before it.
        var reads = 0
        val readsAtSend = mutableListOf<Int>()
        val clock = { ++reads * 1_000_000L }
        val told = mutableListOf<Long>()
        val timed = RtpOutput(onFrame = { _, _, _, gap -> told += gap }, nanoTime = clock) { readsAtSend += reads }.also { it.switchTo(encoder) }
        timed.onEncoded(encoder, config, isKey = false, ptsMs = 0)
        timed.onEncoded(encoder, bytes(0, 0, 0, 1, 0x65) + ByteArray(3_000) { 0x55 }, isKey = true, ptsMs = 62)
        assertTrue("a keyframe of 3 000 bytes takes several packets: $readsAtSend", readsAtSend.size >= 3)
        assertEquals("the n-th packet goes out after n reads", (1..readsAtSend.size).toList(), readsAtSend)
        assertEquals("each read is a step of the clock, so the longest gap is the step", listOf(1_000_000L), told)
        assertEquals("the clock was read once for each packet and for nothing else", readsAtSend.size, reads)
    }

    // ── the tap (the recording of what is sent) ────────────────────────────────────────────────────────────

    @Test
    fun `the tap gets exactly the units that went to the dash, each with its frame's time`() {
        val tapped = mutableListOf<Triple<List<Int>, Boolean, Long>>()
        val tap = { nal: ByteArray, isKey: Boolean, ptsMs: Long ->
            tapped += Triple(nal.map { it.toInt() and 0xFF }, isKey, ptsMs)
            Unit
        }
        val tappedOutput = RtpOutput(tap) { packets += it }.also { it.switchTo(encoder) }

        tappedOutput.onEncoded(encoder, pFrame(1), isKey = false, ptsMs = 0) // held back: not sent, not tapped
        tappedOutput.onEncoded(encoder, config, isKey = false, ptsMs = 0) // kept for the keyframe: not a unit of its own
        tappedOutput.onEncoded(encoder, idr, isKey = true, ptsMs = 124)
        tappedOutput.onEncoded(encoder, pFrame(2), isKey = false, ptsMs = 186)

        assertEquals(
            listOf(
                Triple(listOf(0x67, 0x42, 0x00, 0x29, 0x11, 0, 0, 0, 1, 0x68, 0x22, 0, 0, 0, 1, 0x65, 0x33, 0x34), true, 124L),
                Triple(listOf(0x41, 2), false, 186L),
            ),
            tapped,
        )
        assertEquals(2, packets.size)
    }

    @Test
    fun `a unit whose send failed is not tapped`() {
        val tapped = mutableListOf<Long>()
        val failing = RtpOutput(tap = { _, _, ptsMs -> tapped += ptsMs }) { error("the dash socket is gone") }.also { it.switchTo(encoder) }
        failing.onEncoded(encoder, config, isKey = false, ptsMs = 0)
        val failure = runCatching { failing.onEncoded(encoder, idr, isKey = true, ptsMs = 0) }.exceptionOrNull()

        assertTrue("the failure must reach the caller (the encoder's output thread reports it), got $failure", failure is IllegalStateException)
        assertEquals(emptyList<Long>(), tapped)
    }

    @Test
    fun `a keyframe with no parameter sets before it is withheld, and the frames after it wait for the next keyframe`() {
        output.onEncoded(encoder, idr, isKey = true, ptsMs = 0)
        output.onEncoded(encoder, pFrame(1), isKey = false, ptsMs = 62)
        assertEquals(0, packets.size)
        assertEquals(1, output.idrWithheld)
        assertEquals(0, output.takeCounts().frames)

        output.onEncoded(encoder, config, isKey = false, ptsMs = 124)
        output.onEncoded(encoder, idr, isKey = true, ptsMs = 124)
        assertEquals(1, packets.size)
        assertEquals(1, output.idrWithheld)
    }

    // ── a withheld keyframe asks for a new one ─────────────────────────────────────────────────────────────────

    @Test
    fun `a keyframe withheld for lack of parameter sets wants a new keyframe, once`() {
        assertFalse("nothing was withheld yet", output.takeKeyframeWanted())

        output.onEncoded(encoder, idr, isKey = true, ptsMs = 0)
        assertEquals(1, output.idrWithheld)
        assertTrue("the dash waits for a picture: a keyframe is wanted now", output.takeKeyframeWanted())
        assertFalse("taken: the answer starts again", output.takeKeyframeWanted())
    }

    @Test
    fun `a keyframe that went out, or frames held back before one, want nothing`() {
        output.onEncoded(encoder, pFrame(1), isKey = false, ptsMs = 0)
        output.onEncoded(encoder, config, isKey = false, ptsMs = 0)
        output.onEncoded(encoder, idr, isKey = true, ptsMs = 0)
        output.holdUntilKeyframe()
        output.onEncoded(encoder, pFrame(2), isKey = false, ptsMs = 62)

        assertEquals(0, output.idrWithheld)
        assertFalse(output.takeKeyframeWanted())
    }

    @Test
    fun `a new encoder forgets the keyframe the old one left wanted`() {
        output.onEncoded(encoder, idr, isKey = true, ptsMs = 0)
        output.switchTo(Any())
        assertFalse(output.takeKeyframeWanted())
    }

    // ── the keyframe as a burst: how big, in bytes and in packets ───────────────────────────────────────────

    @Test
    fun `the biggest keyframe of the window is counted in bytes and packets, then the count starts again`() {
        val big = ByteArray(5 + 3_000) { 1 }.also { it[0] = 0; it[1] = 0; it[2] = 0; it[3] = 1; it[4] = 0x65 } // 00 00 00 01 65 + 3000 bytes: three packets
        output.onEncoded(encoder, config, isKey = false, ptsMs = 0)
        output.onEncoded(encoder, big, isKey = true, ptsMs = 0)
        output.onEncoded(encoder, pFrame(1), isKey = false, ptsMs = 62)
        output.onEncoded(encoder, idr, isKey = true, ptsMs = 124)
        val counts = output.takeCounts()
        assertEquals(2, counts.keyframes)
        assertEquals(big.size, counts.keyBytesMax)
        assertEquals("the SPS and PPS ride in the keyframe's own unit: its bundle is 3000 + about 20 bytes, three packets", 3, counts.keyPacketsMax)
        val again = output.takeCounts()
        assertEquals(listOf(0, 0, 0), listOf(again.keyframes, again.keyBytesMax, again.keyPacketsMax))
    }

    // ── the lines of the stream's SPS and shape (26/11/2026) ───────────────────────────────────────────────

    @Test
    fun `the SPS of the encoder is written once, as it came and as it goes, and again only for an SPS that is another`() {
        val written = mutableListOf<String>()
        val logging = RtpOutput(log = { written += it }) { packets += it }.also { it.switchTo(encoder) }
        logging.onEncoded(encoder, config, isKey = false, ptsMs = 0)
        logging.onEncoded(encoder, idr, isKey = true, ptsMs = 0)
        logging.onEncoded(encoder, config, isKey = false, ptsMs = 1_000)
        logging.onEncoded(encoder, idr, isKey = true, ptsMs = 1_000)
        assertEquals(listOf("encoder sps: profile=Baseline(66) level=4.1 constraints=0xC0; original=67 42 C0 29 11; sent=67 42 00 29 11"), written)

        val fresh = Any()
        logging.switchTo(fresh)
        logging.onEncoded(fresh, bytes(0, 0, 0, 1, 0x67, 0x42, 0x80, 0x1F, 0x22, 0, 0, 0, 1, 0x68, 0x22), isKey = false, ptsMs = 2_000)
        logging.onEncoded(fresh, idr, isKey = true, ptsMs = 2_000)
        assertEquals("a rebuilt encoder with another SPS says it", 2, written.size)
        assertEquals("encoder sps: profile=Baseline(66) level=3.1 constraints=0x80; original=67 42 80 1F 22; sent=67 42 00 29 22", written[1])
    }

    @Test
    fun `the shape line counts the frames that went out, the keyframes with their packets and the slices of a buffer`() {
        val clock = longArrayOf(0)
        val shaped = RtpOutput(clockMs = { clock[0] }) { packets += it }.also { it.switchTo(encoder) }
        assertEquals("no frame yet", null, shaped.shapeLine())
        shaped.onEncoded(encoder, config, isKey = false, ptsMs = 0)
        shaped.onEncoded(encoder, pFrame(1), isKey = false, ptsMs = 0) // held back: not a frame
        shaped.onEncoded(encoder, bytes(0, 0, 0, 1, 0x65) + ByteArray(3_000) { 0x55 }, isKey = true, ptsMs = 0)
        clock[0] = 250
        shaped.onEncoded(encoder, bytes(0, 0, 0, 1, 0x41, 1, 0, 0, 0, 1, 0x41, 2), isKey = false, ptsMs = 250) // two slices
        val line = shaped.shapeLine()!!
        assertTrue(line, line.startsWith("video shape: frames=2 keyframes=1 keybytes avg=3005 max=3005 keypackets avg=3.0 max=3 slices=2 multi=1/2 peak1s="))
    }

    @Test
    fun `the shape line comes by itself every 5 minutes of stream, written to the ride log`() {
        val written = mutableListOf<String>()
        val clock = longArrayOf(0)
        val logging = RtpOutput(clockMs = { clock[0] }, log = { written += it }) { packets += it }.also { it.switchTo(encoder) }
        logging.onEncoded(encoder, config, isKey = false, ptsMs = 0)
        logging.onEncoded(encoder, idr, isKey = true, ptsMs = 0)
        clock[0] = 299_999
        logging.onEncoded(encoder, pFrame(1), isKey = false, ptsMs = 1)
        assertEquals(listOf(true), written.map { it.startsWith("encoder sps:") })
        clock[0] = 300_000
        logging.onEncoded(encoder, pFrame(2), isKey = false, ptsMs = 2)
        assertTrue(written.toString(), written.size == 2 && written[1].startsWith("video shape: frames=3 keyframes=1 "))
    }

    // A MediaTek SPS (16 bits of frame number, gaps allowed) and slices numbered by hand: an IDR, then P frames of the frame number n.
    private val mtkConfig = bytes(0, 0, 0, 1, 0x67, 0x42, 0x00, 0x29, 0x8D, 0x6A, 0x08, 0x42, 0x7A, 0x6A, 0x0A, 0x02, 0x0A, 0x0F, 0x08, 0x84, 0x6A, 0, 0, 0, 1, 0x68, 0x22)
    private val numberedIdr = bytes(0, 0, 0, 1, 0x65, 0x88, 0x80, 0x00, 0x40)
    private fun numbered(n: Int) = bytes(0, 0, 0, 1, 0x41, 0xE0 or (n shr 11), (n shr 3) and 0xFF, ((n and 7) shl 5) or 0x10)

    @Test
    fun `a debug build says the SPS fields and the frame number gaps, in the shape line and in the total`() {
        val written = mutableListOf<String>()
        val watched = RtpOutput(log = { written += it }, watchFrameNums = true) { packets += it }.also { it.switchTo(encoder) }
        watched.onEncoded(encoder, mtkConfig, isKey = false, ptsMs = 0)
        watched.onEncoded(encoder, numberedIdr, isKey = true, ptsMs = 0)
        watched.onEncoded(encoder, numbered(1), isKey = false, ptsMs = 1)
        watched.onEncoded(encoder, numbered(2), isKey = false, ptsMs = 2)
        assertEquals("frame_num gaps=0", watched.frameNumGaps())
        watched.onEncoded(encoder, numbered(5), isKey = false, ptsMs = 3)
        assertEquals("frame_num gaps=1", watched.frameNumGaps())
        assertTrue(written.toString(), "sps: log2_max_frame_num=16 poc_type=2 num_ref_frames=1 gaps_allowed=1" in written)
        assertTrue(written.toString(), written.any { it.startsWith("frame_num gap: 2 -> 5 (2 missing) in a P frame, ") && it.endsWith(" s into the stream, gaps_allowed=1") })
        assertTrue(watched.shapeLine()!!, watched.shapeLine()!!.endsWith(" frame_num gaps=1"))
    }

    @Test
    fun `a release watches no frame numbers and its lines are what they were`() {
        val written = mutableListOf<String>()
        val bare = RtpOutput(log = { written += it }, watchFrameNums = false) { packets += it }.also { it.switchTo(encoder) }
        bare.onEncoded(encoder, mtkConfig, isKey = false, ptsMs = 0)
        bare.onEncoded(encoder, numberedIdr, isKey = true, ptsMs = 0)
        bare.onEncoded(encoder, numbered(9), isKey = false, ptsMs = 1)
        assertNull(bare.frameNumGaps())
        assertFalse(bare.shapeLine()!!, "frame_num" in bare.shapeLine()!!)
        assertTrue(written.toString(), written.none { "frame_num" in it || it.startsWith("sps:") })
    }

    private fun bytes(vararg values: Int) = ByteArray(values.size) { values[it].toByte() }
}
