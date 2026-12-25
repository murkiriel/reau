package com.reau.app.dash.video

import java.util.Random
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * What a stream's packets are numbered from: the sequence, the source id and the time base, drawn at random, and the latest frame time stamped with them. One per stream, unless a stream
 * goes on with those of the one before it ([RtpContinuity]); two streams may then take numbers from it for a moment (the old encoder's last frame), so what changes is atomic.
 */
class RtpNumbers(rng: Random = Random()) {
    private val seq = AtomicInteger(rng.nextInt(0xFFFF))
    val ssrc = rng.nextInt()
    val tsBase = rng.nextInt().toLong() and 0xFFFFFFFFL
    private val latest = AtomicLong(Long.MIN_VALUE)

    /** The latest frame time stamped, in ms as written in the packets; null before the first packet. */
    val latestMs: Long? get() = latest.get().takeIf { it != Long.MIN_VALUE }

    /** The sequence number of the next packet (16 bits). */
    val nextSeq: Int get() = seq.get() and 0xFFFF

    fun takeSeq(): Int = seq.getAndIncrement() and 0xFFFF

    fun stamped(ms: Long) {
        latest.accumulateAndGet(ms) { a, b -> maxOf(a, b) }
    }
}

/**
 * The numbers of the streams of one projection, by link to the dash: asked to carry on, a stream on the same link as the one before takes its numbers, so the dash sees the next packet
 * in the sequence; on a new link, or not asked, it takes new ones, as always. The latest are remembered either way, so it can be asked from the next stream on.
 */
class RtpContinuity(private val fresh: () -> RtpNumbers = { RtpNumbers() }) {
    class Start(val numbers: RtpNumbers, val continued: Boolean)

    private var link: Int? = null
    private var last: RtpNumbers? = null

    @Synchronized
    fun start(link: Int, carryOn: Boolean): Start {
        val kept = last.takeIf { carryOn && this.link == link }
        val numbers = kept ?: fresh()
        this.link = link
        last = numbers
        return Start(numbers, continued = kept != null)
    }
}

/**
 * RFC 6184 H.264 RTP packetizer tuned for the dash.
 *
 * Rules enforced (from better-dash analysis):
 *  - NO STAP-A (type 24) — dash rejects aggregation packets
 *  - FU-A (type 28) fragmentation for NALs larger than MAX_PAYLOAD
 *  - Marker bit on the LAST RTP packet of each NAL handed in with endOfAU; the stream hands in one NAL per frame
 *    (the keyframe goes with its SPS/PPS glued in front) and always says endOfAU, so that is the last packet of the frame
 *  - 90 kHz RTP clock
 *  - Max payload 1380 bytes (avoids IP fragmentation on 192.168.1.x)
 */
class RtpPacketizer(
    private val numbers: RtpNumbers = RtpNumbers(),
    /** The numbers are those of an earlier stream: this one's times go on after that one's, never at or before them. */
    continued: Boolean = false,
    private val onPacket: (ByteArray) -> Unit,
) {
    companion object {
        private const val MAX_PAYLOAD = 1380
        private const val PT = 96

        /** An access unit delimiter (NAL type 9) and nothing else: no picture in it, so it decodes to nothing. */
        private val DELIMITER = byteArrayOf(0x09, 0xF0.toByte())
    }

    // What is added to this stream's frame times: 0 for new numbers; for continued ones, set by the first frame.
    private var shiftMs: Long? = if (continued) null else 0L

    // The time of the last packet of a picture, for [closePicture].
    private var lastTs: Long? = null

    /**
     * Packetize a single NAL unit.
     * @param nal         raw NAL bytes (no start code)
     * @param endOfAU     true if this is the last NAL in the access unit (triggers marker bit)
     * @param wallClockMs monotonic wall clock in milliseconds
     */
    fun packetize(nal: ByteArray, endOfAU: Boolean, wallClockMs: Long) {
        val shift = shiftMs ?: (numbers.latestMs?.let { maxOf(0L, it + 1 - wallClockMs) } ?: 0L).also { shiftMs = it }
        val ms = wallClockMs + shift
        numbers.stamped(ms)
        val ts = (numbers.tsBase + ms * 90L) and 0xFFFFFFFFL
        lastTs = ts
        if (nal.size <= MAX_PAYLOAD) {
            emit(nal, marker = endOfAU, ts = ts)
        } else {
            fuA(nal, endOfAU, ts)
        }
    }

    /**
     * A packet of its own right after a picture's last one ([com.reau.app.dash.DashTrial.PICTURE_SOONER]): the next number of the sequence, the marker, and a time one tick (1/90 ms)
     * after the picture's, so it is neither the picture's time nor the next picture's, which is at least a millisecond later. It carries only [DELIMITER]. Nothing before the first picture.
     */
    fun closePicture() {
        val ts = lastTs ?: return
        emit(DELIMITER, marker = true, ts = (ts + 1) and 0xFFFFFFFFL)
    }

    private fun fuA(nal: ByteArray, endOfAU: Boolean, ts: Long) {
        val nalType  = nal[0].toInt() and 0x1F
        val fuInd    = ((nal[0].toInt() and 0xE0) or 28).toByte()
        var offset   = 1
        var isFirst  = true
        while (offset < nal.size) {
            val remaining = nal.size - offset
            val chunkLen  = minOf(MAX_PAYLOAD - 2, remaining)
            val isLast    = chunkLen >= remaining

            val fuHeader = ((if (isFirst) 0x80 else 0) or
                           (if (isLast)  0x40 else 0) or nalType).toByte()

            val payload = ByteArray(2 + chunkLen)
            payload[0] = fuInd
            payload[1] = fuHeader
            nal.copyInto(payload, 2, offset, offset + chunkLen)

            emit(payload, marker = isLast && endOfAU, ts = ts)
            offset += chunkLen
            isFirst = false
        }
    }

    private fun emit(payload: ByteArray, marker: Boolean, ts: Long) {
        val pkt = ByteArray(12 + payload.size)
        pkt[0] = 0x80.toByte()
        pkt[1] = ((if (marker) 0x80 else 0x00) or (PT and 0x7F)).toByte()
        val seq = numbers.takeSeq()
        pkt[2] = ((seq shr 8) and 0xFF).toByte()
        pkt[3] = (seq and 0xFF).toByte()
        pkt[4] = ((ts shr 24) and 0xFF).toByte()
        pkt[5] = ((ts shr 16) and 0xFF).toByte()
        pkt[6] = ((ts shr  8) and 0xFF).toByte()
        pkt[7] = (ts and 0xFF).toByte()
        val s = numbers.ssrc.toLong() and 0xFFFFFFFFL
        pkt[8]  = ((s shr 24) and 0xFF).toByte()
        pkt[9]  = ((s shr 16) and 0xFF).toByte()
        pkt[10] = ((s shr  8) and 0xFF).toByte()
        pkt[11] = (s and 0xFF).toByte()
        payload.copyInto(pkt, 12)
        onPacket(pkt)
    }
}
