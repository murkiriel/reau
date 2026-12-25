// SPDX-License-Identifier: AGPL-3.0-only
package com.reau.app.dash.nav

import com.reau.app.aa.DistanceWait
import com.reau.app.aa.NavGuidance
import com.reau.app.aa.proto.NavigationStatus.NavigationManeuver.NavigationType

/**
 * How long the dash's own nav card goes on with the maneuver before, because the distance the new one says is still the old one's ([DistanceWait]). The card before is repeated until the distance comes
 * ([com.reau.app.dash.DashSession.updateNavInfo]), so a new arrow does not go with the metres of a turn already made.
 * - A wait starts when the maneuver changes and the distance does not, and starts over with the next such change. Another road with the same arrow is another maneuver only at [ROAD_M] or less: farther than that Android Auto is putting the street
 *   in other words, and the card changes at once.
 * - A distance that is not known counts as 0 m, which is how the card says it. A route's first maneuver has none before it, and goes at once.
 * - The end of the route, a recalculation and a departure at 0 m go at once, whatever was waiting. Not the departure of the route a recalculation gives: its 0 m says no distance, as on the Pod
 *   ([com.reau.app.pod.PodNavAdapter]), and the recalculation's own card, the compass, stays until the first maneuver has one, for [DEPARTURE_MS] at most.
 * - It ends with the maneuver's own distance, with one that Android Auto says again ([com.reau.app.dash.DashSession.onDistanceSettled]), or when the time is up ([LIMIT_MS]; a moment, if the distance
 *   had come ahead of the maneuver).
 *
 * Android Auto says a distance about once a second, and one that comes late comes at one of the next three. The limit is a little past the third: a wait that ends just before it sends the new arrow
 * with the old distance, and the right one only at the next second. A maneuver that lasts three seconds with no distance of its own is the price, for it is never drawn. Of 1,077 changes of maneuver
 * in recorded rides, 380 went with a distance that was more than 30 m wrong with no wait, and 39 with this one, which never shows three arrows of a second or more.
 */
internal class DashDistanceWait : DistanceWait(LIMIT_MS) {
    /** Whether the last guidance said a distance. The first one of a route did not go up from the 0 m that the card said in its place. */
    private var known = false

    /** Whether the card on the dash is still the compass of a recalculation, going on or ended: the new route has said no distance of its own, only maybe its departure at 0 m. */
    private var recalculated = false

    /** When the new route first said that departure; [NEVER] with none. */
    private var departingSinceMs = NEVER

    /** How much longer the card before stays in the place of the one of [guidance], said at [now]; 0 when that one goes as it is. */
    fun keepMs(guidance: NavGuidance, now: Long): Long {
        // A wait that ran out has put its turn's card on the dash in the compass's place. Not while the departure is held: the compass is on the dash then, whatever wait is left over.
        if (departingSinceMs == NEVER && expired(now)) recalculated = false
        val waits = holds(guidance.copy(distanceToManeuverMeters = guidance.distanceToManeuverMeters.coerceAtLeast(0)), now)
        if (!known) roseAtMs = NEVER
        known = guidance.distanceToManeuverMeters >= 0
        return maxOf(if (waits) leftMs(now) ?: 0L else 0L, departureLeftMs(guidance, waits, now))
    }

    /** How much longer the compass stays in the place of the departure at 0 m of the route a recalculation gave, said by [guidance] at [now]; 0 when it is not that. */
    private fun departureLeftMs(guidance: NavGuidance, waits: Boolean, now: Long): Long {
        val going = guidance.active && !guidance.rerouting
        val departing = recalculated && going && guidance.maneuverType == NavigationType.DEPART.number && guidance.distanceToManeuverMeters <= 0
        recalculated = departing || guidance.active && (guidance.rerouting || recalculated && waits)
        if (!departing) {
            departingSinceMs = NEVER
            return 0L
        }
        if (departingSinceMs == NEVER) departingSinceMs = now
        return (departingSinceMs + DEPARTURE_MS - now).coerceAtLeast(0L)
    }

    /** A 0 m said again is still no distance for that departure: the compass is not let go of. A wait ended here puts its turn's card on the dash, as one that ran out does. */
    override fun settle(): Boolean = departingSinceMs == NEVER && super.settle().also { if (it) recalculated = false }

    override fun note(before: NavGuidance, g: NavGuidance): Boolean {
        if (!startsHere(g)) return switched(before, g, ROAD_M)
        oldMeters = NONE
        return false
    }

    /** A route's departure is where the rider is: 0 m is its own distance. */
    private fun startsHere(g: NavGuidance): Boolean = g.maneuverType == NavigationType.DEPART.number && g.distanceToManeuverMeters == 0

    companion object {
        /** The longest the card before stays. */
        const val LIMIT_MS = 3_100L

        /** The longest the compass stays for the departure of a new route: what the Pod stays on its recalculating screen. */
        private const val DEPARTURE_MS = 8_000L

        /** Up to this distance to the turn another road is another maneuver, not other words for the same one. */
        private const val ROAD_M = 20
    }
}
