package com.reau.app.service

import android.content.Context
import android.media.AudioManager
import com.reau.app.aa.NavGuidance
import com.reau.app.util.MonotonicClock
import kotlin.math.abs

/**
 * How long the Tripper Pod has been away with nothing saying that the rider is there, with no Android in it: the one rule of the pod mode for whatever stops because the bike looks switched off
 * (the screen lit again, [ScreenKeepPanel.absentMs]; the turn off by itself, [ProjectionMachine]; the full screen holding the display on, [holdsScreen]). A Pod that is away is not yet a bike
 * that is off (its battery may be flat) while the rider rides with the map on the phone, so the count starts again at every sign of the rider
 * ([PodRiderSigns]: a touch on REau, a route that moves, a call). A Pod at rest ([Projection.podAtRest]: with no route it ends its link and is on its clock, or was there when the bike was switched off)
 * is what a ride with no route looks like, and also what is left after arriving: it counts, with far longer limits ([screenLimitMs], [stopLimitMs]) than a Pod that is lost (a link fallen with something
 * to show, or never made). Between the two, one lost with something to show that is over since has the longer limit of the turn off alone ([Projection.podIdle]). The limit is always the one of the
 * state now; the count runs from the loss of the link or the last sign, whichever is later. For the screen the Pod going to its clock is a loss, and a link made again at rest, with nothing sent on it, does not end
 * it ([goneMs]). For the turn off that quiet link is a Pod that is there, a bike that is on: it never comes with one up, and counts from when the last one ended ([unlinkedMs]).
 */
internal object PodAway {
    /** With the Pod on its clock the screen is lit again, and held on by the full screen, for this long. */
    const val ON_CLOCK_SCREEN_MS = 30 * 60_000L

    /** With the Pod on its clock the projection does not turn itself off before this long, whatever shorter time the rider picked. */
    const val ON_CLOCK_STOP_MS = 60 * 60_000L

    /** A Pod that is on its way back ([comingBack]) puts the turn off off, for at most this long past the limit: a PIN has 2 minutes, three times at most. */
    const val COMING_BACK_MS = 5 * 60_000L

    /** How long the Pod may be away before the screen is let go: [ON_CLOCK_SCREEN_MS] at rest ([Projection.podAtRest]), else the dash's ([ScreenKeepPanel.limitMs]). The one source of this limit. */
    fun screenLimitMs(onClock: Boolean, noDashStopMinutes: Int): Long = if (onClock) ON_CLOCK_SCREEN_MS else ScreenKeepPanel.limitMs(noDashStopMinutes)

    /** How long before the turn off by itself, from the rider's time [settingMs] (0 or less is never, and stays so): [ON_CLOCK_STOP_MS] at least with nothing to show on the Pod ([Projection.podIdle]). */
    fun stopLimitMs(idle: Boolean, settingMs: Long): Long = if (idle && settingMs > 0) maxOf(settingMs, ON_CLOCK_STOP_MS) else settingMs

    /**
     * The last sign as the turn off by itself counts it: the rider's ([riderSignMs]) and, with a Pod that was linked and is not, the trip history's word that the bike moved ([movedMs]): neither a ride with no route nor one
     * whose Pod is gone is a bike switched off (the owner's decisions of 27 and 28/12/2026). With the history off there is no [movedMs], and it is the rider's sign as it comes. The screen's limit does not ask for this.
     */
    fun stopSignMs(state: Projection, riderSignMs: Long?, movedMs: Long?): Long? =
        if (movedMs == null || state.podLostAtMs == null) riderSignMs else maxOf(movedMs, riderSignMs ?: movedMs)

    /** A link being made again: connecting, in the handshake, or waiting for the PIN. */
    fun comingBack(link: PodLink): Boolean = link == PodLink.CONNECTING || link == PodLink.PIN_NEEDED

    /**
     * How long the Pod has been away for the screen. Null when there is nothing to count: not a running pod mode, or the Pod is linked. Else the time since the latest of: the Pod was last linked
     * ([Projection.podLostAtMs], or [originMs] for a Pod never linked in this run), and the last sign of the rider ([riderSignMs], null when there was none). All on [MonotonicClock].
     */
    fun goneMs(state: Projection, nowMs: Long, originMs: Long, riderSignMs: Long?): Long? {
        if (state.phase != Phase.RUNNING || !state.podMode || state.podLinked) return null
        return since(nowMs, state.podLostAtMs ?: originMs, riderSignMs)
    }

    /**
     * The same for the turn off by itself: null with the quiet link of a Pod on its clock up too ([Projection.podConnected]), and counted from the end of the last link of either kind
     * ([Projection.podUnlinkedAtMs]): with the Pod there the projection stays on, route or no route (the owner's decision of 02/01/2027).
     */
    fun unlinkedMs(state: Projection, nowMs: Long, originMs: Long, riderSignMs: Long?): Long? {
        if (state.phase != Phase.RUNNING || !state.podMode || state.podConnected) return null
        return since(nowMs, state.podUnlinkedAtMs ?: originMs, riderSignMs)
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
        return gone < screenLimitMs(state.podAtRest, noDashStopMinutes)
    }

    private fun since(nowMs: Long, fromMs: Long, riderSignMs: Long?): Long =
        (nowMs - if (riderSignMs == null) fromMs else maxOf(fromMs, riderSignMs)).coerceAtLeast(0L)
}

/**
 * The distances a route has been at in the last [LATELY_MS], to tell a bike that covers ground from a route that only wavers: a distance counts as new when it is more than [WAVER_METERS] from every
 * one remembered. Only the new ones are remembered, so a slow crawl, metre after metre, leaves them behind all the same; a remembered one is kept for as long as the route keeps coming back to it.
 * The distance in all is one scale; the distance to a maneuver is one for each maneuver (and roundabout exit). Not thread safe: [PodRiderSigns] holds its lock.
 */
internal class RouteGround {
    private data class Scale(val total: Boolean, val maneuver: Int = 0, val exit: Int = 0)

    private class Mark(val scale: Scale, val meters: Int, var atMs: Long)

    private val marks = ArrayList<Mark>()

    /** The distances [guidance] said were still the route's at [nowMs]: theirs do not age while nothing else is said. */
    fun stoodUntil(guidance: NavGuidance, nowMs: Long) {
        for ((scale, meters) in distancesOf(guidance)) near(scale, meters).forEach { it.atMs = nowMs }
    }

    /** Takes the distances of [guidance]; true when any of them is new. */
    fun isNew(guidance: NavGuidance, nowMs: Long): Boolean {
        forget(nowMs)
        var new = false
        for ((scale, meters) in distancesOf(guidance)) {
            if (near(scale, meters).isEmpty()) {
                marks += Mark(scale, meters, nowMs)
                new = true
            }
        }
        return new
    }

    /** Whether a distance in all was the route's lately. */
    fun hasTotal(nowMs: Long): Boolean {
        forget(nowMs)
        return marks.any { it.scale.total }
    }

    private fun forget(nowMs: Long) {
        marks.removeAll { nowMs - it.atMs > LATELY_MS }
    }

    private fun near(scale: Scale, meters: Int) = marks.filter { it.scale == scale && abs(it.meters - meters) <= WAVER_METERS }

    private fun distancesOf(guidance: NavGuidance): List<Pair<Scale, Int>> = listOf(
        Scale(total = true) to guidance.distanceRemainingMeters,
        Scale(total = false, guidance.maneuverType, guidance.roundaboutExitNumber) to guidance.distanceToManeuverMeters,
    ).filter { it.second >= 0 }

    companion object {
        /** A change of this many metres or less is the GPS wavering. Small on purpose: a bike that creeps in a queue covers it within a minute or two. */
        const val WAVER_METERS = 30

        /**
         * How long a distance is remembered after the route was last at it: far longer than the seconds of a wavering or of a recalculation, and short enough that a rider who goes back the
         * way they came is seen again within half of it, well under the shortest time of the turn off by itself (5 minutes).
         */
        const val LATELY_MS = 2 * 60_000L
    }
}

/**
 * The last sign that the rider is there, for [PodAway], on [MonotonicClock]; written and read from any thread. A sign of an earlier run does no harm: it is older than the run it would count in.
 * - A touch on any screen or dialog of REau ([touched]).
 * - A route that moves ([guidance]). With the distance in all said, that is a distance (in all, or to a maneuver) the route has not been at lately ([RouteGround]): a few metres to and fro
 *   around a parked bike and a route that goes back and forth between two states are no sign. With no distance in all there is no telling them apart, and the sign is the older, wider one:
 *   an active route that starts, or whose maneuver or distance changes. The time of arrival and the time left change by themselves with the bike standing, and are never one. Android Auto's
 *   last guidance stays "active" for as long as nothing else is said, so a route forgotten on a parked bike holds nothing after the limit.
 * - A call: ringing, or going on ([call], looked at each time the rule is asked; [caller], told at once by Android Auto). No speed of its own: the only one the app has without a permission is worked out from the route's distance.
 */
internal class PodRiderSigns(private val clockMs: () -> Long = MonotonicClock::nowMs) {
    @Volatile private var lastMs: Long? = null
    private var route: NavGuidance? = null
    private val ground = RouteGround()

    fun touched() {
        lastMs = clockMs()
    }

    @Synchronized
    fun guidance(guidance: NavGuidance) {
        val before = route
        route = guidance
        val now = clockMs()
        // What was said last has stood until now, however long ago it was said.
        before?.let { ground.stoodUntil(it, now) }
        if (!guidance.active) return
        val moved = when {
            guidance.distanceRemainingMeters >= 0 -> ground.isNew(guidance, now)
            // A route that was just saying its distance in all and comes back without it (a recalculation, a status on its own) says nothing of the bike.
            ground.hasTotal(now) -> false
            else -> startedOrMoved(before, guidance)
        }
        if (moved) touched()
    }

    private fun startedOrMoved(before: NavGuidance?, now: NavGuidance): Boolean = before == null || !before.active || moved(before, now)

    private fun moved(before: NavGuidance, now: NavGuidance): Boolean =
        now.maneuverType != before.maneuverType || now.roundaboutExitNumber != before.roundaboutExitNumber ||
            now.distanceToManeuverMeters >= 0 && now.distanceToManeuverMeters != before.distanceToManeuverMeters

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
