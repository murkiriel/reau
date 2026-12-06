package com.reau.app.dash

/**
 * The wait for the first step of a guidance (ride of 28/11/2026, 18:54:40): Android Auto says the navigation is ACTIVE a few tens of ms before its first step
 * (40 ms that time), and until then there is nothing the ring can draw, so [DashSession.updateNavInfo] gives it straight on. That card went to the dash and, 0.33 s
 * later, the right turn replaced it: a wrong arrow for a third of a second at the start of each route.
 *
 * So at the start of a route (no maneuver drawn yet) the first card and the first nav packet wait up to [WAIT_MS] for the step. If it comes, the first card already
 * has the right maneuver; if it does not (Waze, with no turn ahead), the straight arrow goes when the wait is over, as it always did. The wait counts only
 * from the first state of a route: once a step was drawn, or the wait was over, a maneuver that disappears in the middle of the route changes nothing.
 * Time is passed in by the caller (the session's injectable clock), never read here.
 */
class FirstStepWait {
    private var sinceMs = NONE
    private var over = false

    /** A state with nothing the ring can draw and no step drawn before it in this route; true when it STARTS the wait (the first of the route). */
    fun noStep(nowMs: Long): Boolean {
        if (over || sinceMs != NONE) return false
        sinceMs = nowMs
        return true
    }

    /** A maneuver the ring can draw came: ends the wait for the rest of the route; true when it ended one that was still on. */
    fun step(nowMs: Long): Boolean {
        val wasWaiting = waiting(nowMs)
        over = true
        return wasWaiting
    }

    /** Whether the cards and the nav packets are held back now: the wait began, no step came, and [WAIT_MS] has not passed. */
    fun waiting(nowMs: Long): Boolean = !over && sinceMs != NONE && nowMs - sinceMs < WAIT_MS

    /** Whether the wait began, no step came and its time is up: the straight arrow is due. */
    fun due(nowMs: Long): Boolean = !over && sinceMs != NONE && nowMs - sinceMs >= WAIT_MS

    /** The guidance ended: the next one waits again. */
    fun reset() {
        sinceMs = NONE
        over = false
    }

    companion object {
        /** The most a first card waits for the first step. */
        const val WAIT_MS = 300L
        private const val NONE = Long.MIN_VALUE
    }
}
