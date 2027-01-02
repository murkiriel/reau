package com.reau.app.service

import com.reau.app.pod.PodSession

/**
 * When the voice says "Pod lost" (the owner's decision D6 of 11/12/2026): the pod's link was ready, is not now, and has not come back within [WINDOW_MS], the time the session itself takes to
 * try again by every way it has (the quick tries of 1, 2, 4, 8 and 15 s, then a scan of [PodSession.SCAN_WINDOW_MS] and its pause of [PodSession.SCAN_PAUSE_MS]). A link that is back before that is
 * a quick reconnection and says nothing; a link that is lost says it once, not at every state it goes through while it is gone (scanning, connecting, waiting), and says it again only after a
 * new loss, that is, after the link was ready again. A loss that began with no sign that the bike was moving ([moving]) is said by nobody: the Pod is fed by the bike, so the ignition off at an
 * arrival would make the phrase come at every parking. Nor is a loss with nothing to show on the pod ([Projection.podGoneAtRest]): the rider misses nothing, and it is how every ride with no route ends. A pod
 * that never was ready in this run is not "lost" (the screen says it is being looked for). The words are the rider's own switch's business
 * ([RiderVoice], "Spoken alerts in the headset"): this only says when. Pure: the timer is handed in, so a test drives it with a clock of its own; it may be called from any thread.
 */
internal class PodLostWatch(
    /** Runs the action once, [delayMs] from now, and returns what calls it off. */
    private val schedule: (delayMs: Long, action: () -> Unit) -> (() -> Unit),
    private val speak: () -> Unit,
    /** Whether the bike was moving when the link went ([NavMotion.movingRecently]): with the ignition off at a parking the Pod goes with it, and that is no loss to tell. */
    private val moving: () -> Boolean = { true },
    private val log: (String) -> Unit = {},
) {
    private var callOff: (() -> Unit)? = null
    private var counting = false
    private var told = false
    private var turn = 0

    /** The projection is now [state]: starts the count when the link is lost, ends it when it is back (or the run is over). */
    @Synchronized
    fun changed(state: Projection) {
        if (!lost(state)) {
            callOff?.invoke()
            callOff = null
            counting = false
            // A link that is ready again, or a run that ended, makes the next loss a new one; a link that only changes from one waiting state to another is still the same loss.
            if (state.phase != Phase.RUNNING || !state.podMode || state.pod == PodLink.READY) told = false
            return
        }
        if (counting || told) return
        if (!moving()) {
            // The bike was not moving when the link went (the ignition off at a parking, or no route to say a speed): this loss is not told, and the next one starts clean once the link is ready.
            told = true
            log("pod: the link went with no sign that the bike was moving: the voice does not say it")
            return
        }
        counting = true
        val mine = ++turn
        callOff = schedule(WINDOW_MS) { due(mine) }
    }

    private fun due(mine: Int) {
        val say = synchronized(this) {
            if (mine != turn || !counting) return
            counting = false
            callOff = null
            told = true
            true
        }
        // Outside the lock: the voice may take its own locks and a speech engine may be slow.
        if (say) {
            log("pod: the link has been gone for ${WINDOW_MS / MS_PER_S} s: the voice says it")
            speak()
        }
    }

    /** The run ended with the service: nothing is said after it. */
    @Synchronized
    fun release() {
        turn++
        callOff?.invoke()
        callOff = null
        counting = false
    }

    companion object {
        /** The pod's link must be gone this long, with the session trying all the while, before the voice says it. */
        const val WINDOW_MS = PodSession.SCAN_WINDOW_MS + PodSession.SCAN_PAUSE_MS
        private const val MS_PER_S = 1_000L

        /** Whether [state] is a pod that was ready and is gone with something to show: a running pod mode, a link that is not ready (nor off, which is the stop of the mode). */
        fun lost(state: Projection): Boolean =
            state.phase == Phase.RUNNING && state.podMode && state.podWasReady && !state.podGoneAtRest && state.pod != PodLink.READY && state.pod != PodLink.OFF
    }
}
