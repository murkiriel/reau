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
) {
    private var shown: PodScreen? = null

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
        lastNav = null
    }

    /** Android Auto's guidance, as the screen of the pod: the session is asked to show it at once. */
    @Synchronized
    fun onGuidance(guidance: NavGuidance) {
        show(adapter.screen(guidance))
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
        show(adapter.refresh())
        session.tick()
        val wakeAt = session.nextWakeMs()
        val wait = if (wakeAt == Long.MAX_VALUE) MAX_WAIT_MS else wakeAt - clockMs()
        return wait.coerceIn(MIN_WAIT_MS, MAX_WAIT_MS)
    }

    /** A screen the pod was already asked for is not asked for again (the session repeats it by itself every second). */
    private fun show(screen: PodScreen) {
        if (screen == shown) return
        shown = screen
        if (screen is PodScreen.Nav) lastNav = screen
        session.show(screen)
    }

    companion object {
        /** The shortest sleep between two ticks (a session that is due now is not asked again in a busy loop). */
        const val MIN_WAIT_MS = 10L

        /** The longest: the adapter's holds (the status screen for 8 s, the held arrow for 10 s) end with the clock, and are looked at this often. */
        const val MAX_WAIT_MS = 1_000L
    }
}
