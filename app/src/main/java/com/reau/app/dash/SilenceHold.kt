package com.reau.app.dash

/**
 * What the session does while the dash is quiet and still joined, before the RX watchdog calls it lost. Ride log of 04/12/2026 (08:56:44 to 08:57:03): the dash went quiet
 * with its Wi-Fi joined, REau went on sending 150 to 170 datagrams of video (about 40 kB/s) to it for the 4.9 s of the old watchdog, then reconnected with the whole
 * authentication burst, a new encoder and a keyframe of about 15 kB, and the dash went quiet again 5.4 s after the picture came back. The dash that is quiet, measured in
 * the dash's behaviour, takes the traffic it cannot answer badly; what it asks of the phone is a datagram now and then (the heartbeat and the state fields, sent every
 * 2 s: the dash drops its own Wi-Fi after 10 s with none accepted).
 *
 * So, with the reaction on (a test build's switch, [com.reau.app.settings.REauSettings.quietReaction]), from [PAUSE_AFTER_MS] of silence (and only when the phone itself has been sending
 * all along, [MIN_HEARTBEATS], as the watchdog does) the video is held, and the heartbeat and the state fields go on; when the dash speaks again the video starts again with a small
 * keyframe ([Step.RESUME]); and the watchdog, [DashSession.QUIET_WATCHDOG_MS], gives it the time to recompose itself before the session is redone. The video is held by the output's gate
 * ([com.reau.app.stream.RtpOutput.suspend]), a whole frame at a time, and opened again only by the keyframe asked for at the resume; this class only says when. Pure: the times are given,
 * not read ([DashSession] looks once a second, in its heartbeat loop).
 */
internal class SilenceHold(private val pauseAfterMs: Long = PAUSE_AFTER_MS, private val minHeartbeats: Int = MIN_HEARTBEATS) {
    /** What a look asks of the session: nothing, to stop sending the video, or to send it again. */
    enum class Step { NONE, PAUSE, RESUME }

    /** The [step] and the time that matters to its log line: the silence at the pause, or how long the video was held at the resume. */
    data class Look(val step: Step, val ms: Long = 0L)

    /** Whether the video is held now (the state of this machine; the hold itself is the output's gate). */
    @Volatile var paused = false
        private set

    private var rxAtPauseMs = 0L
    private var pausedAtMs = 0L

    /**
     * One look, with the dash [streaming], when it last spoke ([lastRxMs]; 0: never) and how many heartbeats the phone has sent since ([heartbeatsSinceRx], [HeartbeatsSinceRx]).
     * Any packet of the dash after the pause ends it, however short the silence it ended.
     */
    @Synchronized
    fun look(streaming: Boolean, lastRxMs: Long, nowMs: Long, heartbeatsSinceRx: Int): Look {
        if (!streaming || lastRxMs <= 0L) {
            paused = false
            return Look(Step.NONE)
        }
        return if (paused) resume(lastRxMs, nowMs) else pause(lastRxMs, nowMs, heartbeatsSinceRx)
    }

    /** Held: the video goes again as soon as the dash has said anything since the pause. */
    private fun resume(lastRxMs: Long, nowMs: Long): Look {
        if (lastRxMs == rxAtPauseMs) return Look(Step.NONE)
        paused = false
        return Look(Step.RESUME, nowMs - pausedAtMs)
    }

    /** Not held: the video is held when the dash has been silent [pauseAfterMs] and the phone has been sending all along. */
    private fun pause(lastRxMs: Long, nowMs: Long, heartbeatsSinceRx: Int): Look {
        val silentMs = nowMs - lastRxMs
        if (silentMs < pauseAfterMs || heartbeatsSinceRx < minHeartbeats) return Look(Step.NONE)
        paused = true
        rxAtPauseMs = lastRxMs
        pausedAtMs = nowMs
        return Look(Step.PAUSE, silentMs)
    }

    /** The session ended or a new one began: nothing is held. */
    @Synchronized
    fun reset() {
        paused = false
    }

    companion object {
        /**
         * The instant a silence is counted from: the dash's last packet ([lastRxMs]; 0: it never spoke, and then 0, nothing is held) or the start of the stream ([streamingStartMs]),
         * the later of the two. The entry into the navigation, between the last packet of the authentication and the first of the video, takes about 2 s, which a dash quiet there
         * must not have counted against it: the video is held only for a silence of the stream itself, in the first lap as in every reconnection.
         */
        fun silentSince(lastRxMs: Long, streamingStartMs: Long): Long = if (lastRxMs <= 0L) 0L else maxOf(lastRxMs, streamingStartMs)

        /**
         * Silence that holds the video back: 2 s. In the ride logs (157 files, 27 192 gaps while streaming) the longest silence of a dash that was still there was 2.96 s
         * ([DashSession.RX_WATCHDOG_MS]'s old reasoning), so a few of the ordinary gaps are held for the second or so they last, which costs a keyframe; the one of 04/12
         * was held 4.9 s long in the old way, with the traffic going.
         */
        const val PAUSE_AFTER_MS = 2_000L

        /** The phone must have sent this many heartbeats since the dash last spoke (about 2 s of looks): a phone that was itself asleep says nothing of the dash. */
        const val MIN_HEARTBEATS = 2

        /** The ride log's line for the pause: [silentMs] of silence, and whether the phone's Wi-Fi to the dash is still joined. */
        fun pausedLine(silentMs: Long, joined: Boolean): String =
            "dash silent ${silentMs / 1_000} s${if (joined) " with the Wi-Fi joined" else ""}: video paused, heartbeat kept"

        /** The ride log's line that says which reaction to a quiet dash is in force: at the start of a session and when the rider's switch changes. */
        fun reactionLine(on: Boolean): String =
            if (on) {
                "reaction to a quiet dash: new (video held from ${PAUSE_AFTER_MS / 1_000} s, heartbeat kept, " +
                    "the session redone after ${DashSession.QUIET_WATCHDOG_MS / 1_000} s of silence)"
            } else {
                "reaction to a quiet dash: old (video not held, the session redone after ${DashSession.RX_WATCHDOG_MS / 1_000} s of silence)"
            }

        /** The ride log's line for the resume: the dash spoke again after [heldMs] of the video held. */
        fun resumedLine(heldMs: Long): String =
            "dash spoke again after the video was held ${heldMs / 1_000} s: video resumes with a small keyframe, no reconnection"
    }
}
