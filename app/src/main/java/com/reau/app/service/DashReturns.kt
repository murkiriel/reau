package com.reau.app.service

/** How many returns of one kind an absence of the dash has had, as [DashReturns] counts them, and when the last of them came. */
data class ReturnCount(val times: Int = 0, val lastAtMs: Long? = null)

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
 * The phone's own radio, switched on again, is worth the same by the same measure: it was what made the tries fail. It says nothing of the bike, so its returns are counted apart and take none of
 * the dash's (the ride logs have no absence with two of them).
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

    /** [state] with a return of the dash's Wi-Fi, or of the phone's [radio], at [nowMs] taken for what it is worth; as it was when nothing has failed since the dash was up, or since the start. */
    fun taken(state: Projection, nowMs: Long, radio: Boolean = false): Projection {
        if (state.dashRetries == 0 && state.dashGoneAtMs == null) return state
        val before = if (radio) state.radioReturns else state.dashReturns
        val sinceMs = before.lastAtMs?.let { nowMs - it } ?: LATER_MS
        val same = sinceMs < SAME_MS
        val count = if (same) before else ReturnCount(before.times + 1, nowMs)
        val quick = if (radio) state.copy(dashRetries = 0, radioReturns = count) else state.copy(dashRetries = 0, dashReturns = count)
        return when {
            count.times <= FULL -> quick.copy(dashGoneAtMs = null)
            same || sinceMs >= LATER_MS -> quick
            else -> state
        }
    }

    /** How long the dash has been gone as the pace of the tries counts it: since it went ([goneAtMs]), or since the last return taken, when that is later. */
    fun paceGoneMs(state: Projection, goneAtMs: Long, nowMs: Long): Long =
        nowMs - listOfNotNull(goneAtMs, state.dashReturns.lastAtMs, state.radioReturns.lastAtMs).max()

    /** The absence is over: its returns are forgotten. */
    fun over(state: Projection): Projection = state.copy(dashReturns = ReturnCount(), radioReturns = ReturnCount())

    /** The ride log's line for a return that was counted between [before] and [after]; null for anything else. */
    fun line(before: Projection, after: Projection): String? {
        val (what, times) = when {
            after.dashReturns.times > before.dashReturns.times -> "the bike's Wi-Fi came back" to after.dashReturns.times
            after.radioReturns.times > before.radioReturns.times -> "the phone's Wi-Fi is on again" to after.radioReturns.times
            else -> return null
        }
        val stop = if (times <= FULL) "as does the time to stop by itself" else "the time to stop by itself does not"
        return "projection: $what with no dash up yet ($times in this absence): the waits between tries start over, $stop"
    }

    /** The ride log's line for a wait that [event] cut short; null when it cut none, and when the projection stops ([effects]) instead of trying the dash. */
    fun cutLine(event: ProjectionEvent, effects: List<ProjectionEffect>): String? {
        if (ProjectionEffect.CancelDashRetry !in effects || ProjectionEffect.StartDash !in effects) return null
        val why = if (event is ProjectionEvent.WifiRadio) "the phone's Wi-Fi is on again" else "the bike's Wi-Fi is back or the dash was seen"
        return "projection: $why: the dash is tried now, not when the wait ends"
    }
}
