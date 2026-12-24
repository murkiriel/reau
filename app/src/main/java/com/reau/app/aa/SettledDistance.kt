// SPDX-License-Identifier: AGPL-3.0-only
package com.reau.app.aa

import com.reau.app.aa.proto.NavigationStatus.NavigationDistance

/**
 * Whether the distance Android Auto has just said settles the one of the maneuver it goes with, so that no other is worth waiting for ([DistanceWait]). Every message that says the maneuvers is followed at
 * once by a distance, which is often still the old maneuver's. What settles it:
 * - The second one with no other message in between, even if it says the same as the first.
 * - Any one, in a route whose app says its distances to the meter (162 where it shows "160 m"): the ones that come late are the rounded ones.
 *
 * It is the best guess, not a proof. In the recorded rides, by the next other distance of the same arrow, the old number said again was right in all the 18 waits it ended. A 0 said again was right in
 * 10 waits of 45 and wrong by more than 30 m in 12. In the other 23 the arrow was over before any other distance came, most of them within two seconds: one of two turns in a row, which is never drawn
 * if it waits longer.
 *
 * The old messages, a turn and its distance each in its own, settle nothing: no recorded ride has them to tell by. Their waits end with another distance or with the time.
 */
internal class SettledDistance {
    private var said = 0
    private var toTheMeter = false

    /** Another message than a distance: the one that follows it may be an old one. */
    fun startOver() {
        said = 0
    }

    /** The route ended: the next one may be of another app. */
    fun forget() {
        toTheMeter = false
    }

    /** Takes a [distance] to the maneuver, just said: whether it settles the wait. True once for each run of them, twice at most. */
    fun settles(distance: NavigationDistance): Boolean {
        said++
        if (saysMore(distance)) toTheMeter = true
        return said == 2 || said == 1 && toTheMeter
    }

    /** Whether the meters of [distance] are not the ones it shows. Only where it shows meters: another unit is never the very same number. */
    private fun saysMore(distance: NavigationDistance): Boolean {
        val shown = distance.displayValue.toIntOrNull().takeIf { distance.displayUnits == NavigationDistance.DistanceUnits.METERS }
        return distance.hasMeters() && shown != null && shown != distance.meters
    }
}
