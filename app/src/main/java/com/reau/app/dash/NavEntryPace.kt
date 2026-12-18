package com.reau.app.dash

import java.util.Locale

/**
 * The pace of the four route cards of the nav mode's entry ([DashSession.enterNavMode]), and the way back to the old one (the "plan B" of the quick entry).
 *
 * The entry is quick in every build: the four cards 100 ms apart ([Pace.QUICK]), about 1.2 s shorter than the old 100, 500, 500 and 500 ms ([Pace.OLD]). The dash took the quick pace in
 * every connection measured, but it was not proved on every bike and firmware, and the dash gives no sign of its own that the map came up (its `09 06 55` is its 10 s clock, which comes
 * with no video at all; the `09 04` and `09 07` do not tell the map either). What the app can see is the session that does not hold: so the plan B reads the fall, not the picture.
 *
 * The rule, in one place:
 *  - a session whose entry was quick and that **falls within [TRIAL_MS]** says that the **next connection** enters at the old pace ([Pace.OLD]). The time is counted from the start of the
 *    entry while the stream has not begun, and from the start of the stream once it has (the entry takes well under a second to reach STREAMING, but the first-ack watch ends its wait
 *    [DashSession.FIRST_ACK_TIMEOUT_MS] after STREAMING, so that is the count that has to hold it); the 20 s are those 15 s with a margin for the watchdog's tick;
 *  - that is **once**: the entry that uses the old pace takes the decision away, and the connection after it is quick again (the old pace is not kept: the quick one is the one that was proved,
 *    and keeping the old one would cost every later connection its 1.2 s with no evidence). A session that fell at the old pace asks for nothing, so a dash that always falls early gets
 *    quick, old, quick, old, and so on: the paces alternate, one at a time, with no loop (nothing is repeated inside a connection) and no growing cost;
 *  - a session that holds for [TRIAL_MS] is done with it: its fall, minutes into a ride (the ordinary end, the bike off, the dash's own Wi-Fi drops), changes nothing;
 *  - nothing changes for a connection that does not fall: the pauses stay 4×100 ms, the cards and their order are the same in both paces, and the ride log keeps its one line, `nav entry: fast (4×100 ms)`.
 *
 * One instance per [DashSession] (the one session of the process outlives the link, and so does the decision); the clock is the session's, so a test passes its own. Written by the session's
 * coroutines (the entry, the failure) and by the caller of connect, so every step is under the lock; pure otherwise, the JVM tests cover it.
 */
internal class NavEntryPace(private val clockMs: () -> Long) {
    enum class Pace { QUICK, OLD }

    private val lock = Any()
    private var oldNext = false
    private var quickStartedAtMs = NONE
    private var streamStartedAtMs = NONE

    /** A new session starts ([DashSession.connect]): no quick entry is on trial, whatever an earlier session left (a switch-off does not end the trial); the decision for the next entry stays. */
    fun sessionStarts() = synchronized(lock) {
        quickStartedAtMs = NONE
        streamStartedAtMs = NONE
    }

    /** The stream of the session begins ([DashSession.startStreaming]): from now the trial of a quick entry is counted from here, and a fall is "in STREAMING". */
    fun streamStarts() = synchronized(lock) { streamStartedAtMs = clockMs() }

    /**
     * The entry of the session is about to start: the pace it uses (the old one when the last quick entry's session fell, and the decision is taken away: once), and, for a quick one, the
     * trial begins now.
     */
    fun entryStarts(): Pace = synchronized(lock) {
        if (oldNext) {
            oldNext = false
            quickStartedAtMs = NONE
            Pace.OLD
        } else {
            quickStartedAtMs = clockMs()
            Pace.QUICK
        }
    }

    /**
     * The session failed (after [DashSession.fail] took the failure as the session's own and wrote it): the line for the ride log when it was a quick entry's session inside the trial, and
     * then the next entry is the old one; null for any other fall. [reason] is the failure's own text.
     */
    fun fell(reason: String): String? = synchronized(lock) {
        val started = quickStartedAtMs
        quickStartedAtMs = NONE
        if (started == NONE) return null
        val now = clockMs()
        val streaming = streamStartedAtMs != NONE
        val afterMs = now - started
        if ((if (streaming) now - streamStartedAtMs else afterMs) !in 0..TRIAL_MS) return null
        oldNext = true
        val where = if (streaming) "in STREAMING" else "before STREAMING"
        "nav entry: the quick entry's session fell ${seconds(afterMs)} s after it, $where ($reason); " +
            "the next connection enters at the old pace (100/500/500/500 ms)"
    }

    /** Whether the next entry is the old one (for the tests and the ride log). */
    val oldIsNext: Boolean get() = synchronized(lock) { oldNext }

    companion object {
        /** How long after the start of a quick entry a fall of its session is its fault: see the class's text. */
        const val TRIAL_MS = 20_000L

        /** The pauses, in ms, after each of the four route cards: 100 each (quick) or 100, 500, 500 and 500 (old; the order and content of the cards are the same). */
        fun pausesMs(pace: Pace): List<Long> = when (pace) {
            Pace.QUICK -> List(CARDS) { 100L }
            Pace.OLD -> listOf(100L, 500L, 500L, 500L)
        }

        private const val CARDS = 4
        private const val NONE = Long.MIN_VALUE
        private const val MS_PER_S = 1_000.0

        private fun seconds(ms: Long): String = String.format(Locale.US, "%.1f", ms / MS_PER_S)
    }
}
