package com.reau.app.service

import com.reau.app.util.MonotonicClock

/**
 * The dash's absence (in the pod mode, the Tripper Pod's) as [ScreenKeepPolicy] needs it, with no Android in it: how long it has been away and how long that may last before the screen is no longer lit
 * again (a bike switched off with the projection left on would otherwise light it for hours: a ride of 05/12, 76 minutes, 394 lights, the battery from 67 % to 30 %).
 */
internal object ScreenKeepPanel {
    /** The dash away this long stops the light when the rider's "Turn off by itself without the dash" is 5 or 10 minutes. */
    const val SHORT_MS = 5 * 60_000L

    /** ... and this long when it is 20 minutes or more, or never (0): the light is not held longer than that. */
    const val LONG_MS = 10 * 60_000L

    private const val SHORT_STOP_MAX_MINUTES = 10

    /** How long the dash has been away ([goneMs]) against how long it may be ([limitMs]). */
    class Absence(val goneMs: Long, val limitMs: Long) {
        /** At the limit the light stops. */
        val over: Boolean get() = goneMs >= limitMs
    }

    /**
     * How long the dash may be away before the light stops, from the rider's [noDashStopMinutes] (5, 10, 20 or 0, never): [SHORT_MS] for 5 and 10, [LONG_MS] for 20 and for never.
     * A value that is not on the list (never stored) counts as the long one.
     */
    fun limitMs(noDashStopMinutes: Int): Long = if (noDashStopMinutes in 1..SHORT_STOP_MAX_MINUTES) SHORT_MS else LONG_MS

    /**
     * How long the dash has been away, or null when it is there (or none is expected). [Projection.dashGoneAtMs] is when a dash that had been ready dropped; with no such instant (the
     * dash never became ready in this projection: the bike was never switched on) the absence counts from the light's own beginning, [sinceStartMs] ago, so that case suspends the
     * light as well. A dash that HAS been ready in this projection and has no drop instant (the bike's network came back and the dash is being tried again: the machine clears the instant)
     * has no absence to count: the start of the light is no measure for it, so the light goes on until a failed try sets the instant again. [nowMs] is on the clock of
     * [Projection.dashGoneAtMs]. A projection that is not running, or that is the network server (no dash is looked for), has no absence. In the pod mode the absence is the Pod's,
     * by [PodAway.goneMs]: since its link was lost, or since the light's beginning for a Pod never linked, and from the last sign of the rider ([riderSignMs]), which the other modes do not read.
     */
    fun absentMs(state: Projection, nowMs: Long, sinceStartMs: Long, riderSignMs: Long? = null): Long? = when {
        state.phase != Phase.RUNNING || state.networkServer -> null
        state.podMode -> PodAway.goneMs(state, nowMs, originMs = nowMs - sinceStartMs.coerceAtLeast(0L), riderSignMs = riderSignMs)
        state.dash == DashLink.READY -> null
        state.dashGoneAtMs != null -> (nowMs - state.dashGoneAtMs).coerceAtLeast(0L)
        state.dashWasReady -> null
        else -> sinceStartMs.coerceAtLeast(0L)
    }

    /** The line for the light stopping because the dash has been away [seconds] s: said once, with the first "nothing" of the episode. */
    fun absentLine(seconds: Long) = "panel absent ${seconds}s"

    /**
     * What [ScreenKeeper] remembers of the dash's absence, with no Android in it, so it can be tested with a clock that is given: when the light went on ([begin]), whether the last
     * decision was "not lit, the dash is away" ([suspended]) and what to say once about it. [now] is the keeper's own clock; [absentMs] is told how long the light has been on (on
     * [now]'s clock) and answers on the projection's clock ([absentNowMs]), which is not the same one.
     */
    class Hold(private val now: () -> Long, private val absentMs: (sinceStartMs: Long) -> Long?) {
        private var startedMs = 0L

        /** The last decision was "not lit, the dash is away" and the screen is still off: the dash coming back lights it. */
        var suspended = false
            private set

        /** The light went on: its absence counts from now, and nothing is held back yet. */
        fun begin() {
            startedMs = now()
            suspended = false
        }

        /** The dash's absence now against [limitMs], or null when the dash is there. */
        fun absence(limitMs: Long): Absence? = absentMs(now() - startedMs)?.let { Absence(it, limitMs) }

        /** Whether the dash has been away past [limitMs]: the lock mode lets the screen go then ([ScreenKeepFront.panelGone]). */
        fun gone(limitMs: Long): Boolean = absence(limitMs)?.over == true

        /**
         * The light was held back for the dash's absence ([suspended]) and the absence is no longer over [limitMs]: the rule is back to normal and the screen that went off while it was
         * held is to be lit now, with nothing else to say so (no screen event comes, and the dash is not ready, so no "dash back" either). It happens when a try of a dash that never
         * was ready in this projection fails: the machine stamps its drop then ([Projection.dashGoneAtMs]) and the count, which was from the light's beginning, starts from that instant,
         * and when the dash is tried again after a network that came back (no absence until a failed try stamps it again).
         */
        fun released(limitMs: Long): Boolean = suspended && absence(limitMs)?.over != true

        /**
         * The decision [why] was taken with [absence]: remembers whether it is a hold-back, and returns the line for the log the first time of an episode (the following ones
         * say nothing more than their `nothing` line), or null.
         */
        fun decided(why: String?, absence: Absence?): String? {
            val noPanel = why == ScreenKeepPolicy.WHY_NO_PANEL
            val first = noPanel && !suspended
            suspended = noPanel
            return if (first) absentLine((absence?.goneMs ?: 0L) / MS_PER_SECOND) else null
        }

        /** The screen is on, or the light is let go: nothing is held back any more. */
        fun forget() {
            suspended = false
        }
    }

    /** How long the dash has been away, on the clock the projection's machine stamps its drop with ([MonotonicClock]); [sinceStartMs] and [riderSignMs] as in [absentMs]. */
    fun absentNowMs(state: Projection, sinceStartMs: Long, nowMs: Long = MonotonicClock.nowMs(), riderSignMs: Long? = null): Long? =
        absentMs(state, nowMs, sinceStartMs, riderSignMs)

    private const val MS_PER_SECOND = 1_000L
}
