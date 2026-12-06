package com.reau.app.dash.video

import java.util.Locale

/**
 * What the dash's stream says of its frame numbering, for the ride log of a debug build (diagnosis only, 02/12/2026): the fields of each stream's SPS that bear on it
 * (`log2_max_frame_num`, `pic_order_cnt_type`, `max_num_ref_frames`, `gaps_in_frame_num_value_allowed_flag`) and the gaps in `frame_num` of the frames that went out, which is
 * what a decoder that does not take a gap would stumble on. The question it answers: does this encoder skip frame numbers, and when.
 *
 * The rule: a frame that is not an IDR has the number after that of the last reference frame (the IDR counts as 0), modulo `MaxFrameNum`; any other number is a gap, of as many
 * frames as were skipped. A frame that is no reference ([isReference] false) does not move the last reference frame's number. Only the first slice of a frame (first_mb_in_slice 0)
 * counts. Nothing is sent or changed here: a stream the watch cannot read (an SPS it does not parse, a slice that ends early) is just not counted, and the watch never throws.
 *
 * The bits are read in place from the NAL units, skipping the emulation prevention bytes as they go (one reader, reused, so a frame costs no allocation). A line for a gap is
 * written at most once in [LINE_EVERY_MS]; the others are only counted ([gaps]).
 */
class FrameNumWatch(private val clockMs: () -> Long, private val log: (String) -> Unit) {
    /** What an SPS says of the numbering of the frames. */
    data class SpsFields(val log2MaxFrameNum: Int, val pocType: Int, val numRefFrames: Int, val gapsAllowed: Boolean) {
        /** `sps: log2_max_frame_num=16 poc_type=2 num_ref_frames=1 gaps_allowed=1` */
        fun line(): String = "sps: log2_max_frame_num=$log2MaxFrameNum poc_type=$pocType num_ref_frames=$numRefFrames gaps_allowed=${if (gapsAllowed) 1 else 0}"
    }

    private val reader = Bits()
    private var fields: SpsFields? = null
    private var loggedFields: SpsFields? = null
    private var lastRef = NONE
    private var frameNum = 0
    private var sliceType = 0
    private var startMs = NONE_MS
    private var lastLineMs = NONE_MS
    private var linesHeld = 0

    /** How many gaps the frames had so far (the frames of one stream; the watch is made for one). */
    var gaps = 0
        private set

    /** How many frames were skipped in all by those gaps. */
    var missing = 0L
        private set

    /** How many frames had the number of the last reference frame again, or one behind it (not skipped frames, so not in [missing]). */
    var backwards = 0
        private set

    /** The text for the totals, `frame_num gaps=K`, for the lines that say what the stream did (and `repeated/backwards=B` when there were any). */
    fun summary(): String = "frame_num gaps=$gaps" + if (backwards > 0) " repeated/backwards=$backwards" else ""

    /** An SPS NAL unit ([nal] starts with its header byte): its fields are kept and, the first time and when they change, written. */
    fun sps(nal: ByteArray) {
        val read = runCatching { parseSps(nal, reader) }.getOrNull()
        // Another SPS, or one that cannot be read, ends the numbering the frames were compared with: the next IDR starts it again.
        if (read != fields) lastRef = NONE
        fields = read
        if (read == null || read == loggedFields) return
        loggedFields = read
        runCatching { log(read.line()) }
    }

    /** A slice NAL unit of type 1 or 5 ([nal] starts with its header byte). */
    fun slice(nal: ByteArray) {
        runCatching { count(nal) }
    }

    private fun count(nal: ByteArray) {
        val f = fields ?: return
        if (!readSlice(nal, f)) return
        val now = clockMs()
        if (startMs == NONE_MS) startMs = now
        val header = nal[0].toInt()
        // An IDR's number is 0 (the frame_num of an IDR picture says 0); nothing before the first one is compared.
        if ((header and TYPE_MASK) == IDR) lastRef = 0 else if (lastRef != NONE) follow(header, f, now)
    }

    /**
     * Reads the first slice of a frame into [frameNum] and [sliceType]; false for the second slice of a frame and for a header that cannot be read (too short, or ending early),
     * which also ends the numbering the next frames would be compared with: a frame that was not read would make the next one look like a gap.
     */
    private fun readSlice(nal: ByteArray, f: SpsFields): Boolean {
        reader.reset(nal, 1)
        val first = reader.ue() // first_mb_in_slice
        sliceType = reader.ue()
        reader.ue() // pic_parameter_set_id
        frameNum = reader.read(f.log2MaxFrameNum)
        if (reader.failed) lastRef = NONE
        return first == 0 && !reader.failed
    }

    /**
     * The frame just read follows the last reference frame, or [gapped] says how it does not: skipped frames, or the same number again or one behind. A distance over half of
     * the `frame_num` range (`max / 2`) is read as a step BACKWARDS, not as that many skipped frames; with `log2_max_frame_num` 16 a real hole that large (over 32768 frames) does not occur.
     */
    private fun follow(header: Int, f: SpsFields, now: Long) {
        val prev = lastRef
        val max = 1 shl f.log2MaxFrameNum
        val distance = (frameNum - prev + max) % max
        if (isReference(header)) lastRef = frameNum
        if (distance == 1) return
        if (distance == 0 || distance > max / 2) {
            backwards++ // a number that stands still or goes back is not a count of skipped frames
            gapped(Gap(prev, frameNum, BACKWARDS, sliceType), now, f)
        } else {
            gaps++
            missing += distance - 1
            gapped(Gap(prev, frameNum, distance - 1, sliceType), now, f)
        }
    }

    private fun gapped(gap: Gap, now: Long, f: SpsFields) {
        if (lastLineMs != NONE_MS && now - lastLineMs < LINE_EVERY_MS) {
            linesHeld++
            return
        }
        lastLineMs = now
        val held = linesHeld
        linesHeld = 0
        log(line(gap, now - startMs, f.gapsAllowed) + if (held > 0) " (+$held more gaps not written)" else "")
    }

    /** A gap: the number of the last reference frame, the one that came, how many frames were skipped ([BACKWARDS]: none, the number did not advance), and the slice_type of the frame that came. */
    private class Gap(val prev: Int, val frameNum: Int, val skipped: Int, val sliceType: Int)

    companion object {
        /** Whether this build watches the frame numbering: a debug build's diagnosis, none in a release (the output's default; the tests give theirs). */
        val IN_THIS_BUILD: Boolean get() = com.reau.app.BuildConfig.DEBUG

        /** At most one line for a gap in this many ms; the others are counted. */
        const val LINE_EVERY_MS = 5_000L
        private const val TYPE_MASK = 0x1F
        private const val IDR = 5
        private const val REF_IDC_MASK = 0x60
        private const val NONE = -1
        private const val BACKWARDS = -1
        private const val NONE_MS = Long.MIN_VALUE
        private const val MS_PER_S = 1_000L
        private const val MAX_FRAME_NUM_BITS = 16
        private const val MAX_POC_CYCLE = 255

        private fun isReference(header: Int) = (header and REF_IDC_MASK) != 0

        /** `frame_num gap: 41 -> 44 (2 missing) in a P frame, 12.3 s into the stream, gaps_allowed=1`. */
        private fun line(gap: Gap, sinceStartMs: Long, gapsAllowed: Boolean): String {
            val seconds = String.format(Locale.US, "%.1f", sinceStartMs.toDouble() / MS_PER_S)
            val allowed = if (gapsAllowed) 1 else 0
            val move = "${gap.prev} -> ${gap.frameNum}"
            val what = if (gap.skipped == BACKWARDS) "frame_num repeated/backwards: $move" else "frame_num gap: $move (${gap.skipped} missing)"
            return "$what in ${kind(gap.sliceType)}, $seconds s into the stream, gaps_allowed=$allowed"
        }

        /** The kind of picture a slice_type says (0 to 4, and 5 to 9 for the same with every slice of the picture alike). */
        fun kind(sliceType: Int): String = when (sliceType % 5) {
            0 -> "a P frame"
            1 -> "a B frame"
            2 -> "an I frame"
            3 -> "an SP frame"
            else -> "an SI frame"
        }

        private val HIGH_PROFILES = setOf(100, 110, 122, 244, 44, 83, 86, 118, 128, 138, 139, 134, 135)

        /** The fields of the SPS NAL unit [nal] (starting with its header byte), or null when it has a scaling matrix, is cut short or says something no stream has. */
        internal fun parseSps(nal: ByteArray, bits: Bits = Bits()): SpsFields? {
            if (nal.size < 4 || (nal[0].toInt() and TYPE_MASK) != 7) return null
            val profile = nal[1].toInt() and 0xFF
            bits.reset(nal, 4) // after the profile, the constraints and the level
            bits.ue() // seq_parameter_set_id
            if (profile in HIGH_PROFILES && !skipHighProfile(bits)) return null
            val log2 = bits.ue() + 4
            val pocType = bits.ue()
            when (pocType) {
                0 -> bits.ue() // log2_max_pic_order_cnt_lsb_minus4
                1 -> skipPocType1(bits)
            }
            val refs = bits.ue()
            val gaps = bits.bit() == 1
            return if (bits.failed || log2 > MAX_FRAME_NUM_BITS || pocType > 2) null else SpsFields(log2, pocType, refs, gaps)
        }

        /** The fields of a High profile's SPS before the frame numbers; false when it has a scaling matrix (not read). */
        private fun skipHighProfile(bits: Bits): Boolean {
            if (bits.ue() == 3) bits.bit() // chroma_format_idc, and separate_colour_plane_flag with 4:4:4
            bits.ue() // bit_depth_luma_minus8
            bits.ue() // bit_depth_chroma_minus8
            bits.bit() // qpprime_y_zero_transform_bypass_flag
            return bits.bit() == 0 // seq_scaling_matrix_present_flag
        }

        private fun skipPocType1(bits: Bits) {
            bits.bit() // delta_pic_order_always_zero_flag
            bits.se() // offset_for_non_ref_pic
            bits.se() // offset_for_top_to_bottom_field
            val cycle = bits.ue()
            if (cycle > MAX_POC_CYCLE) {
                bits.fail()
                return
            }
            repeat(cycle) { bits.se() }
        }
    }

    /** A bit reader over a NAL unit's bytes that skips the emulation prevention bytes (00 00 03) as it goes; made once and [reset] for each NAL unit. */
    internal class Bits {
        private var data = ByteArray(0)
        private var next = 0
        private var zeros = 0
        private var current = 0
        private var left = 0

        /** Set when a read went past the end or found something no NAL unit has; the values read after it mean nothing. */
        var failed = false
            private set

        fun reset(bytes: ByteArray, from: Int) {
            data = bytes
            next = from
            zeros = 0
            current = 0
            left = 0
            failed = false
        }

        fun fail() {
            failed = true
        }

        fun bit(): Int {
            if (left == 0) {
                current = nextByte()
                left = BITS_PER_BYTE
            }
            left--
            return (current shr left) and 1
        }

        /** The next [n] bits (up to 30, what a ue(v) reads), most significant first. */
        fun read(n: Int): Int {
            var v = 0
            repeat(n) { v = (v shl 1) or bit() }
            return v
        }

        /** An unsigned Exp-Golomb number (ue(v)). */
        fun ue(): Int {
            var zero = 0
            while (bit() == 0) {
                if (failed || ++zero > MAX_UE_ZEROS) {
                    failed = true
                    return 0
                }
            }
            return (1 shl zero) - 1 + read(zero)
        }

        /** A signed Exp-Golomb number (se(v)). */
        fun se(): Int {
            val k = ue()
            return if (k % 2 == 1) (k + 1) / 2 else -(k / 2)
        }

        private fun nextByte(): Int {
            while (true) {
                if (next >= data.size) {
                    failed = true
                    return 0
                }
                val b = data[next++].toInt() and 0xFF
                if (zeros >= 2 && b == 3) {
                    zeros = 0
                    continue
                }
                zeros = if (b == 0) zeros + 1 else 0
                return b
            }
        }

        private companion object {
            const val BITS_PER_BYTE = 8
            const val MAX_UE_ZEROS = 30
        }
    }
}
