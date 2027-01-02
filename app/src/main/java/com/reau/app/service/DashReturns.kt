package com.reau.app.service

/**
 * What the dash's Wi-Fi coming back is worth while the dash is away, for [ProjectionMachine]. A bike that is switched on has its Wi-Fi up before the dash answers, so the first try on it may
 * well fail, and the tries after it went on at the pace of the absence before: in the ride log of 24/11/2026 the Wi-Fi was back at 02:08:57, the try on it failed 15 s later and the next ones
 * waited 16, 30 and 30 s (after five minutes gone it is a minute). So a return starts the pace of the tries over, whether the dash is waiting for its retry or a try is under way, and with it
 * the clock of the stop by itself, as the bike was on just now.
 *
 * It does not do so without end: a Wi-Fi that comes and goes with the dash never up would be tried at the quick pace for ever, and would put that stop off for ever.
 * - What is told less than [SAME_MS] after a return is that one again (a network is told of up to three times in a few seconds) or a Wi-Fi still settling: worth what the return was.
 * - The first [FULL] returns of an absence are worth all of it. More than that, half a minute apart and with no dash up in between, was not seen in any absence of the ride logs.
 * - After them one return in [LATER_MS] is worth the quick tries alone: at the worst the pace is that of a dash that has just gone. None moves the clock of the stop any more, so the stop comes
 *   within the rider's time of the last of the [FULL] (a Wi-Fi that flaps from the start is stopped a couple of minutes late, not never).
 *
 * The dash up ends the absence, and the next one has them all again ([over]).
 */
internal object DashReturns {
    /** The returns of one absence that start everything over: the key turned, the engine started right after it, and one to spare. */
    const val FULL = 3

    /** The quick tries (2, 4, 8 and 16 s) last this long. */
    const val SAME_MS = 30_000L

    /** As long as the tries of a dash that has just gone stay within half a minute of each other. */
    const val LATER_MS = 5 * 60_000L

    /** [state] with a return of the dash's Wi-Fi at [nowMs] taken for what it is worth; as it was when nothing has failed since the dash was up, or since the start. */
    fun taken(state: Projection, nowMs: Long): Projection {
        if (state.dashRetries == 0 && state.dashGoneAtMs == null) return state
        val lastAt = state.dashReturnAtMs
        val same = lastAt != null && nowMs - lastAt < SAME_MS
        val quick = state.copy(dashRetries = 0, dashReturns = state.dashReturns + if (same) 0 else 1, dashReturnAtMs = if (same) lastAt else nowMs)
        return when {
            quick.dashReturns <= FULL -> quick.copy(dashGoneAtMs = null)
            same || lastAt == null || nowMs - lastAt >= LATER_MS -> quick
            else -> state
        }
    }

    /** How long the dash has been gone as the pace of the tries counts it: since it went ([goneAtMs]), or since the last return taken, when that is later. */
    fun paceGoneMs(state: Projection, goneAtMs: Long, nowMs: Long): Long = nowMs - maxOf(goneAtMs, state.dashReturnAtMs ?: goneAtMs)

    /** The absence is over: its returns are forgotten. */
    fun over(state: Projection): Projection = state.copy(dashReturns = 0, dashReturnAtMs = null)

    /** The ride log's line for a return that was counted between [before] and [after]; null for anything else. */
    fun line(before: Projection, after: Projection): String? {
        val times = after.dashReturns
        if (times <= before.dashReturns) return null
        val stop = if (times <= FULL) "as does the time to stop by itself" else "the time to stop by itself does not"
        return "projection: the bike's Wi-Fi came back with no dash up yet ($times in this absence): the waits between tries start over, $stop"
    }
}
