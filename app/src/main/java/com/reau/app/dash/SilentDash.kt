package com.reau.app.dash

import com.reau.app.util.MonotonicClock

/**
 * The rider's notice for a dash whose Wi-Fi is up and which has gone quiet, again and again: the sessions end with no word from it while the
 * phone's network to it is still joined (ride log of 23/11/2026 08:05: 86 s of silence on a joined network, and the rider had no way to know that
 * switching the ignition off and on was the cure). One session like that is a hiccup, and the ordinary end of a ride (the bike off, its Wi-Fi gone) is not
 * one at all, so the notice comes when the silent sessions pile up ([silentEnd]): [TELL_AT] of them within [WINDOW_MS], or [QUICK_TELL_AT] within
 * [QUICK_WINDOW_MS] (ride log of 04/12/2026: two silent sessions 14 s apart, each 5 s after the picture came back, and the third never came, because
 * the Wi-Fi went away; with a run that started over at each STREAMING the count was "1 and 1"), and only when
 *  - the phone's network to the dash is still joined when the session ends (a Wi-Fi that went away is the ordinary ignition, [silentEnd]'s `wifiJoined`), and
 *  - the dash has spoken before in this projection (`dashSpoke`: a dash that is still starting up has not spoken yet, and is given the time).
 * Reaching STREAMING no longer ends the count: a dash that is talking again for [STEADY_MS] does ([steady]), one that goes quiet 5 s after it came back does not,
 * and silent sessions farther apart than the window never add up (the sessions of a ride are hours apart when nothing is wrong). A network that falls
 * or a new attempt ends it too ([reset]). The notice comes once for a run (the rider is not told at every session), and goes when the run ends.
 * A dash the rider was told about stays known as mute across a Desligar and Ligar (`muteAtMs`, ride of 05/12/2026: switched off and on twice with the
 * dash still mute, and 21 minutes with no second notice, because the dash had not spoken in the new projection): for [CARRY_MS] after its last silent session
 * it counts as having spoken, and the same numbers tell the rider again. A datagram of the dash ([heard]) or its Wi-Fi gone ([lost], a silent end with no
 * network) forgets it. It lives in memory only: a projection resumed after the system ended the process starts with nothing.
 * The only thing the count feeds is this notice and the ride log's line. Plain counting; the time is given by the clock of the constructor, so the tests need none.
 */
class SilentDash(
    private val tellAt: Int = TELL_AT,
    private val quickTellAt: Int = QUICK_TELL_AT,
    private val clock: () -> Long = MonotonicClock::nowMs,
) {
    /** What a silent end of a session asks of the rider's notice: nothing, or to tell (once for a run). */
    enum class Verdict { NONE, TELL }

    /** When each silent session of the run ended, oldest first; the ones older than [WINDOW_MS] are let go. */
    private val ends = ArrayDeque<Long>()
    private var told = false

    /** When the last silent session of a dash the rider was told about ended; null with no such dash. Kept by [reset], forgotten by [heard] and [lost]. */
    @Volatile private var muteAtMs: Long? = null

    /** The rider's notice: told (`true`) or taken away (`false`); the service sets it. Called when the verdict says so, and when a told run ends. */
    @Volatile var notice: ((Boolean) -> Unit)? = null

    /** How many silent sessions there are in the run now, within [WINDOW_MS] (for the ride log's line). */
    fun silentRun(): Int = synchronized(this) {
        forget(clock())
        ends.size
    }

    /**
     * A session ended with no word from the dash: [wifiJoined] the phone's network to the dash was still up and [dashSpoke] the dash had spoken
     * before in this projection, or is still known as mute from before the rider's Desligar and Ligar. Anything else is not a silent dash: the run starts
     * over ([reset]). The notice is told through [notice] at the
     * [tellAt]th within [WINDOW_MS] or the [quickTellAt]th within [QUICK_WINDOW_MS], once.
     */
    fun silentEnd(wifiJoined: Boolean, dashSpoke: Boolean): Verdict {
        if (!wifiJoined) {
            lost()
            return Verdict.NONE
        }
        val carried = muteAtMs?.let { clock() - it <= CARRY_MS } == true
        if (!dashSpoke && !carried) {
            reset()
            return Verdict.NONE
        }
        val tell = synchronized(this) {
            val now = clock()
            ends.addLast(now)
            forget(now)
            val due = ends.size >= tellAt || ends.count { now - it <= QUICK_WINDOW_MS } >= quickTellAt
            (due && !told).also {
                if (it) told = true
                if (told || carried) muteAtMs = now
            }
        }
        if (tell) notice?.invoke(true)
        return if (tell) Verdict.TELL else Verdict.NONE
    }

    private fun forget(now: Long) {
        while (ends.isNotEmpty() && now - ends.first() > WINDOW_MS) ends.removeFirst()
    }

    /**
     * The session has been STREAMING for [streamedMs]: from [STEADY_MS] on the dash is talking for good, the run ends and a notice told is taken away
     * ([reset]). Before that a dash that reached STREAMING and went quiet again is the same run (ride of 04/12/2026: 5 s of picture between two silences).
     */
    fun steady(streamedMs: Long) {
        if (streamedMs >= STEADY_MS) reset()
    }

    /** A datagram of the dash: it is not mute, and a Desligar and Ligar from now on asks it to speak first, as any dash. */
    fun heard() {
        muteAtMs = null
    }

    /** The phone's network to the dash fell (the bike off, the phone's Wi-Fi off): the run starts over ([reset]) and a mute dash is forgotten. */
    fun lost() {
        muteAtMs = null
        reset()
    }

    /** The network fell, or the projection began or ended, or the dash has been talking for [STEADY_MS]: the run starts over, and a notice told is taken away. */
    fun reset() {
        val wasTold = synchronized(this) {
            ends.clear()
            told.also { told = false }
        }
        if (wasTold) notice?.invoke(false)
    }

    companion object {
        /** Silent sessions within [WINDOW_MS] that make the notice. */
        const val TELL_AT = 3

        /** The window of [TELL_AT]: the sessions of a run are minutes apart at most (the ride logs of the silent dash: seconds to a minute), and farther is another episode. */
        const val WINDOW_MS = 300_000L

        /** Silent sessions within [QUICK_WINDOW_MS] that make the notice sooner: two in a minute, a dash that is not recovering. */
        const val QUICK_TELL_AT = 2

        /** The window of [QUICK_TELL_AT]. */
        const val QUICK_WINDOW_MS = 60_000L

        /** How long STREAMING must last for the dash to count as talking again: 30 s, the picture that came back for 5 s between two silences is not. */
        const val STEADY_MS = 30_000L

        /** How long after its last silent session a dash the rider was told about is still known as mute: 30 min; farther is another ride. */
        const val CARRY_MS = 1_800_000L

        /** The one of the process: the dash session and the Wi-Fi manager feed it, the service sets its notice. */
        val shared = SilentDash()

        /** The ride log's line for a session that ended with the dash silent for [silentS] s and the phone's Wi-Fi to it still joined; [inARun]th such in the window. */
        fun line(silentS: Long, inARun: Int): String =
            "the dash has been silent $silentS s while its Wi-Fi is still joined (session $inARun of the run; " +
                "the rider is told at $QUICK_TELL_AT within ${QUICK_WINDOW_MS / 1_000} s or $TELL_AT within ${WINDOW_MS / 60_000} min)"
    }
}

/**
 * The rider's notice that another app holds the dash's port (UDP 2002): told **once for an episode** (the first time the dash reads as taken,
 * not at each of the tries 2, 4, 8, 16 and 30 s apart that follow), and taken away when REau connects, or when the projection ends. The tries
 * and the link states are the machine's; this only keeps whether the rider has been told. Plain: the caller says what the dash's link is.
 */
internal class TakenNotice {
    /** What the dash's link asks of the notice. */
    enum class Edge { NONE, SHOW, CLEAR }

    private var told = false

    /** The dash's link is now [taken] (another app holds the port) or [ready] (REau is connected); any other link leaves the notice as it is. */
    @Synchronized
    fun link(taken: Boolean, ready: Boolean): Edge = when {
        taken && !told -> Edge.SHOW.also { told = true }
        ready && told -> Edge.CLEAR.also { told = false }
        else -> Edge.NONE
    }

    /** The projection ended: whether a notice is up and must go. */
    @Synchronized
    fun end(): Boolean = told.also { told = false }
}
