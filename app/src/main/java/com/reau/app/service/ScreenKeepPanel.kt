package com.reau.app.service

/**
 * The dash's absence as [ScreenKeepPolicy] needs it, with no Android in it: how long the dash has been away and how long that may last before the screen is no longer lit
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
     * light as well. [nowMs] is on the clock of [Projection.dashGoneAtMs]. A projection that is not running, or that is the network server (no dash is looked for), has no absence.
     */
    fun absentMs(state: Projection, nowMs: Long, sinceStartMs: Long): Long? = when {
        state.phase != Phase.RUNNING || state.networkServer || state.dash == DashLink.READY -> null
        else -> (state.dashGoneAtMs?.let { nowMs - it } ?: sinceStartMs).coerceAtLeast(0L)
    }

    /** The line for the light stopping because the dash has been away [seconds] s: said once, with the first "nothing" of the episode. */
    fun absentLine(seconds: Long) = "panel absent ${seconds}s"
}
