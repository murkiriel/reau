// SPDX-License-Identifier: AGPL-3.0-only
package com.reau.app.pod

import com.reau.app.aa.DistanceWait
import com.reau.app.aa.NavGuidance
import com.reau.app.aa.proto.NavigationStatus.NavigationManeuver.NavigationType

/**
 * When a guidance's distance is still the old maneuver's ([DistanceWait]), so that [PodNavAdapter] takes it as not known.
 * - A wait starts when the maneuver changes (its type, its roundabout exit, or one road name for another) and the distance does not, and with every recalculation.
 * - It ends with the maneuver's own distance, with the end of the route, or when the time is up ([LIMIT_MS]).
 * - An arrival waits like any maneuver, and a route that ends during the wait of one a few metres away is an arrival ([awaitingArrival]). No wait for the maneuver after an arrival a few metres away: see
 *   [arrivingHere].
 *
 * Android Auto says a distance about once a second, and one that comes late comes at one of the next three. The limit is a little past the third: a wait that ends just before it draws the new arrow
 * with the old distance for an instant. A maneuver that lasts three seconds with no distance of its own is the price, for it is never drawn. One that really is at the old distance does not wait that
 * long: Android Auto says it again ([com.reau.app.aa.SettledDistance]), or had said it a second ahead of the maneuver ([DistanceWait]). In the recorded rides, of 1,363 waits 1,202 ended with the
 * maneuver's own distance, 82 with one that settled it, 13 with the short time of one that had come ahead, and 47 with the time.
 */
internal class PodDistanceWait : DistanceWait(LIMIT_MS) {
    override fun note(before: NavGuidance, g: NavGuidance, now: Long) {
        if (oldMeters == NONE && switched(before, g) && !arrivingHere(before)) {
            oldMeters = g.distanceToManeuverMeters
            sinceMs = now
        }
    }

    /** Whether the wait going on is for an arrival that says a few metres: the route ending now is the rider's arrival, not a lost route. */
    val awaitingArrival: Boolean get() = oldMeters != NONE && !said.rerouting && arrivingHere(said)

    /** An arrival a few metres away. The maneuver after it (a stop on the way) is drawn at once: an arrival leaves no screen to stay on, and the Pod would go to its clock in the middle of the route. */
    private fun arrivingHere(g: NavGuidance): Boolean = g.maneuverType in ARRIVALS && g.distanceToManeuverMeters <= ARRIVING_M

    companion object {
        /** The longest a new maneuver waits for its distance. */
        const val LIMIT_MS = 3_100L

        private const val ARRIVING_M = 20
        private val ARRIVALS = NavigationType.DESTINATION.number..NavigationType.DESTINATION_RIGHT.number
    }
}
