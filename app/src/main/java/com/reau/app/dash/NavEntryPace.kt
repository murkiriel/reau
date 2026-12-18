package com.reau.app.dash

import java.util.Locale

/**
 * The pace of the four route cards of the nav mode's entry ([DashSession.enterNavMode]), and the way back to the old one (the "plan B" of the quick entry, 18/12/2026).
 *
 * Since 16/12/2026 the entry is quick in every build: the four cards 100 ms apart ([Pace.QUICK]), about 1.2 s shorter than the old 100, 500, 500 and 500 ms ([Pace.OLD]). In 33 connections of
 * the ride logs (10 to 17/12/2026) the dash took it every time, but the quick pace was never proved on every bike and firmware, and the dash gives no sign of its own that the map came up (the
 * `09 06 55` is its 10 s clock, it comes with no video at all; the `09 04` and `09 07` do not tell the map either). What the app can see is the session that does not hold: so the plan B
 * reads the fall, not the picture.
 *
 * The rule, in one place:
 *  - a session whose entry was quick and that **falls within [TRIAL_MS] of the start of the entry** (before STREAMING, or in the first seconds of it, which takes in the first-ack watch's 15 s and
 *    the silence watchdog) says that the **next connection** enters at the old pace ([OLD] pauses);
 *  - that is **once**: the entry that uses the old pace takes the decision away, and the connection after it is quick again (the old pace is never kept: a rider whose dash falls after the old
 *    entry too is not helped by it, and the quick entry was the one that worked for the 33 connections measured). A session that fell at the old pace asks for nothing, so the two never take turns;
 *  - a session that holds for [TRIAL_MS] is done with it: its fall, minutes into a ride (the ordinary end, the bike off, the dash's own Wi-Fi drops), changes nothing. The 20 s are the 15 s of the
 *    first-ack watch ([DashSession.FIRST_ACK_TIMEOUT_MS]) after the entry's 0.7 s and the stream's start, with a margin for the watchdog's tick; in the 558 streams of the ride logs of 16/10 to
 *    17/12/2026 the falls inside 20 s were a handful (the dash's own Wi-Fi drops of 23 to 30/11, before this pace existed), none since the quick entry is in use;
 *  - nothing changes for a connection that does not fall: the pauses stay 4×100 ms, the cards and their order are the same in both paces, and the ride log keeps its one line, `nav entry: fast (4×100 ms)`.
 *
 * One instance per [DashSession] (the one session of the process outlives the link, and so does the decision); the clock is the session's, so a test passes its own. Written by the session's
 * coroutines (the entry, the failure), so every step is under the lock; pure otherwise, the JVM tests cover it.
 */
internal class NavEntryPace(private val clockMs: () -> Long) {
    enum class Pace { QUICK, OLD }

    private val lock = Any()
    private var oldNext = false
    private var quickStartedAtMs = NONE

    /** A new session starts: no quick entry is on trial (what an earlier one left is not this one's); the decision for the next entry stays. */
    fun sessionStarts() = synchronized(lock) { quickStartedAtMs = NONE }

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
     * The session failed (after [DashSession.fail] took the failure as the session's own): the line for the ride log when it was a quick entry's session inside the trial, and then the
     * next entry is the old one; null for any other fall. [reason] is the failure's own text, [streaming] whether the stream had begun.
     */
    fun fell(reason: String, streaming: Boolean): String? = synchronized(lock) {
        val started = quickStartedAtMs
        quickStartedAtMs = NONE
        if (started == NONE) return null
        val afterMs = clockMs() - started
        if (afterMs !in 0..TRIAL_MS) return null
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
