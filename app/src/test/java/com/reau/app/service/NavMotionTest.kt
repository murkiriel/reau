package com.reau.app.service

import com.reau.app.aa.NavGuidance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Whether the bike was moving a moment ago, from the route's speed: what keeps "Pod lost" from being said at every parking. */
class NavMotionTest {
    private var now = 1_000L
    private val motion = NavMotion({ now }, com.reau.app.stream.NavSpeed())

    private fun route(meters: Int) = NavGuidance(active = true, maneuverType = 8, distanceToManeuverMeters = meters)

    /** A route going down by [metersPerStep] every [stepMs], for [steps] steps from [from]. */
    private fun ride(from: Int, metersPerStep: Int, stepMs: Long, steps: Int) {
        var meters = from
        repeat(steps) {
            motion.onGuidance(route(meters))
            motion.look()
            meters -= metersPerStep
            now += stepMs
        }
    }

    @Test
    fun `with no route there is no speed, and the bike is not taken for moving`() {
        assertFalse(motion.movingRecently())
        now += 60_000
        assertFalse(motion.movingRecently())
    }

    @Test
    fun `a route going down at 60 km per hour says moving, and stays moving for a few seconds after the last reading`() {
        // 100 m every 6 s is 60 km/h.
        ride(from = 2_000, metersPerStep = 100, stepMs = 6_000, steps = 4)
        assertTrue(motion.movingRecently())
        now += 1_000
        assertTrue(motion.movingRecently())
    }

    @Test
    fun `a bike that stopped before the link went is not moving a moment later`() {
        ride(from = 2_000, metersPerStep = 100, stepMs = 6_000, steps = 4)
        // Parked: the same distance said again is no new reading; the link goes, and the window runs out.
        now += 30_000
        assertFalse(motion.movingRecently())
    }

    @Test
    fun `the end of the route ends the ride at once, whatever the speed was a second before`() {
        ride(from = 2_000, metersPerStep = 100, stepMs = 6_000, steps = 4)
        assertTrue(motion.movingRecently())
        motion.onGuidance(NavGuidance.INACTIVE)
        assertFalse(motion.movingRecently())
    }

    @Test
    fun `a bike stopped with the route still on is not moving once its distance has not gone down for 8 seconds, though it was fast a few seconds before`() {
        ride(from = 2_000, metersPerStep = 100, stepMs = 6_000, steps = 4)
        assertTrue(motion.movingRecently())
        // The same distance said again and again: no new reading.
        val stopped = 1_700
        repeat(2) {
            now += 2_500
            motion.onGuidance(route(stopped))
        }
        assertFalse(motion.movingRecently())
    }

    @Test
    fun `a bike that was fast a minute ago and rolls slowly now, its route still going down, is not moving`() {
        ride(from = 2_000, metersPerStep = 100, stepMs = 6_000, steps = 4)
        assertTrue(motion.movingRecently())
        // 10 m every 6 s is 6 km/h: the readings keep coming, and none is a fast one.
        ride(from = 1_690, metersPerStep = 10, stepMs = 6_000, steps = 6)
        assertFalse(motion.movingRecently())
    }

    @Test
    fun `a distance that does not change, the bike at a light, is not moving`() {
        repeat(10) {
            motion.onGuidance(route(500))
            motion.look()
            now += 3_000
        }
        assertFalse(motion.movingRecently())
    }

    @Test
    fun `a slow roll under 10 km per hour is not moving`() {
        // 10 m every 6 s is 6 km/h.
        ride(from = 500, metersPerStep = 10, stepMs = 6_000, steps = 5)
        assertFalse(motion.movingRecently())
    }

    @Test
    fun `a new run forgets the last speed`() {
        ride(from = 2_000, metersPerStep = 100, stepMs = 6_000, steps = 4)
        assertTrue(motion.movingRecently())
        motion.reset()
        assertFalse(motion.movingRecently())
        assertEquals(10.0, NavMotion.FAST_KMH, 0.0)
    }
}
