package com.reau.app.service

import com.reau.app.aa.NavGuidance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Which guidance says that the rider is there ([PodRiderSigns.guidance]), with runs of metres as a route says them: a parked bike whose route was forgotten on one side, a bike in use on the other.
 */
class PodRouteSignsTest {
    private class Route {
        var now = 0L
        val signs = PodRiderSigns { now }

        /** When each sign was. */
        val at = ArrayList<Long>()

        fun say(g: NavGuidance, afterMs: Long = 5_000L) {
            now += afterMs
            signs.guidance(g)
            if (signs.look(onCall = false) == now) at += now
        }

        fun longestWithout(fromMs: Long = 0L): Long = (listOf(fromMs) + at.filter { it >= fromMs } + now).zipWithNext { a, b -> b - a }.max()
    }

    private fun go(total: Int, turn: Int, maneuver: Int = 1) =
        NavGuidance(active = true, maneuverType = maneuver, distanceToManeuverMeters = turn, distanceRemainingMeters = total)

    @Test
    fun `a parked bike whose position wavers by some metres gives no sign after the first`() {
        val route = Route()
        val waver = listOf(0, 12, -9, 4, 21, -6, 15, -14, 8, 0)
        repeat(360) { route.say(go(12_480 + waver[it % waver.size], 340 + waver[(it + 3) % waver.size])) }
        assertEquals(listOf(5_000L), route.at)
    }

    @Test
    fun `a wide wavering stops counting once its values have been said`() {
        val route = Route()
        val waver = listOf(0, 55, -48, 20, 90, -15, 60)
        repeat(360) { route.say(go(8_000 + waver[it % waver.size], 700 + waver[it % waver.size])) }
        assertTrue("${route.at}", route.at.max() <= 40_000L)
    }

    @Test
    fun `whole kilometres to and fro, and a value held for a minute and a half, give no sign after each was said once`() {
        val route = Route()
        repeat(40) { route.say(go(if (it % 2 == 0) 11_000 else 12_000, 2_000), afterMs = 90_000L) }
        assertEquals(listOf(90_000L, 180_000L), route.at)
    }

    @Test
    fun `a route that goes off and on again, saying the same, gives no sign after the first`() {
        val route = Route()
        val bare = NavGuidance(active = true)
        repeat(100) {
            route.say(go(5_200, 300))
            route.say(NavGuidance.INACTIVE_BY_STATUS)
            route.say(bare)
            route.say(bare.copy(maneuverType = 1))
            route.say(bare.copy(maneuverType = 1, distanceToManeuverMeters = 300))
        }
        assertEquals(listOf(5_000L), route.at)
    }

    @Test
    fun `two routes taking turns give no sign after each was said once`() {
        val route = Route()
        repeat(100) { route.say(if (it % 2 == 0) go(5_200, 300, maneuver = 1) else go(6_100, 150, maneuver = 2)) }
        assertEquals(listOf(5_000L, 10_000L), route.at)
    }

    @Test
    fun `a bike creeping in a queue, a few metres at a time, is seen well within the shortest limit`() {
        val route = Route()
        var total = 4_000
        // Half a minute standing, then 8 m: about 1 km in an hour.
        repeat(100) {
            total -= 8
            route.say(go(total, total - 1_000), afterMs = 30_000L)
        }
        assertTrue("${route.longestWithout()}", route.longestWithout() <= 150_000L)
    }

    @Test
    fun `a long light, then away again, is a sign at the first metres`() {
        val route = Route()
        route.say(go(4_000, 500))
        route.say(go(3_960, 460), afterMs = 4 * 60_000L)
        assertEquals(route.now, route.at.last())
    }

    @Test
    fun `riding in the steps of a route, every step is a sign`() {
        val route = Route()
        repeat(100) { route.say(go(20_000 - 100 * it, 900 - 100 * (it % 9))) }
        assertEquals(100, route.at.size)
    }

    @Test
    fun `turning back over the way just ridden is seen again in about a minute`() {
        val route = Route()
        repeat(72) { route.say(go(9_000 - 50 * it, 4_000 - 50 * it)) }
        val turned = route.now
        repeat(72) { route.say(go(5_450 + 50 * it, 450 + 50 * it)) }
        // Half of the two minutes a distance is remembered for, and one step.
        assertTrue("${route.longestWithout(turned)}", route.longestWithout(turned) <= 70_000L)
    }

    @Test
    fun `a route with no distance in all counts every change, as before`() {
        val route = Route()
        // The same turns and the same distances, block after block: with no distance in all they cannot be told from a wavering, and all count.
        repeat(120) { route.say(NavGuidance(active = true, maneuverType = 1, distanceToManeuverMeters = 300 - 100 * (it % 3))) }
        assertEquals(120, route.at.size)
        val turns = Route()
        repeat(120) { turns.say(NavGuidance(active = true, maneuverType = 1 + it % 2)) }
        assertEquals(120, turns.at.size)
    }

    @Test
    fun `with no distance in all, the start, the exit and the distance are signs, the times and a distance gone unknown are not`() {
        val route = Route()
        val turn = NavGuidance(active = true, maneuverType = 1, distanceToManeuverMeters = 300)
        fun signed(g: NavGuidance): Boolean {
            route.say(g)
            return route.at.lastOrNull() == route.now
        }
        assertTrue("the start", signed(turn))
        assertEquals("the times alone", false, signed(turn.copy(timeToManeuverSeconds = 40, timeToArrivalSeconds = 600L)))
        assertTrue("the roundabout's exit", signed(turn.copy(roundaboutExitNumber = 2)))
        assertEquals("a distance that goes unknown", false, signed(turn.copy(roundaboutExitNumber = 2, distanceToManeuverMeters = -1)))
        assertEquals("the end of the route", false, signed(NavGuidance.INACTIVE))
    }

    @Test
    fun `a distance in all that is no longer said stops holding back the rest after a while`() {
        val route = Route()
        route.say(go(5_000, 400))
        route.say(NavGuidance.INACTIVE)
        route.say(NavGuidance(active = true, distanceToManeuverMeters = 800), afterMs = 2 * 60_000L + 1)
        assertEquals(2, route.at.size)
    }
}
