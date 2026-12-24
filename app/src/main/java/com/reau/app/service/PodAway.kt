package com.reau.app.service

import android.content.Context
import android.media.AudioManager
import com.reau.app.aa.NavGuidance
import com.reau.app.util.MonotonicClock

/**
 * How long the Tripper Pod has been away with nothing saying that the rider is there, with no Android in it: the one rule of the pod mode for whatever stops because the bike looks switched off
 * (the screen lit again, [ScreenKeepPanel.absentMs]; the turn off by itself, [ProjectionMachine]; the full screen holding the display on, [holdsScreen]). A Pod that is away is not yet a bike
 * that is off (its battery may be flat) while the rider rides with the map on the phone, so the count starts again at every sign of the rider
 * ([PodRiderSigns]: a touch on REau, a route that moves, a call). A Pod on its own clock ([Projection.podOnClock]: with no route it ends its link) is what a ride with no route looks like, and also
 * what is left after arriving and switching the bike off: it counts, with far longer limits ([screenLimitMs], [stopLimitMs]) than a Pod that is lost (a link fallen with something to show, or
 * never made). The limit is always the one of the state now; the count runs from the loss of the link (the Pod going to its clock is one) or the last sign, whichever is later.
 */
internal object PodAway {
    /** With the Pod on its clock the screen is lit again, and held on by the full screen, for this long. */
    const val ON_CLOCK_SCREEN_MS = 30 * 60_000L

    /** With the Pod on its clock the projection does not turn itself off before this long, whatever shorter time the rider picked. */
    const val ON_CLOCK_STOP_MS = 60 * 60_000L

    /** A Pod that is on its way back ([comingBack]) puts the turn off off, for at most this long past the limit: a PIN has 2 minutes, three times at most. */
    const val COMING_BACK_MS = 5 * 60_000L

    /** How long the Pod may be away before the screen is let go: [ON_CLOCK_SCREEN_MS] on its clock, else the dash's ([ScreenKeepPanel.limitMs]). The one source of this limit. */
    fun screenLimitMs(onClock: Boolean, noDashStopMinutes: Int): Long = if (onClock) ON_CLOCK_SCREEN_MS else ScreenKeepPanel.limitMs(noDashStopMinutes)

    /** How long before the turn off by itself, from the rider's time [settingMs] (0 or less is never, and stays so). */
    fun stopLimitMs(onClock: Boolean, settingMs: Long): Long = if (onClock && settingMs > 0) maxOf(settingMs, ON_CLOCK_STOP_MS) else settingMs

    /** A link being made again: connecting, in the handshake, or waiting for the PIN. */
    fun comingBack(link: PodLink): Boolean = link == PodLink.CONNECTING || link == PodLink.PIN_NEEDED

    /**
     * Null when there is nothing to count: not a running pod mode, or the Pod is linked. Else the time since the latest of: the Pod was last linked ([Projection.podLostAtMs], or
     * [originMs] for a Pod never linked in this run), and the last sign of the rider ([riderSignMs], null when there was none). All on [MonotonicClock].
     */
    fun goneMs(state: Projection, nowMs: Long, originMs: Long, riderSignMs: Long?): Long? {
        if (state.phase != Phase.RUNNING || !state.podMode || state.podLinked) return null
        return since(nowMs, state.podLostAtMs ?: originMs, riderSignMs)
    }

    /**
     * Whether the Pod's full screen still holds the phone's screen on: always with the Pod linked; else until it has been gone, with no sign of the rider, for the time that stops the screen
     * being lit ([screenLimitMs] of the rider's [noDashStopMinutes]; never, 0, is the dash's long one). With no projection running (before Ligar, or after it turned itself off) the count is from
     * [openedAtMs], when the screen was opened, and from the last sign of the rider all the same.
     */
    fun holdsScreen(
        state: Projection,
        nowMs: Long,
        openedAtMs: Long,
        riderSignMs: Long?,
        noDashStopMinutes: Int,
    ): Boolean {
        if (state.podLinked) return true
        val gone = goneMs(state, nowMs, originMs = state.podRunAtMs, riderSignMs = riderSignMs) ?: since(nowMs, openedAtMs, riderSignMs)
        return gone < screenLimitMs(state.podOnClock, noDashStopMinutes)
    }

    private fun since(nowMs: Long, fromMs: Long, riderSignMs: Long?): Long =
        (nowMs - if (riderSignMs == null) fromMs else maxOf(fromMs, riderSignMs)).coerceAtLeast(0L)
}

/**
 * The last sign that the rider is there, for [PodAway], on [MonotonicClock]; written and read from any thread. A sign of an earlier run does no harm: it is older than the run it would count in.
 * - A touch on any screen or dialog of REau ([touched]).
 * - An active route that starts, or whose maneuver or distance (to the maneuver, or in all) changes ([guidance]). The time of arrival and the time left change by themselves with the bike
 *   standing, and are no sign. Android Auto's last guidance stays "active" for as long as nothing else is said, so a route forgotten on a parked bike holds nothing after the limit.
 * - A call: ringing, or going on ([call], looked at each time the rule is asked; [caller], told at once by Android Auto). No speed of its own: the only one the app has without a permission is worked out from the route's distance.
 */
internal class PodRiderSigns(private val clockMs: () -> Long = MonotonicClock::nowMs) {
    @Volatile private var lastMs: Long? = null
    private var route: NavGuidance? = null

    fun touched() {
        lastMs = clockMs()
    }

    @Synchronized
    fun guidance(guidance: NavGuidance) {
        val before = route
        route = guidance
        if (guidance.active && startedOrMoved(before, guidance)) touched()
    }

    private fun startedOrMoved(before: NavGuidance?, now: NavGuidance): Boolean = before == null || !before.active || moved(before, now)

    private fun moved(before: NavGuidance, now: NavGuidance): Boolean =
        now.maneuverType != before.maneuverType || now.roundaboutExitNumber != before.roundaboutExitNumber ||
            now.distanceToManeuverMeters >= 0 && now.distanceToManeuverMeters != before.distanceToManeuverMeters ||
            now.distanceRemainingMeters >= 0 && now.distanceRemainingMeters != before.distanceRemainingMeters

    fun call(on: Boolean) {
        if (on) touched()
    }

    private var callerUp = false

    /** The call Android Auto tells of, marked as it comes and as it goes: one that begins and ends between two looks still counts, from its end. */
    @Synchronized
    fun caller(present: Boolean) {
        if (present || callerUp) touched()
        callerUp = present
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
