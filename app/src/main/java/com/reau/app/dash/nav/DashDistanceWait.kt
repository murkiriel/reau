// SPDX-License-Identifier: AGPL-3.0-only
package com.reau.app.dash.nav

import com.reau.app.aa.DistanceWait
import com.reau.app.aa.NavGuidance
import com.reau.app.aa.proto.NavigationStatus.NavigationManeuver.NavigationType

/**
 * How long the dash's own nav card goes on with the maneuver before, because the distance the new one says is still the old one's ([DistanceWait]). The card before is repeated until the distance comes
 * ([com.reau.app.dash.DashSession.updateNavInfo]), so a new arrow does not go with the metres of a turn already made.
 * - A wait starts when the maneuver changes and the distance does not. Another road with the same arrow is another maneuver only at [ROAD_M] or less: farther than that Android Auto is putting the street
 *   in other words, and the card changes at once.
 * - A distance that is not known counts as 0 m, which is how the card says it. A route's first maneuver has none before it, and goes at once.
 * - The end of the route, a recalculation and a departure at 0 m go at once, whatever was waiting. The departure that comes right after a recalculation waits like any other maneuver, for its 0 m can be
 *   the one of the route left behind. The card that stays then is the recalculation's own, the compass, which says nothing wrong.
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

    /** How much longer the card before stays in the place of the one of [guidance], said at [now]; 0 when that one goes as it is. */
    fun keepMs(guidance: NavGuidance, now: Long): Long {
        // The time may have run out with nothing said since: what comes now can be yet another maneuver, with a wait of its own.
        if (expired(now)) oldMeters = NONE
        val waits = holds(guidance.copy(distanceToManeuverMeters = guidance.distanceToManeuverMeters.coerceAtLeast(0)), now)
        if (!known) roseAtMs = NEVER
        known = guidance.distanceToManeuverMeters >= 0
        return if (waits) leftMs(now) ?: 0L else 0L
    }

    override fun note(before: NavGuidance, g: NavGuidance, now: Long) {
        when {
            startsHere(g) -> oldMeters = NONE
            oldMeters == NONE && switched(before, g, ROAD_M) -> {
                oldMeters = g.distanceToManeuverMeters
                sinceMs = now
            }
        }
    }

    /** A route's departure is where the rider is: 0 m is its own distance. */
    private fun startsHere(g: NavGuidance): Boolean = g.maneuverType == NavigationType.DEPART.number && g.distanceToManeuverMeters == 0

    companion object {
        /** The longest the card before stays. */
        const val LIMIT_MS = 3_100L

        /** Up to this distance to the turn another road is another maneuver, not other words for the same one. */
        private const val ROAD_M = 20
    }
}
