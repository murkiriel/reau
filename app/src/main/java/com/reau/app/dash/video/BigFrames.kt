package com.reau.app.dash.video

import com.reau.app.dash.SendPacer
import kotlin.math.min

/**
 * The rules of "Conter quadros grandes" (the owner's decision of 11/12/2026; a switch of the debug build, [com.reau.app.settings.REauSettings.containBigFramesInUse]): what is done about a frame that comes out
 * bigger than [CEILING_BYTES]. On the rides the dash's network went mute after bursts of 45 to 55 kB that no keyframe cap saw: keyframes after the black screen, and, a few seconds after an opening, three P frames
 * in a row of 33, 55 and 33 kB. A frame already made cannot be cut (the dash needs all of it, and a frame that goes missing breaks every one that refers to it), so the frame itself is never touched, and two things
 * are done around it:
 * - a frame that is not a keyframe of the regulator's (a P frame, or one with no IDR picture) over the ceiling lowers the bitrate asked of the codec for the frames that follow, and the keyframes bring it back
 *   ([KeyframeCap.onOversizeFrame]); the keyframes themselves keep their own cap ([KeyframeCap.CAP_BYTES]), which this does not touch;
 * - every frame over the ceiling, a keyframe too, leaves with its RTP packets further apart than the pacer's usual 2 ms ([extraGapNs], put into the pacer's own slot, [SendPacer.pace]): the same bytes, in the
 *   same order, a little later, so the burst the dash has to take at once is flatter. The whole frame is sent in [maxSendNs] at the most, the pacer's own time included.
 * Pure: no codec and no clock here.
 */
object BigFrames {
    /** The size of an RTP packet's payload when a frame is cut ([RtpPacketizer]): 1380 bytes less the two of the fragment's header; it is only used to count packets. */
    private const val PACKET_BYTES = 1_378

    /**
     * A frame bigger than this (what the encoder hands over, before the parameter sets that go with a keyframe) is a big one: 30 kB. The keyframes of a steady ride were 5 to 15 kB, the biggest of a good day
     * 29 kB, and the frames of the rides' bursts 33 to 55 kB; a P frame is a few kB, so for it this is already a burst.
     */
    const val CEILING_BYTES = 30_000

    /** What a packet of a big frame is asked to wait on top of the pacer's own 2 ms ([SendPacer.GAP_NS]): in all, 4 ms between two of them, when the frame's time allows it ([MAX_SEND_NS]). */
    const val EXTRA_GAP_NS = 2_000_000L

    /** The most a big frame is held back in all by the extra gap, whatever its size: 100 ms. */
    const val MAX_EXTRA_NS = 100_000_000L

    /**
     * The most a big frame ever takes to be sent in all, the pacer's gaps and the extra together: 130 ms. At a faster pace it is less ([maxSendNs]), so the frame is out before the next one comes.
     * A frame that the pacer's own gaps already fill (more than 65 packets, 90 kB, at 130 ms) gets no extra at all.
     */
    const val MAX_SEND_NS = 130_000_000L

    /** The share of the time between two frames that a big frame may take to be sent. */
    private const val SEND_SHARE_PERCENT = 85

    /** The most a big frame takes to be sent in a stream of [fps] frames a second: [SEND_SHARE_PERCENT] % of the time between two, never over [MAX_SEND_NS] (which is it at 6 fps and slower, and with no pace given). */
    fun maxSendNs(fps: Int): Long = if (fps <= 0) MAX_SEND_NS else min(MAX_SEND_NS, NS_PER_S * SEND_SHARE_PERCENT / 100 / fps)

    /** At most one line of the ride log about big frames every this long; the frames in between are counted in the next one. */
    const val LOG_EVERY_MS = 1_000L

    /** Whether [bytes] is a big frame. */
    fun isBig(bytes: Int): Boolean = bytes > CEILING_BYTES

    /** How many RTP packets a frame of [bytes] takes (the last one may be partial). */
    fun packetsOf(bytes: Int): Int = (bytes + PACKET_BYTES - 1) / PACKET_BYTES

    /**
     * What the frame is held back in all by the extra gap: [EXTRA_GAP_NS] for each gap between its packets, but never more than [MAX_EXTRA_NS], nor more than what is left of [maxSendNs] after the
     * pacer's own gaps; never negative, and 0 for a frame that is not big (so nothing at all changes for it).
     */
    fun extraTotalNs(bytes: Int, maxSendNs: Long = MAX_SEND_NS): Long {
        if (!isBig(bytes)) return 0L
        val gaps = (packetsOf(bytes) - 1).coerceAtLeast(1)
        val left = (maxSendNs - gaps * SendPacer.GAP_NS).coerceAtLeast(0L)
        return min(min(EXTRA_GAP_NS * gaps, MAX_EXTRA_NS), left)
    }

    /** What each packet of a frame of [bytes], from its second on, is asked to wait on top of the pacer's gap: the frame's [extraTotalNs] shared by its gaps (0 for a frame that is not big). */
    fun extraGapNs(bytes: Int, maxSendNs: Long = MAX_SEND_NS): Long = extraTotalNs(bytes, maxSendNs) / (packetsOf(bytes) - 1).coerceAtLeast(1)

    /**
     * The ride log's line for a big frame of [bytes] ([key]: a keyframe) sent in [packets] packets, each from the second asked [extraNs] more than the pacer's gap; [tookNs] is how long the frame really took
     * to be sent and [longestGapNs] the longest gap really seen between two of its packets (both as the output's clock measured them).
     */
    @Suppress("LongParameterList") // the numbers of one line of the log, each said once
    fun spacedLine(bytes: Int, key: Boolean, packets: Int, extraNs: Long, tookNs: Long, longestGapNs: Long): String =
        "big frame contained: ${if (key) "keyframe" else "P frame"} of $bytes B over the $CEILING_BYTES B ceiling, its $packets packets asked " +
            "${extraNs / NS_PER_US} us further apart than the pacer's ${SendPacer.GAP_NS / NS_PER_US} us, " +
            "sent in ${tookNs / NS_PER_MS} ms (longest gap ${longestGapNs / NS_PER_US} us)"

    /**
     * Lets one line of the ride log through every [everyMs] ms and counts what it held back, which the next line says: a stream that has many big frames must not fill the log with them. Not thread-safe by
     * itself: its owner calls it from one thread.
     */
    class LineLimiter(private val everyMs: Long = LOG_EVERY_MS) {
        private var lastMs: Long? = null
        private var held = 0

        /** [line] at [nowMs]: the line to write now (with how many were held back since the last one), or null to keep quiet. */
        fun say(nowMs: Long, line: String): String? {
            val last = lastMs
            if (last != null && nowMs - last < everyMs) {
                held++
                return null
            }
            lastMs = nowMs
            val more = if (held > 0) " (and $held more since the last of these lines)" else ""
            held = 0
            return line + more
        }
    }

    private const val NS_PER_US = 1_000L
    private const val NS_PER_MS = 1_000_000L
    private const val NS_PER_S = 1_000_000_000L
}
