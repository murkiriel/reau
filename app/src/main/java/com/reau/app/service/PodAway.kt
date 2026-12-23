package com.reau.app.service

import android.content.Context
import android.media.AudioManager
import com.reau.app.aa.NavGuidance
import com.reau.app.util.MonotonicClock

/**
 * How long the Tripper Pod has been away with nothing saying that the rider is there, with no Android in it: the one rule of the pod mode for whatever stops because the bike looks switched off
 * (the screen lit again, [ScreenKeepPanel.absentMs]). A Pod that is away is not yet a bike that is off (its battery may be flat, or it may be on its own clock with no route, its link ended:
 * [Projection.podLinked]) while the rider rides with the map on the phone, so the count starts again at every sign of the rider ([PodRiderSigns]: a touch on REau, a route that moves, a call).
 */
internal object PodAway {
    /**
     * Null when there is nothing to count: not a running pod mode, or the Pod is linked. Else the time since the latest of: the Pod was last linked ([Projection.podLostAtMs], or
     * [originMs] for a Pod never linked in this run), and the last sign of the rider ([riderSignMs], null when there was none). All on [MonotonicClock].
     */
    fun goneMs(state: Projection, nowMs: Long, originMs: Long, riderSignMs: Long?): Long? {
        if (state.phase != Phase.RUNNING || !state.podMode || state.podLinked) return null
        val from = state.podLostAtMs ?: originMs
        return (nowMs - if (riderSignMs == null) from else maxOf(from, riderSignMs)).coerceAtLeast(0L)
    }
}

/**
 * The last sign that the rider is there, for [PodAway], on [MonotonicClock]; written and read from any thread. A sign of an earlier run does no harm: it is older than the run it would count in.
 * - A touch on any screen or dialog of REau ([touched]).
 * - A guidance of an active route that is news ([guidance]). Android Auto's last guidance stays "active" for as long as nothing else is said, and the reader tells only changes of it, so a
 *   route that says nothing new for the whole limit no longer holds anything: a route on a moving bike changes its distance all the time.
 * - A call: ringing, or going on ([call]), looked at each time the rule is asked. No speed of its own: the only one the app has without a permission is worked out from the route's distance.
 */
internal class PodRiderSigns(private val clockMs: () -> Long = MonotonicClock::nowMs) {
    @Volatile private var lastMs: Long? = null

    fun touched() {
        lastMs = clockMs()
    }

    fun guidance(guidance: NavGuidance) {
        if (guidance.active) touched()
    }

    fun call(on: Boolean) {
        if (on) touched()
    }

    /** The last sign, after looking at the call ([onCall]). */
    fun look(onCall: Boolean): Long? {
        call(onCall)
        return lastMs
    }

    /** As [look], with the call read from the phone's audio mode, which needs no permission. */
    fun look(context: Context): Long? = look(runCatching { isCall(context.getSystemService(AudioManager::class.java).mode) }.getOrDefault(false))

    companion object {
        /** A ringing or an ongoing call, of the telephone or of an app. */
        fun isCall(audioMode: Int): Boolean =
            audioMode == AudioManager.MODE_RINGTONE || audioMode == AudioManager.MODE_IN_CALL || audioMode == AudioManager.MODE_IN_COMMUNICATION

        /** The one of the app. */
        val shared = PodRiderSigns()
    }
}
