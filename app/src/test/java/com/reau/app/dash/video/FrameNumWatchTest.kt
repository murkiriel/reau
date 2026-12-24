package com.reau.app.dash.video

import com.reau.app.dash.video.FrameNumWatch.SpsFields
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The watch of the frame numbering ([FrameNumWatch], the debug build's diagnosis of 02/12/2026): the SPS fields as three real encoders make them, and the gaps in `frame_num` of
 * hand-made slices (in sequence, with a gap, wrapping at MaxFrameNum, with an IDR in the middle, with frames that are no reference), the lines and their rate limit.
 */
class FrameNumWatchTest {
    private fun bytes(hex: String) = hex.trim().split(" ").map { it.toInt(16).toByte() }.toByteArray()

    private fun raw(vararg v: Int) = ByteArray(v.size) { v[it].toByte() }

    private val mtk = bytes("67 42 00 29 8D 6A 08 42 7A 6A 0A 02 0A 0F 08 84 6A")
    private val qualcomm = bytes("67 42 00 29 DA 02 10 9E 94 82 83 02 83 68 50 9A 80")
    private val software = bytes("67 42 00 29 8D 68 08 42 7A 42 0A 02 0C 0F 08 84 6A")

    private var now = 0L
    private val lines = mutableListOf<String>()
    private fun watch() = FrameNumWatch({ now }, { lines += it })

    /** Bits as a NAL unit's bytes: the header, then [parts] of `value to width` (a ue is built with [ue]), a stop bit and the padding. */
    private fun nal(header: Int, vararg parts: Pair<Long, Int>): ByteArray {
        val bits = StringBuilder()
        for ((v, w) in parts) bits.append(v.toString(2).padStart(w, '0'))
        bits.append('1')
        while (bits.length % 8 != 0) bits.append('0')
        return byteArrayOf(header.toByte()) + ByteArray(bits.length / 8) { bits.substring(it * 8, it * 8 + 8).toInt(2).toByte() }
    }

    private fun ue(v: Int): Pair<Long, Int> {
        val code = (v + 1).toString(2)
        return (v + 1).toLong() to code.length * 2 - 1
    }

    /** A slice of a P frame (header 0x41, a reference one) or an IDR (0x65) with the frame number [frameNum] in [log2] bits; [first] is its first_mb_in_slice. */
    private fun slice(frameNum: Int, log2: Int, header: Int = 0x41, type: Int = 0, first: Int = 0) =
        nal(header, ue(first), ue(type), ue(0), frameNum.toLong() to log2)

    private fun idr(log2: Int) = slice(0, log2, header = 0x65, type = 7)

    /** The bytes of a NAL unit with the emulation prevention bytes put in, as an encoder writes it: a 03 after two zeros when the next byte is 00 to 03. */
    private fun escaped(raw: ByteArray): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        var zeros = 0
        for ((i, b) in raw.withIndex()) {
            if (i > 0 && zeros >= 2 && (b.toInt() and 0xFF) <= 3) { out.write(3); zeros = 0 }
            out.write(b.toInt())
            zeros = if (b.toInt() == 0) zeros + 1 else 0
        }
        return out.toByteArray()
    }

    private fun hasEmulationByte(nal: ByteArray) = (2 until nal.size).any { nal[it].toInt() == 3 && nal[it - 1].toInt() == 0 && nal[it - 2].toInt() == 0 }

    /** A Baseline SPS with picture order type 1 whose first offset is a ue of 22 zeros, so that two whole bytes of zeros and one of six more come in the middle of it. */
    private fun spsWithZeroRun(spsId: Int) = nal(
        0x67, 66L to 8, 0L to 8, 41L to 8, ue(spsId), ue(12), ue(1), 1L to 1, ue(4_194_303), ue(0), ue(0), ue(1), 1L to 1,
    )

    @Test
    fun `an SPS with 00 00 03 in the middle of it is read across the emulation prevention byte`() {
        val id = (0..31).first { hasEmulationByte(escaped(spsWithZeroRun(it))) }
        val raw = spsWithZeroRun(id)
        val wire = escaped(raw)
        assertTrue("the wire form is longer than the bytes", wire.size > raw.size)
        assertEquals(SpsFields(16, 1, 1, true), FrameNumWatch.parseSps(wire))
        // Read as it is (what a reader that did not take the 03 out would do) it would not give those fields.
        assertTrue(FrameNumWatch.parseSps(raw.copyOf()) == SpsFields(16, 1, 1, true))
        val w = watch()
        w.sps(wire)
        assertEquals("sps: log2_max_frame_num=16 poc_type=1 num_ref_frames=1 gaps_allowed=1", lines.single())
    }

    @Test
    fun `a slice with 00 00 03 in the middle of its header gives the same numbers as without it`() {
        // first_mb 0, slice_type 0, pps_id 255 (8 zeros, a 1 and 8 zeros), frame_num 0 (16 zeros), the bits padded with zeros, and a byte of slice data of 01.
        val bits = StringBuilder("1" + "1" + "000000001" + "00000000" + "0".repeat(16))
        while (bits.length % 8 != 0) bits.append('0')
        val raw = byteArrayOf(0x41) + ByteArray(bits.length / 8) { bits.substring(it * 8, it * 8 + 8).toInt(2).toByte() } + byteArrayOf(1)
        val wire = escaped(raw)
        assertTrue("the wire form has an emulation prevention byte", hasEmulationByte(wire) && wire.size > raw.size)
        val b = FrameNumWatch.Bits()
        b.reset(wire, 1)
        assertEquals(listOf(0, 0, 255, 0), listOf(b.ue(), b.ue(), b.ue(), b.read(16)))
        assertFalse(b.failed)
        val w = watch()
        w.sps(mtk)
        w.slice(idr(16))
        w.slice(wire) // frame_num 0 after the IDR's 0: the same number again, not a count of skipped frames
        assertEquals(0, w.gaps)
        assertEquals(1, w.backwards)
        assertEquals(0L, w.missing)
    }

    @Test
    fun `the same number again, or one behind, is repeated or backwards, not skipped frames and not in the missing`() {
        val w = watch()
        w.sps(mtk)
        w.slice(idr(16))
        for (n in 1..5) w.slice(slice(n, 16))
        now = 2_000
        w.slice(slice(5, 16)) // the number of the last reference frame again
        assertEquals(0, w.gaps)
        assertEquals(0L, w.missing)
        assertEquals(1, w.backwards)
        assertTrue(lines.last(), lines.last().startsWith("frame_num repeated/backwards: 5 -> 5 in a P frame, "))
        w.slice(slice(3, 16)) // two behind: not 65534 skipped frames
        assertEquals(0L, w.missing)
        assertEquals(2, w.backwards)
        assertEquals("frame_num gaps=0 repeated/backwards=2", w.summary())
        assertEquals("a gap still counts as a gap", 0, w.gaps)
        w.slice(slice(4, 16))
        w.slice(slice(7, 16)) // from the 3 the last reference frame is 4 now: 5 and 6 missing
        assertEquals(1, w.gaps)
        assertEquals(2L, w.missing)
    }

    @Test
    fun `a slice of an IDR or a frame that cannot be read ends the numbering, so the next frames are not compared with an old number`() {
        val w = watch()
        w.sps(mtk)
        w.slice(idr(16))
        for (n in 1..3) w.slice(slice(n, 16))
        w.slice(idr(16).copyOf(2)) // an IDR cut short
        w.slice(slice(9, 16)) // nothing to compare with now
        w.slice(slice(10, 16))
        assertEquals(0, w.gaps)
        w.slice(idr(16))
        w.slice(slice(1, 16))
        w.slice(slice(2, 16).copyOf(3)) // a frame cut short: the next one would look like a gap
        w.slice(slice(3, 16))
        assertEquals(0, w.gaps)
        w.slice(idr(16))
        w.slice(slice(1, 16))
        w.slice(slice(4, 16)) // and the watch is back
        assertEquals(1, w.gaps)
    }

    @Test
    fun `an SPS that cannot be read ends the numbering and the same SPS again does not`() {
        val w = watch()
        w.sps(mtk)
        w.slice(idr(16))
        for (n in 1..40) w.slice(slice(n, 16))
        w.sps(mtk) // an SPS before each keyframe says the same: the numbering goes on
        w.slice(slice(44, 16))
        assertEquals(1, w.gaps)
        w.sps(mtk.copyOf(5)) // cut short
        w.slice(slice(100, 16)) // no SPS to read it with
        assertEquals(1, w.gaps)
        w.sps(mtk)
        w.slice(slice(101, 16)) // no IDR since the SPS that could not be read
        assertEquals(1, w.gaps)
    }

    @Test
    fun `another SPS and then its IDR, no frame between is compared with the old numbering and the new one counts with its own MaxFrameNum`() {
        val w = watch()
        w.sps(mtk)
        w.slice(idr(16))
        for (n in 1..30) w.slice(slice(n, 16))
        w.sps(qualcomm) // 4 bits now
        w.slice(slice(5, 4)) // a frame of the new stream before its IDR: not compared with 30
        assertEquals(0, w.gaps)
        w.slice(idr(4))
        w.slice(slice(1, 4))
        w.slice(slice(2, 4))
        assertEquals(0, w.gaps)
        w.slice(slice(5, 4))
        assertEquals(1, w.gaps)
        assertTrue(lines.last(), lines.last().startsWith("frame_num gap: 2 -> 5 (2 missing) in a P frame, "))
        assertTrue(lines.last(), lines.last().endsWith("gaps_allowed=0"))
        assertEquals("both SPS were told", 2, lines.count { it.startsWith("sps:") })
    }

    @Test
    fun `the MediaTek SPS says 16 bits of frame number, picture order type 2, one reference frame and gaps allowed`() {
        assertEquals(SpsFields(16, 2, 1, true), FrameNumWatch.parseSps(mtk))
    }

    @Test
    fun `the Qualcomm SPS says 4 bits, type 2, one reference frame and no gaps`() {
        assertEquals(SpsFields(4, 2, 1, false), FrameNumWatch.parseSps(qualcomm))
    }

    @Test
    fun `the software encoder's SPS says 16 bits, type 2, one reference frame and no gaps`() {
        assertEquals(SpsFields(16, 2, 1, false), FrameNumWatch.parseSps(software))
    }

    @Test
    fun `the SPS line is written once per stream and again only when the fields change`() {
        val w = watch()
        w.sps(mtk)
        w.sps(mtk)
        assertEquals(listOf("sps: log2_max_frame_num=16 poc_type=2 num_ref_frames=1 gaps_allowed=1"), lines)
        w.sps(qualcomm)
        assertEquals("sps: log2_max_frame_num=4 poc_type=2 num_ref_frames=1 gaps_allowed=0", lines.last())
        assertEquals(2, lines.size)
    }

    @Test
    fun `an SPS that is cut short, is not an SPS or says what no stream says is not read and says nothing`() {
        assertNull(FrameNumWatch.parseSps(mtk.copyOf(5)))
        assertNull(FrameNumWatch.parseSps(byteArrayOf(0x68, 0x42, 0x00, 0x29, 0x8D.toByte())))
        assertNull(FrameNumWatch.parseSps(ByteArray(0)))
        val w = watch()
        w.sps(mtk.copyOf(5))
        w.sps(ByteArray(0))
        assertTrue(lines.isEmpty())
    }

    @Test
    fun `a High profile SPS is read past its chroma fields and one with a scaling matrix is not read`() {
        // profile 100, constraints 0, level 41; sps_id 0, chroma_format_idc 1, depths 0, 0, bypass 0, no scaling matrix; log2_max_frame_num_minus4 2, poc type 2, 1 reference frame, gaps 1.
        val high = nal(0x67, 100L to 8, 0L to 8, 41L to 8, ue(0), ue(1), ue(0), ue(0), 0L to 1, 0L to 1, ue(2), ue(2), ue(1), 1L to 1)
        assertEquals(SpsFields(6, 2, 1, true), FrameNumWatch.parseSps(high))
        val scaled = nal(0x67, 100L to 8, 0L to 8, 41L to 8, ue(0), ue(1), ue(0), ue(0), 0L to 1, 1L to 1, ue(2), ue(2), ue(1), 1L to 1)
        assertNull(FrameNumWatch.parseSps(scaled))
    }

    @Test
    fun `picture order type 0 and 1 are read past`() {
        val type0 = nal(0x67, 66L to 8, 0L to 8, 41L to 8, ue(0), ue(12), ue(0), ue(4), ue(3), 0L to 1)
        assertEquals(SpsFields(16, 0, 3, false), FrameNumWatch.parseSps(type0))
        // type 1: delta_pic_order_always_zero 1, two offsets (se 1 is ue 1, se -1 is ue 2), a cycle of 2 with offsets se 3 (ue 5), se 0 (ue 0).
        val type1 = nal(0x67, 66L to 8, 0L to 8, 41L to 8, ue(0), ue(0), ue(1), 1L to 1, ue(1), ue(2), ue(2), ue(5), ue(0), ue(2), 1L to 1)
        assertEquals(SpsFields(4, 1, 2, true), FrameNumWatch.parseSps(type1))
    }

    @Test
    fun `slices in sequence, from the IDR on, make no gap`() {
        val w = watch()
        w.sps(mtk)
        w.slice(idr(16))
        for (n in 1..40) w.slice(slice(n, 16))
        assertEquals(0, w.gaps)
        assertEquals("frame_num gaps=0", w.summary())
        assertEquals(1, lines.size) // the SPS line only
    }

    @Test
    fun `a jump says where from, where to, how many frames missing, the kind of frame and the time into the stream`() {
        val w = watch()
        w.sps(mtk)
        now = 1_000
        w.slice(idr(16))
        for (n in 1..41) w.slice(slice(n, 16))
        now = 13_300
        w.slice(slice(44, 16))
        assertEquals(1, w.gaps)
        assertEquals(2L, w.missing)
        assertEquals("frame_num gap: 41 -> 44 (2 missing) in a P frame, 12.3 s into the stream, gaps_allowed=1", lines.last())
        // From the gap on the numbers go on from the new one.
        w.slice(slice(45, 16))
        assertEquals(1, w.gaps)
    }

    @Test
    fun `the number wraps at MaxFrameNum without a gap, and a jump over the wrap counts the frames across it`() {
        val w = watch()
        w.sps(qualcomm) // 4 bits: MaxFrameNum 16
        w.slice(idr(4))
        for (n in 1..15) w.slice(slice(n, 4))
        w.slice(slice(0, 4)) // 15 -> 0
        w.slice(slice(1, 4))
        assertEquals(0, w.gaps)
        w.slice(slice(4, 4)) // 1 -> 4: 2 and 3 missing
        assertEquals("frame_num gap: 1 -> 4 (2 missing) in a P frame, 0.0 s into the stream, gaps_allowed=0", lines.last())
        w.slice(slice(5, 4)); w.slice(slice(6, 4))
        for (n in 7..15) w.slice(slice(n, 4))
        now += 6_000
        w.slice(slice(2, 4)) // 15 -> 2: 0 and 1 missing, across the wrap
        assertEquals(2, w.gaps)
        assertEquals(4L, w.missing)
        assertTrue(lines.last(), lines.last().startsWith("frame_num gap: 15 -> 2 (2 missing)"))
    }

    @Test
    fun `a jump that wraps to a number below the one expected counts the frames across the wrap`() {
        val w = watch()
        w.sps(qualcomm) // MaxFrameNum 16
        w.slice(idr(4))
        for (n in 1..14) w.slice(slice(n, 4))
        w.slice(slice(1, 4)) // 14 -> 1: 15 and 0 missing
        assertEquals(1, w.gaps)
        assertEquals(2L, w.missing)
        assertTrue(lines.last(), lines.last().contains("14 -> 1 (2 missing)"))
    }

    @Test
    fun `an IDR in the middle starts the numbering over at 0 and a number that does not start at 1 after it is a gap`() {
        val w = watch()
        w.sps(mtk)
        w.slice(idr(16))
        for (n in 1..9) w.slice(slice(n, 16))
        w.slice(idr(16))
        w.slice(slice(1, 16))
        w.slice(slice(2, 16))
        assertEquals(0, w.gaps)
        w.slice(idr(16))
        now += 6_000
        w.slice(slice(3, 16)) // 0 -> 3: 1 and 2 missing
        assertEquals(1, w.gaps)
        assertTrue(lines.last(), lines.last().contains("0 -> 3 (2 missing)"))
    }

    @Test
    fun `a frame that is no reference does not move the number the next one follows`() {
        val w = watch()
        w.sps(mtk)
        w.slice(idr(16))
        w.slice(slice(1, 16))
        w.slice(slice(2, 16, header = 0x01)) // nal_ref_idc 0: no reference
        w.slice(slice(2, 16)) // the same number again, a reference this time
        w.slice(slice(3, 16))
        assertEquals(0, w.gaps)
        assertEquals("the same number of the reference frame again is not a repeat", 0, w.backwards)
        w.slice(slice(5, 16, header = 0x01))
        assertEquals("a non-reference frame with a number that skips is a gap too", 1, w.gaps)
    }

    @Test
    fun `only the first slice of a frame counts and the frames before the first IDR or before an SPS are not counted`() {
        val w = watch()
        w.slice(slice(7, 16)) // no SPS yet
        w.sps(mtk)
        w.slice(slice(9, 16)) // no IDR yet
        w.slice(idr(16))
        w.slice(slice(1, 16))
        w.slice(slice(1, 16, first = 40)) // the second slice of that frame, however it is numbered
        w.slice(slice(2, 16))
        assertEquals(0, w.gaps)
        assertEquals("the second slice is not a frame of its own", 0, w.backwards)
    }

    @Test
    fun `a slice that ends early or is garbage is not counted and nothing is thrown`() {
        val w = watch()
        w.sps(mtk)
        w.slice(idr(16))
        w.slice(byteArrayOf(0x41))
        w.slice(byteArrayOf(0x41, 0x00))
        w.slice(byteArrayOf(0x41, 0x00, 0x00, 0x00, 0x00))
        w.slice(ByteArray(0))
        w.slice(slice(1, 16).copyOf(3))
        assertEquals(0, w.gaps)
        w.slice(slice(1, 16))
        assertEquals(0, w.gaps)
    }

    @Test
    fun `the line of a gap is written at most once in 5 s and the others are only counted, the next line saying how many it left out`() {
        val w = watch()
        w.sps(mtk)
        w.slice(idr(16))
        var n = 1
        fun jump() { n += 2; w.slice(slice(n, 16)) }
        now = 1_000; jump()
        now = 2_000; jump()
        now = 5_999; jump()
        assertEquals(3, w.gaps)
        assertEquals(2, lines.size) // the SPS and the first gap
        now = 6_000; jump()
        assertEquals(4, w.gaps)
        assertEquals(3, lines.size)
        assertTrue(lines.last(), lines.last().endsWith(" (+2 more gaps not written)"))
    }

    @Test
    fun `the Bits reader skips the emulation prevention bytes and says when it ran out`() {
        val b = FrameNumWatch.Bits()
        b.reset(byteArrayOf(0x00, 0x00, 0x03, 0x80.toByte()), 0)
        assertEquals(0, b.read(16))
        assertEquals(1, b.bit())
        assertFalse(b.failed)
        b.reset(byteArrayOf(0x00, 0x00, 0x03, 0x00, 0x00, 0x03, 0x01), 0)
        assertEquals(0, b.read(16))
        assertEquals(0, b.read(16))
        assertEquals(1, b.read(8))
        assertFalse(b.failed)
        b.reset(byteArrayOf(0x12), 0)
        b.read(8)
        assertFalse(b.failed)
        b.bit()
        assertTrue(b.failed)
        b.reset(ByteArray(4), 0)
        b.ue()
        assertTrue("a ue of no end", b.failed)
    }

    @Test
    fun `ue and se read the Exp-Golomb codes`() {
        val b = FrameNumWatch.Bits()
        // 1 | 010 | 011 | 00100 | 00101 | 00110 | 00111
        b.reset(raw(0b1010_0110, 0b0100_0010, 0b1001_1000, 0b1110_0000), 0)
        assertEquals(listOf(0, 1, 2, 3, 4, 5, 6), List(7) { b.ue() })
        b.reset(raw(0b0100_1100, 0b1000_0101, 0b0000_0000), 0)
        assertEquals(listOf(1, -1, 2, -2), List(4) { b.se() })
    }

    @Test
    fun `the numbering is parsed on the way through the NAL processor, SPS and slices, and a release builds none`() {
        val w = watch()
        val sent = mutableListOf<ByteArray>()
        val p = NalProcessor(w) { nal, _ -> sent += nal }
        val start = byteArrayOf(0, 0, 0, 1)
        val pps = byteArrayOf(0x68, 0xCE.toByte(), 0x3C, 0x80.toByte())
        p.process(start + mtk + start + pps + start + idr(16))
        p.process(start + slice(1, 16))
        p.process(start + slice(2, 16))
        p.process(start + slice(5, 16)) // 2 -> 5
        assertEquals(1, w.gaps)
        assertEquals("what goes to the dash is what it was without the watch", 4, sent.size)
        assertNotNull(p.originalSps)
        val bare = NalProcessor { _, _ -> }
        bare.process(start + mtk + start + pps + start + idr(16)) // no watch: nothing to ask
    }

    @Test
    fun `the output builds the watch only for a debug build and reports the gaps in the shape and stop lines`() {
        val output = File("src/main/java/com/reau/app/stream/RtpOutput.kt").readText()
        assertTrue(output.contains("watchFrameNums: Boolean = FrameNumWatch.IN_THIS_BUILD"))
        assertEquals(com.reau.app.BuildConfig.DEBUG, FrameNumWatch.IN_THIS_BUILD)
        assertTrue(File("src/main/java/com/reau/app/dash/video/FrameNumWatch.kt").readText().contains("get() = com.reau.app.BuildConfig.DEBUG"))
        assertTrue(output.contains("private val frameNums = if (watchFrameNums) FrameNumWatch(clockMs)"))
        assertTrue(output.contains("NalProcessor(frameNums)"))
        assertTrue(output.contains("shape.periodicLine(now)?.let { log?.invoke(withGaps(it)) }"))
        assertTrue(output.contains("fun shapeLine(): String? = shapeText?.let { shape -> gapsText?.let { \"\$shape \$it\" } ?: shape }"))
        val loop = File("src/main/java/com/reau/app/stream/VideoLoop.kt").readText()
        assertTrue(loop.contains("val gaps = output?.frameNumGaps()?.let { \", \$it\" } ?: \"\""))
        assertTrue(loop.contains("keyframes withheld for lack of SPS/PPS\$gaps)\")"))
    }
}
