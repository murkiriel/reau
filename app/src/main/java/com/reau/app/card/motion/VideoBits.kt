package com.reau.app.card.motion

import java.io.ByteArrayOutputStream

/* What REau reads of the video bitstreams themselves (ITU-T H.264 and H.265, ISO/IEC 14496-2 and -15): only what a decoder has to be told before its first sample. */

/** Bits from the highest of each byte; [escaped] drops the byte that keeps a start code out of a NAL unit (00 00 03). Reading past the end throws. */
internal class BitReader(private val data: ByteArray, private var at: Int, private val escaped: Boolean) {
    private var bit = 0
    private var zeros = 0

    fun bit(): Int {
        if (escaped && bit == 0) passEscape()
        val value = data[at].toInt() shr 7 - bit and 1
        if (++bit == 8) {
            zeros = if (data[at].toInt() == 0) zeros + 1 else 0
            bit = 0
            at++
        }
        return value
    }

    private fun passEscape() {
        if (zeros >= 2 && data[at].toInt() == 3) {
            at++
            zeros = 0
        }
    }

    fun bits(n: Int): Int = (0 until n).fold(0) { value, _ -> value shl 1 or bit() }

    fun skip(n: Int) = repeat(n) { bit() }

    /** An unsigned Exp-Golomb number. */
    fun ue(): Int {
        var zero = 0
        while (bit() == 0) require(++zero < 31)
        return (1 shl zero) - 1 + bits(zero)
    }

    /** A signed one. */
    fun se(): Int = ue().let { if (it % 2 == 0) -(it / 2) else (it + 1) / 2 }
}

private val START_CODE = byteArrayOf(0, 0, 0, 1)

internal object NalUnits {
    /** The decoder's configuration: its parameter sets in Annex B, the bytes of each sample's length, and the sequence's own set ([sps]) alone. */
    class Config(val sets: List<ByteArray>, val lengthSize: Int, val sps: ByteArray?)

    private const val SPS = 7
    private const val PPS = 8
    private const val IDR = 5
    private const val HEVC_SPS = 33

    /** The AVCDecoderConfigurationRecord: "csd-0" the sequence sets, "csd-1" the picture ones. */
    fun avcRecord(record: ByteArray): Config {
        val lengthSize = (record[4].toInt() and 3) + 1
        var at = 5
        fun sets(count: Int): ByteArray {
            val out = ByteArrayOutputStream()
            repeat(count) {
                val n = record.big(at, 2).toInt()
                out.write(START_CODE)
                out.write(record.copyOfRange(at + 2, at + 2 + n))
                at += 2 + n
            }
            return out.toByteArray()
        }
        val sps = sets(record[at++].toInt() and 0x1F)
        val pps = sets(record[at++].toInt() and 0xFF)
        return Config(listOf(sps, pps).filter { it.isNotEmpty() }, lengthSize, sps.takeIf { it.size > START_CODE.size })
    }

    /** The HEVCDecoderConfigurationRecord: every set in "csd-0". */
    fun hevcRecord(record: ByteArray): Config {
        val lengthSize = (record[21].toInt() and 3) + 1
        val out = ByteArrayOutputStream()
        var sps: ByteArray? = null
        var at = 23
        repeat(record[22].toInt() and 0xFF) {
            val type = record[at].toInt() and 0x3F
            val count = record.big(at + 1, 2).toInt()
            at += 3
            repeat(count) {
                val n = record.big(at, 2).toInt()
                val set = START_CODE + record.copyOfRange(at + 2, at + 2 + n)
                out.write(set)
                if (type == HEVC_SPS && sps == null) sps = set
                at += 2 + n
            }
        }
        return Config(listOf(out.toByteArray()), lengthSize, sps)
    }

    /** A sample of NAL units with their lengths, in Annex B. A length past the sample ends it: what came before stands. */
    fun annexB(sample: ByteArray, lengthSize: Int): ByteArray {
        val out = ByteArrayOutputStream(sample.size + 16)
        var at = 0
        while (at + lengthSize <= sample.size) {
            val n = sample.big(at, lengthSize)
            at += lengthSize
            if (n > sample.size - at) break
            if (n > 0) {
                out.write(START_CODE)
                out.write(sample, at, n.toInt())
            }
            at += n.toInt()
        }
        return out.toByteArray()
    }

    /** Where the next start code at or after [from] begins its NAL unit; -1 when there is none. */
    fun afterStartCode(data: ByteArray, from: Int): Int {
        var i = from
        while (i + 3 <= data.size) {
            if (data[i].toInt() == 0 && data[i + 1].toInt() == 0 && data[i + 2].toInt() == 1) return i + 3
            i++
        }
        return -1
    }

    /** The first sequence and picture sets of an Annex B stream, each with its start code; empty when there is no sequence set. */
    fun avcSets(data: ByteArray): List<ByteArray> {
        var sps: ByteArray? = null
        var pps: ByteArray? = null
        var at = afterStartCode(data, 0)
        while (at >= 0 && at < data.size) {
            val next = afterStartCode(data, at)
            var end = if (next < 0) data.size else next - 3
            // The zero of a four byte start code is not the unit's.
            while (end > at && data[end - 1].toInt() == 0) end--
            val type = data[at].toInt() and 0x1F
            if (type == SPS && sps == null) sps = START_CODE + data.copyOfRange(at, end)
            if (type == PPS && pps == null) pps = START_CODE + data.copyOfRange(at, end)
            at = next
        }
        return if (sps == null) emptyList() else listOfNotNull(sps, pps)
    }

    /** Whether the start of an Annex B sample is of a picture that needs no other: an IDR, or one that brings its sequence set. */
    fun wholeAvc(head: ByteArray): Boolean {
        var at = afterStartCode(head, 0)
        while (at >= 0 && at < head.size) {
            val type = head[at].toInt() and 0x1F
            if (type == IDR || type == SPS) return true
            at = afterStartCode(head, at)
        }
        return false
    }
}

internal object Mpeg4Bits {
    const val INTRA = 0
    const val BIDIRECTIONAL = 2
    private const val PICTURE = 0xB6
    private val SHAPES = listOf(1 to 1, 1 to 1, 12 to 11, 10 to 11, 16 to 11, 40 to 33)

    fun startsWithCode(data: ByteArray): Boolean = data.size > 3 && data[0].toInt() == 0 && data[1].toInt() == 0 && data[2].toInt() == 1

    /** Where the picture's start code (00 00 01 B6) begins at or after [from]; -1 when there is none. */
    private fun picture(data: ByteArray, from: Int): Int {
        var at = NalUnits.afterStartCode(data, from)
        while (at >= 0) {
            if (at < data.size && data[at].toInt() and 0xFF == PICTURE) return at - 3
            at = NalUnits.afterStartCode(data, at)
        }
        return -1
    }

    /** 0 whole, 1 predicted, 2 bidirectional, 3 sprite; null when there is no picture in [data]. */
    fun pictureType(data: ByteArray): Int? {
        val at = picture(data, 0)
        return if (at < 0 || at + 4 >= data.size) null else data[at + 4].toInt() and 0xFF shr 6
    }

    /** The sample up to the second picture in it, if there is one. */
    fun firstPicture(sample: ByteArray): ByteArray {
        val first = picture(sample, 0)
        val second = if (first < 0) -1 else picture(sample, first + 4)
        return if (second < 0) sample else sample.copyOf(second)
    }

    /** The headers before the first picture of a sample: the stream's configuration. */
    fun headers(sample: ByteArray): ByteArray = sample.copyOf(picture(sample, 0).coerceAtLeast(0))

    /** The pixels' shape in the video object layer header (start codes 20 to 2F); null when there is none. */
    fun shape(config: ByteArray): Pair<Int, Int>? {
        var at = NalUnits.afterStartCode(config, 0)
        while (at >= 0 && at < config.size && config[at].toInt() and 0xF0 != 0x20) at = NalUnits.afterStartCode(config, at)
        if (at < 0 || at >= config.size) return null
        return runCatching {
            val r = BitReader(config, at + 1, escaped = false)
            r.skip(9)
            if (r.bit() == 1) r.skip(7)
            val info = r.bits(4)
            if (info == 15) r.bits(8) to r.bits(8) else SHAPES.getOrElse(info) { 1 to 1 }
        }.getOrNull()
    }
}
