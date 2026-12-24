package com.reau.app.pod

import com.reau.app.aa.AaCaller
import com.reau.app.aa.NavGuidance

/**
 * What drives a [PodSession] in the pod mode: Android Auto's guidance goes through the [PodNavAdapter] to the screen the pod is asked to show, a ringing call is told
 * to the session, and a periodic [tick] lets the session do what the time asks for and the adapter's own holds end with the clock ([PodNavAdapter.refresh]). No Android
 * in it: the clock, the session's transport and the adapter's options are handed in, so a test drives it with a virtual clock.
 *
 * Whoever uses it calls every function from the one thread the transport works on (the real transport's handler): the session, the adapter and the transport are not for
 * several threads. The loop that calls [tick] again after the time it says is the caller's too (it posts to that same handler).
 */
class PodDrive(
    private val session: PodSession,
    private val adapter: PodNavAdapter,
    private val clockMs: () -> Long,
    /**
     * Called, with the milliseconds to wait, when a new maneuver is held for its distance ([SWITCH_HOLD_MS]): whoever runs the [tick] loop brings the next tick forward to that time, or the held screen
     * would wait for the loop's own pause (up to [MAX_WAIT_MS]). The default does nothing (a test ticks by itself). Before [trial] so that a trailing lambda is the trial's.
     */
    private val wakeIn: (Long) -> Unit = {},
    /** Told what the phone is to say of the route ([PodRoute]) with each screen decided. */
    private val onRoute: (PodRoute) -> Unit = {},
    /**
     * The guidance of a debug build's arrow test ([com.reau.app.devtools.PodArrowTrial]), shown in the place of Android Auto's while it is not null; a release's answers none, always, so nothing
     * of the test is in its path.
     */
    private val trial: () -> NavGuidance? = com.reau.app.devtools.PodArrowTrial::guidance,
) {
    private var shown: PodScreen? = null

    /** A navigation screen of another maneuver than the last screen sent, held since [sinceMs] while its distance may still be on the way. */
    private class Held(val screen: PodScreen.Nav, val sinceMs: Long)

    private var held: Held? = null

    /** The last guidance Android Auto really sent, kept while a test holds the screen: the Pod gets it back when the test ends. */
    private var real: NavGuidance = NavGuidance.INACTIVE

    /** The guidance of the test that was last given to the adapter; null when no test is going. */
    private var trialShown: NavGuidance? = null

    /** A real guidance came while a test held the screen, and the adapter has not seen it yet: it is given when the test ends, even if the test ended before it showed a step. */
    private var realHeld = false

    /** The last maneuver screen the pod was asked for (the stats line says its icon and distance), null before any in this run. */
    @get:Synchronized
    var lastNav: PodScreen.Nav? = null
        private set

    /** A new run of the mode with the same session: no route, no ringing call and nothing asked of the pod from the last one. */
    @Synchronized
    fun reset() {
        adapter.reset()
        session.setCallRinging(false)
        session.show(PodScreen.Clock)
        shown = null
        held = null
        lastNav = null
        real = NavGuidance.INACTIVE
        trialShown = null
        realHeld = false
        onRoute(PodRoute.NONE)
    }

    /** Android Auto's guidance, as the screen of the pod: the session is asked to show it at once. */
    @Synchronized
    fun onGuidance(guidance: NavGuidance) {
        real = guidance
        // A debug build's arrow test holds the screen: Android Auto's guidance waits behind it, and is the Pod's again when the test ends.
        if (trial() != null) {
            realHeld = true
            return
        }
        realHeld = false
        if (trialShown != null) {
            // The test ended since the last tick: the adapter forgets its route before this guidance comes in.
            trialShown = null
            adapter.reset()
        }
        val holding = held != null
        val waiting = adapter.waitLeftMs() != null
        showFrom { adapter.screen(guidance) }
        // A wait for a distance that starts now: the loop comes back when it ends, not at its own pause.
        if (!waiting) adapter.waitLeftMs()?.let(wakeIn)
        // A maneuver held now: the loop comes back at the end of the hold, not at its own pause.
        if (!holding && held != null) wakeIn(SWITCH_HOLD_MS)
    }

    /** The distance of the last guidance is to be taken as its maneuver's own ([com.reau.app.aa.SettledDistance]): a maneuver that waits for one goes now. */
    @Synchronized
    fun onDistanceSettled() {
        // What an arrow test shows is not Android Auto's.
        if (trialShown == null && adapter.waitLeftMs() != null) showFrom { adapter.settled() }
    }

    /** The caller Android Auto says is ringing (null, or one in a call that was answered, is none): the pod draws its call overlay while it rings. */
    @Synchronized
    fun onCaller(caller: AaCaller?) {
        session.setCallRinging(caller != null && !caller.inCall)
    }

    /**
     * Does what the clock asks for (the adapter's holds that end, the session's timers) and says in how many milliseconds to come back: when the session wants (it is always after
     * now), at most [MAX_WAIT_MS] (the adapter's holds are looked at that often) and at least [MIN_WAIT_MS].
     */
    @Synchronized
    fun tick(): Long {
        showFrom { next() }
        session.tick()
        val wakeAt = session.nextWakeMs()
        val now = clockMs()
        val sessionWait = if (wakeAt == Long.MAX_VALUE) MAX_WAIT_MS else wakeAt - now
        val holdWait = held?.let { it.sinceMs + SWITCH_HOLD_MS - now }
        val wait = listOfNotNull(sessionWait, holdWait, adapter.waitLeftMs()).min()
        return wait.coerceIn(MIN_WAIT_MS, MAX_WAIT_MS)
    }

    /** The screen of this tick: the adapter's own holds, or, around a debug build's arrow test, the test's step and then Android Auto's guidance again. */
    private fun next(): PodScreen {
        val test = trial()
        return when {
            test != null && test != trialShown -> adapter.screen(test).also { trialShown = test }
            test != null -> adapter.refresh()
            trialShown != null || realHeld -> {
                // The test's route is not Android Auto's: the adapter forgets it before the real guidance comes in again (also when the test ended before it showed a step).
                if (trialShown != null) adapter.reset()
                trialShown = null
                realHeld = false
                adapter.screen(real)
            }
            else -> adapter.refresh()
        }
    }

    /** Shows the screen that [next] takes from the adapter, and tells [show] whether the adapter was waiting for a distance until now. */
    private fun showFrom(next: () -> PodScreen) {
        val waited = adapter.waitLeftMs() != null
        show(next(), waited)
    }

    /**
     * A screen the pod was already asked for is not asked for again (the session repeats it by itself every second). A navigation screen of another maneuver than the last screen sent (a new
     * arrow, after an arrow or after a status screen) is held for up to [SWITCH_HOLD_MS] for the distance of the new maneuver, which Android Auto sends a moment after its type: it goes at
     * once when a distance different from the held one comes, else when the time is up, and any other screen (or the same one as before the hold) ends the hold and goes at once. So does a maneuver that
     * [waited] for its distance in the adapter already ([PodDistanceWait]).
     */
    private fun show(screen: PodScreen, waited: Boolean) {
        onRoute(adapter.routeOf(screen))
        val now = clockMs()
        val before = held
        held = null
        if (screen == shown) return
        if (!waited && screen is PodScreen.Nav && switchesManeuver(screen)) {
            val since = before?.sinceMs ?: now
            val distanceCame = before != null && before.screen.distance != screen.distance
            if (!distanceCame && now - since < SWITCH_HOLD_MS) {
                held = Held(screen, since)
                return
            }
        }
        send(screen)
    }

    /** Whether [screen] has another arrow than the last screen sent, when that was a navigation or status screen (the compass, the clock and nothing yet have no arrow to change). */
    private fun switchesManeuver(screen: PodScreen.Nav): Boolean = when (val sent = shown) {
        is PodScreen.Nav -> sent.icon != screen.icon
        is PodScreen.Status -> sent.icon != screen.icon
        else -> false
    }

    private fun send(screen: PodScreen) {
        shown = screen
        if (screen is PodScreen.Nav) lastNav = screen
        session.show(screen)
    }

    companion object {
        /** The shortest sleep between two ticks (a session that is due now is not asked again in a busy loop). */
        const val MIN_WAIT_MS = 10L

        /** The longest: the adapter's holds (the status screen for 8 s, the held arrow for 10 s) end with the clock, and are looked at this often. */
        const val MAX_WAIT_MS = 1_000L

        /**
         * How long a new maneuver waits for its distance before it goes with the one it has. Android Auto sends the type of the next maneuver and, 40 to 100 ms later (seen in a ride
         * played through the receiver), its distance: sent at once, the pod would draw the new arrow with the old maneuver's distance for that moment (0 m, or the last 40 m). The wait is
         * a little more than the longest gap seen, and a maneuver whose distance does not come goes as it was before.
         * A distance that is still the old maneuver's waits longer, in the adapter ([PodDistanceWait]), and not here again; this covers the arrow that changes on a screen the adapter does not hold.
         */
        const val SWITCH_HOLD_MS = 150L
    }
}
