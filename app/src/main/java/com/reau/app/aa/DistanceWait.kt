// SPDX-License-Identifier: AGPL-3.0-only
package com.reau.app.aa

/**
 * Android Auto sends a new maneuver before its distance, and the receiver keeps the distance it had: for a while the guidance says the new arrow at the old maneuver's distance, often "0 m". This says
 * when a guidance's distance is still that old one, so that a screen goes on with what it was showing until the new one comes.
 * - Which new maneuver starts a wait, and what else drops it, is each screen's own rule ([note]): [com.reau.app.pod.PodDistanceWait] and [com.reau.app.dash.nav.DashDistanceWait].
 * - A recalculation always starts one, counted from its end: until the new route's distance comes, the arrow and the distance said are the ones of the route left behind. In the recorded rides it came
 *   within 0.1 s 48 times of 49, and within a second the other time. Android Auto can also recalculate again every second, for minutes, with nothing new said in between: the screen stays on the
 *   recalculation all that time. If nothing comes after the last one, the route goes on as it was, and its arrow is back when the time is up.
 *   When that is the very maneuver and distance of before the recalculation, and they were not waiting themselves, the wait is shorter ([RECALCULATED_LIMIT_MS]): the route most likely went on as it was. In the recorded rides Android Auto
 *   recalculated again within 1.3 s in 487 of 490 times, so the compass does not give way between two of those.
 * - Each new maneuver that comes during a wait starts it over, with the time of its own: two in a row would else say 0 m when the first one's time ran out. All of them together last twice the limit at most.
 * - It ends with a distance other than the old one and other than 0 (Android Auto says 0 for a count that has not begun), with one that is not worth waiting past, whatever it says ([settle]), or when the
 *   time is up ([limitMs]): then the guidance is taken as it is.
 * - The distance can also come first, a second ahead of its maneuver: it goes up by itself, with the old maneuver still on. The maneuver that comes within [AHEAD_MS] of a rise of more than [RISE_M] has its
 *   own distance already, and waits only [AHEAD_LIMIT_MS], for the one that comes with it. In the recorded rides that was so for 106 maneuvers of 108, and the other two said 0 m at once ([limit]).
 *
 * Not for several threads.
 */
internal abstract class DistanceWait(private val limitMs: Long) {
    /** The last guidance given, as it was given. */
    var said: NavGuidance = NavGuidance.INACTIVE
        private set

    /** The old maneuver's distance while a wait goes on, [NONE] with none, and when the wait began. */
    protected var oldMeters = NONE
    private var sinceMs = 0L

    /** When the first of the waits that followed one another without ending began. */
    private var startedMs = 0L

    /** When the distance last went up by itself; [NEVER] once it goes down, or another maneuver comes. */
    protected var roseAtMs = NEVER

    /** Whether the distance of the maneuver said came ahead of it. */
    private var ahead = false

    /** Whether no distance has come since a recalculation: the one said is of the route left behind. */
    private var leftBehind = false

    /** The guidance said before the recalculation, until another maneuver comes or its wait is over; null with none, or with one that was still waiting for its distance. */
    private var recalculatedFrom: NavGuidance? = null

    fun reset() {
        recalculatedFrom = null
        said = NavGuidance.INACTIVE
        oldMeters = NONE
        roseAtMs = NEVER
    }

    /** Takes [g], said at [now]: whether the distance it says is still the old one. */
    fun holds(g: NavGuidance, now: Long): Boolean {
        // A wait whose time ran out with nothing said since is over: what comes now can be yet another maneuver, with a wait of its own.
        if (expired(now)) oldMeters = NONE
        val before = said
        said = g
        when {
            !g.active -> {
                oldMeters = NONE
                recalculatedFrom = null
            }
            g.rerouting -> {
                if (!before.rerouting && oldMeters == NONE) recalculatedFrom = before
                oldMeters = g.distanceToManeuverMeters.coerceAtLeast(NONE)
            }
            before.rerouting -> {
                sinceMs = now
                startedMs = now
            }
            else -> goingOn(before, g, now)
        }
        noteRise(before, g, now)
        if (g.rerouting || oldMeters == NONE) return false
        val meters = g.distanceToManeuverMeters
        if (meters > 0 && meters != oldMeters || now >= deadlineMs) oldMeters = NONE
        return oldMeters != NONE
    }

    /**
     * The distance of [said] is to be taken as its maneuver's own ([SettledDistance]): the wait going on ends, and whether none goes on. Not during a recalculation, whose wait has not begun to count, nor
     * one of the maneuver it gives back: with the old distance said again between two recalculations, the arrow left behind would show for an instant before the compass is back.
     */
    open fun settle(): Boolean {
        if (!said.rerouting && limit() != RECALCULATED_LIMIT_MS) oldMeters = NONE
        return oldMeters == NONE
    }

    /** Takes [g], said at [now] after [before], with the route going and no recalculation: starts a wait, or starts over the one going on. */
    private fun goingOn(before: NavGuidance, g: NavGuidance, now: Long) {
        if (oldMeters == NONE || recalculatedFrom?.let { otherManeuver(it, g) } == true) recalculatedFrom = null
        if (!note(before, g)) return
        if (oldMeters == NONE) {
            oldMeters = g.distanceToManeuverMeters
            startedMs = now
        }
        sinceMs = now
    }

    /**
     * Whether [g], said after [before], is a new maneuver to wait for, one already being waited for or not; or drops the wait going on. The route is going, and neither is a recalculation.
     */
    protected abstract fun note(before: NavGuidance, g: NavGuidance): Boolean

    /**
     * Whether the distance goes up by itself with [g], and, if [g] is another maneuver, whether it had just done so ([ahead]). The first distance of all does not, nor one that is waited for, nor the first
     * one after a recalculation: each of those is the maneuver's it comes with. One that comes when the wait is already over does: in the recorded rides a maneuver came right after such a one 9 times, and
     * it was that maneuver's every time.
     */
    private fun noteRise(before: NavGuidance, g: NavGuidance, now: Long) {
        val up = g.distanceToManeuverMeters - before.distanceToManeuverMeters
        when {
            leftBehind || otherManeuver(before, g) -> {
                ahead = now - roseAtMs <= AHEAD_MS
                roseAtMs = NEVER
            }
            oldMeters != NONE || up < 0 -> roseAtMs = NEVER
            up > RISE_M && before.distanceToManeuverMeters >= 0 -> roseAtMs = now
        }
        leftBehind = g.rerouting || leftBehind && up == 0
    }

    /**
     * How long the wait going on lasts at most. The short times are for the distance that came ahead, and for the maneuver a recalculation gives back: a 0 said before they are over is a count that has
     * not begun, and waits like any other.
     */
    private fun limit(): Long = when {
        said.distanceToManeuverMeters != oldMeters -> limitMs
        ahead -> AHEAD_LIMIT_MS
        recalculatedFrom?.let {
            it.maneuverType == said.maneuverType && it.distanceToManeuverMeters == oldMeters && !otherManeuver(it, said)
        } == true -> RECALCULATED_LIMIT_MS
        else -> limitMs
    }

    /** When the wait going on ends at the latest: its own limit, and never more than twice the longest one after the first of the maneuvers in a row. */
    private val deadlineMs: Long get() = minOf(sinceMs + limit(), startedMs + 2 * limitMs)

    /** How long the wait going on has left; null with none (a recalculation's wait starts when it ends). */
    fun leftMs(now: Long): Long? = if (oldMeters == NONE || said.rerouting) null else deadlineMs - now

    /** Whether a wait has run out of time and the guidance has not been taken again since. */
    fun expired(now: Long): Boolean = oldMeters != NONE && !said.rerouting && now >= deadlineMs

    /**
     * Whether [g] is another maneuver than [before] (its type, its roundabout exit, or one road name for another) with the very distance [before] had. Another road alone counts up to [roadMeters]. Two
     * maneuvers in a row that differ in none of these cannot be told apart, and are taken as one.
     */
    protected fun switched(before: NavGuidance, g: NavGuidance, roadMeters: Int = Int.MAX_VALUE): Boolean {
        val counting = before.active && before.distanceToManeuverMeters >= 0
        return counting && before.distanceToManeuverMeters == g.distanceToManeuverMeters && otherManeuver(before, g, roadMeters)
    }

    protected companion object {
        const val NONE = -1
        const val NEVER = -1_000_000_000L

        /** How long before its maneuver a distance can come: one of Android Auto's seconds, and what they vary. In the recorded rides, some of the older ones were still the old maneuver's. */
        private const val AHEAD_MS = 1_250L

        /** What the same maneuver's distance can go up by: it is rounded, and moves with the position. */
        private const val RISE_M = 20

        /** How long the maneuver a recalculation gives back waits: a little past what separated one recalculation from the next in the recorded rides. */
        private const val RECALCULATED_LIMIT_MS = 1_350L

        /** A little longer than what separates a maneuver from the distance that comes with it. */
        private const val AHEAD_LIMIT_MS = 150L

        private fun otherManeuver(before: NavGuidance, g: NavGuidance, roadMeters: Int = Int.MAX_VALUE): Boolean {
            val arrow = before.maneuverType != g.maneuverType || before.roundaboutExitNumber != g.roundaboutExitNumber
            // A name that only now appears is no other road.
            val road = before.road.isNotEmpty() && before.road != g.road && g.distanceToManeuverMeters <= roadMeters
            return before.maneuverType >= 0 && (arrow || road)
        }
    }
}
