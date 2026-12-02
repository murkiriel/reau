package com.reau.app.dash

import com.reau.app.data.RideDiagnostics
import java.util.concurrent.atomic.AtomicBoolean

/**
 * "Recover the dash's picture", a debug build's tool (the owner's decision of 29/11/2026; nothing of it runs in a release): when the dash's picture froze while the
 * maneuvers went on (a pilot's report of 28/11: the decode of the dash stuck, its own ring still moving), the rider presses it and the session does, in this order,
 *
 *  1. the navigation latch off (06 05 = 0xAA) and "projection off" (05 56 = 0xAA), in the order "Exit navigation" sends them, and, for the seconds that follow, nothing that
 *     would bring the dash back (no flag, card, nav packet or video). Measured in the dash's behaviour, it is the 06 05 = 0xAA that makes the dash start its video over (it
 *     drops what it had and begins again when the latch comes back to 0x55; one datagram is enough, with no minimum time); the 05 56 does nothing to the video, and
 *     not sending the 06 05 does not do it either;
 *  2. a wait of [OFF_WAIT_MS], the pause the dash needs between the two;
 *  3. "projection on" (05 56 = 0x55);
 *  4. the navigation latch back (06 05 = 0x55), always (the dash had it on, with or without a guidance, and without it it shows no navigation video), and, with the
 *     navigation on, the route card as it is now, with the live maneuver ([DashSession.recoveryRouteCard]);
 *  5. a wait of [KEYFRAME_WAIT_MS];
 *  6. the video again as a NEW stream, which opens with SPS, PPS and a keyframe and lets no other frame out before it ([com.reau.app.stream.RtpOutput]), and then the
 *     normal frames.
 *
 * The video is stopped before step 1 and started at step 6, so no frame (least of all a P-frame, which the dash could not decode) goes out in between. Whether the dash
 * takes the picture back is unknown (the estimate is 30 to 40 %): that is what the tool is to measure. Each press writes one line to the ride log (the time, the state of
 * the video in the seconds before, the steps), and the rider is asked afterwards, in a notification, whether the picture came back; the answer goes to the log as
 * "returned", "not returned" or "no answer". A second press within [REPEAT_WINDOW_MS] of the last one counts as "not returned" for it.
 *
 * With the rider's exit from the navigation holding the projection on this link ([RouteHold]), the press ends that hold instead and the projection opens again: the same end
 * a new guidance would make, and the logged line says it ("rider's exit released: recovery button"). Only with the dash ready ([Io.ready]), looked at before anything is let
 * go: with it not receiving the press is [Outcome.NOT_READY] and the hold stays.
 *
 * While a sequence runs a press does nothing. Time, waiting and the dash are passed in ([Io], [wait], [nowMs]), so a JVM test runs it with no real second spent.
 */
internal class PanelRecovery(
    private val io: Io,
    private val wait: suspend (Long) -> Unit,
    private val nowMs: () -> Long,
    /** Whether this is a debug build: in a release a press is [Outcome.UNAVAILABLE] and touches nothing. */
    private val debugBuild: Boolean = com.reau.app.BuildConfig.DEBUG,
    private val log: (String) -> Unit = { RideDiagnostics.log("recover", it) },
) {
    /** The dash, the video and the rider, as the sequence needs them. */
    @Suppress("TooManyFunctions") // one small question or command each; the test's fakes implement them one by one
    interface Io {
        /** The dash is receiving. */
        fun ready(): Boolean

        /**
         * The rider's exit from the navigation holds the projection on this link: it ends and the projection opens again (the flag, the cards, the video as a new stream).
         * False when nothing was held (the sequence below runs instead).
         */
        fun releaseExit(): Boolean

        /** Android Auto's navigation is on the dash now. */
        fun navigating(): Boolean

        /** How the video was in the last seconds (profile, pace, bitrate, keyframes), for the log. */
        fun videoState(): String

        /** The time of day for the log line (hours, minutes, seconds; nothing that names the dash or the network). */
        fun wallClock(): String

        /** Stops the video: no frame of the old stream goes out from now on. */
        fun pauseVideo()

        /** The rider's exit (the joystick's) holds the projection now: the dash is left alone, whatever the sequence had sent before. */
        fun exitHolds(): Boolean

        /**
         * 06 05 = 0xAA, the navigation latch off: what makes the dash start its video over (measured in the dash's behaviour), and the hold of the cards from here until
         * [projectionOn]. False: not sent (the rider's exit holding the projection is one reason, [exitHolds]).
         */
        fun navigationOff(): Boolean

        /** 05 56 = 0xAA, right after [navigationOff]. False: not sent. */
        fun projectionOff(): Boolean

        /** The hold ends and 05 56 = 0x55 goes. False: not sent. */
        fun projectionOn(): Boolean

        /** 06 05 = 0x55, the latch back on. False: not sent. */
        fun navigationOn(): Boolean

        /** The route card as it is now, with the live maneuver. False: not sent. */
        fun routeCard(): Boolean

        /** A new video stream: SPS, PPS and a keyframe first, then the normal frames. */
        fun resumeVideo()

        /** Whatever the sequence held is let go (always called at its end, whatever happened). */
        fun release()

        /** Asks the rider "did the picture come back?" (a notification with Yes and No). */
        fun ask()

        /** Takes that question away. */
        fun dismissQuestion()
    }

    /** What a press came to. */
    enum class Outcome { UNAVAILABLE, BUSY, NOT_READY, DONE }

    /** The rider's word for a press, as the log writes it. */
    enum class Result(val word: String) { RETURNED("returned"), NOT_RETURNED("not returned"), NO_ANSWER("no answer") }

    private class Pending(val pressedAtMs: Long, val wall: String)

    private val running = AtomicBoolean(false)
    private val lock = Any()
    private var pending: Pending? = null

    /** A press of the button. Runs the whole sequence (about 2.2 s) before it returns; does nothing while another runs. */
    suspend fun press(): Outcome {
        if (!debugBuild) return Outcome.UNAVAILABLE
        if (!running.compareAndSet(false, true)) return Outcome.BUSY
        try {
            return sequence()
        } finally {
            running.set(false)
        }
    }

    private suspend fun sequence(): Outcome {
        val pressedAtMs = nowMs()
        val wall = io.wallClock()
        // The dash is looked at FIRST (30/11/2026): with it not receiving, or its analog screen held, the press touches nothing, the rider's exit included: letting the hold go
        // there would give the rider "did the picture come back?" for a projection that could not be opened.
        // The rider's exit holds the projection (a ride of 29/11/2026: the button refused and the picture stayed away): the button ends the hold and opens the projection again,
        // which is the recovery itself (it brings the flag, the card and a new stream with a keyframe first); the off and on sequence would only repeat it.
        return when {
            !io.ready() -> {
                log("picture recovery at $wall: not run, the dash is not receiving")
                Outcome.NOT_READY
            }
            releasedExit(pressedAtMs, wall) -> Outcome.DONE
            else -> offAndOn(pressedAtMs, wall)
        }
    }

    @Suppress("TooGenericExceptionCaught") // whatever a step throws must not leave the video stopped or the cards held: the cleanup is in the finally
    private suspend fun offAndOn(pressedAtMs: Long, wall: String): Outcome {
        settleBefore(pressedAtMs)
        val before = io.videoState()
        val navigating = io.navigating()
        val steps = ArrayList<String>()
        var videoStopped = false
        var finished = false
        var exitTookOver = false
        try {
            io.pauseVideo()
            videoStopped = true
            steps += "video held"
            // With the rider's exit holding the projection nothing more goes to the dash, and the video comes back only as the exit allows (it does not while it holds).
            exitTookOver = !dashSteps(steps, navigating)
            if (!exitTookOver) {
                wait(KEYFRAME_WAIT_MS)
                steps += "wait $KEYFRAME_WAIT_MS ms"
            }
            io.resumeVideo()
            videoStopped = false
            steps += if (exitTookOver) "video resumed as the exit allows" else "video restarted (SPS, PPS and keyframe first, then the frames)"
            finished = true
        } finally {
            io.release()
            if (videoStopped) io.resumeVideo()
            val end = if (finished) "" else "; INTERRUPTED, video restarted"
            log("picture recovery at $wall: video before: $before; steps: ${steps.joinToString(", ")}$end")
        }
        if (exitTookOver) return Outcome.DONE // nothing was tried, so the rider is not asked whether the picture came back
        synchronized(lock) { pending = Pending(pressedAtMs, wall) }
        io.ask()
        return Outcome.DONE
    }

    /**
     * What goes to the dash: 06 05 = AA and 05 56 = AA, the wait, 05 56 = 55, 06 05 = 55 and, with the navigation on, the route card. False when the rider's exit holds the
     * projection (looked at after each part that can be overtaken by it): nothing more goes and [steps] says "exit held: dash left alone".
     */
    private suspend fun dashSteps(steps: MutableList<String>, navigating: Boolean): Boolean {
        fun overtaken() = io.exitHolds().also { if (it) steps += "exit held: dash left alone" }
        steps += step("06 05=AA", io.navigationOff())
        var alone = !overtaken()
        if (alone) {
            steps += step("05 56=AA", io.projectionOff())
            wait(OFF_WAIT_MS)
            steps += "wait $OFF_WAIT_MS ms"
            alone = !overtaken()
        }
        if (alone) {
            steps += step("05 56=55", io.projectionOn())
            // The 06 05 = AA took the dash out of the navigation it was in (the entry into the link puts it there, with a guidance or without one): the latch goes back
            // in both cases, or the dash would stay without its navigation video. Only the route card needs a guidance, for the live maneuver it carries.
            steps += step("06 05=55", io.navigationOn())
            if (navigating) steps += step("route card", io.routeCard()) else steps += "no navigation: no route card"
        }
        return alone
    }

    /** The press ended the rider's exit's hold: the line, the pending question and the question itself, as a sequence's end does. False when nothing was held. */
    private fun releasedExit(pressedAtMs: Long, wall: String): Boolean {
        if (!io.releaseExit()) return false
        settleBefore(pressedAtMs)
        log("picture recovery at $wall: the rider's exit held the projection; released, the projection opens again (no off and on sequence)")
        synchronized(lock) { pending = Pending(pressedAtMs, wall) }
        io.ask()
        return true
    }

    private fun step(name: String, sent: Boolean) = if (sent) "$name sent" else "$name NOT SENT"

    /** A press closes the question of the one before it: within [REPEAT_WINDOW_MS] the picture did not come back; later, the rider never said. */
    private fun settleBefore(nowMs: Long) {
        val last = synchronized(lock) { pending.also { pending = null } } ?: return
        io.dismissQuestion()
        val again = nowMs - last.pressedAtMs <= REPEAT_WINDOW_MS
        if (again) writeResult(last, Result.NOT_RETURNED, "pressed again within ${REPEAT_WINDOW_MS / MS_PER_S} s")
        else writeResult(last, Result.NO_ANSWER, "never answered")
    }

    /** The rider's answer to "did the picture come back?"; nothing is asked while no question is pending. */
    fun answer(returned: Boolean) {
        val last = synchronized(lock) { pending.also { pending = null } } ?: return
        io.dismissQuestion()
        writeResult(last, if (returned) Result.RETURNED else Result.NOT_RETURNED, "answered")
    }

    /** The projection ended with the question unanswered: "no answer". */
    fun projectionEnded() {
        val last = synchronized(lock) { pending.also { pending = null } } ?: return
        io.dismissQuestion()
        writeResult(last, Result.NO_ANSWER, "the projection ended")
    }

    private fun writeResult(last: Pending, result: Result, why: String) {
        log("picture recovery of ${last.wall}: result=${result.word} ($why)")
    }

    companion object {
        /** The tool of this build: none in a release (nothing is built, so nothing runs), the real one in a debug build. */
        fun forBuild(
            io: Io,
            wait: suspend (Long) -> Unit,
            nowMs: () -> Long,
            debugBuild: Boolean = com.reau.app.BuildConfig.DEBUG,
            log: (String) -> Unit = { RideDiagnostics.log("recover", it) },
        ): PanelRecovery? = if (debugBuild) PanelRecovery(io, wait, nowMs, debugBuild, log) else null

        /** The wait between "projection off" and "projection on": the pause the dash needs between the two. */
        const val OFF_WAIT_MS = 2_000L

        /** The wait between the navigation's cards and the keyframe (100 to 200 ms). */
        const val KEYFRAME_WAIT_MS = 150L

        /** A press within this of the last one says the last did not work. */
        const val REPEAT_WINDOW_MS = 60_000L
        private const val MS_PER_S = 1_000L
    }
}
