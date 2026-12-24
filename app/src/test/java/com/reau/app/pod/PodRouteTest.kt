package com.reau.app.pod

import com.reau.app.R
import com.reau.app.aa.NavGuidance
import com.reau.app.service.Headline
import com.reau.app.ui.ScreenText
import java.time.LocalTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the phone says of the route while the Pod is ready (the owner's decisions of 22/12/2026): ready with no route, waiting with a route and no distance, arrows going. The Pod gets what it got before. */
class PodRouteTest {
    private fun left(meters: Int) = NavGuidance(active = true, maneuverType = 8, distanceToManeuverMeters = meters, distanceRemainingMeters = 5_000)

    private class Rig {
        val pod = PodRig(paired = true)
        val said = ArrayList<PodRoute>()
        val drive = PodDrive(pod.session, PodNavAdapter(pod.clock::read, { LocalTime.of(14, 5) }, { PodNavOptions() }), pod.clock::read, onRoute = { said += it })

        fun run(ms: Long) {
            val end = pod.clock.nowMs + ms
            while (pod.clock.nowMs < end) {
                pod.run(PodRig.SLICE_MS)
                drive.tick()
            }
        }

        fun navFrames(fromMs: Long) = pod.received(fromMs).filter { it.opcode == 0x10 }
    }

    private fun ready() = Rig().also {
        it.pod.session.start()
        assertTrue(it.pod.runUntil { it.pod.ready() })
    }

    @Test
    fun `no route is none, and a route with no distance waits with no frame to the pod, then the arrows`() {
        val rig = ready()
        rig.run(2_000)
        assertEquals(PodRoute.NONE, rig.said.last())
        val at = rig.pod.clock.nowMs
        rig.drive.onGuidance(left(-1))
        rig.run(20_000)
        assertEquals(PodRoute.WAITING_DISTANCE, rig.said.last())
        assertTrue("nothing new goes to the pod, never a 0 m: ${rig.navFrames(at)}", rig.navFrames(at).isEmpty())
        rig.drive.onGuidance(left(30))
        assertEquals(PodRoute.ARROWS, rig.said.last())
        rig.run(2_000)
        assertEquals(PodRoute.ARROWS, rig.said.last())
    }

    @Test
    fun `the route's end, a recalculation and a new run are no waiting`() {
        val rig = ready()
        rig.drive.onGuidance(left(300))
        rig.drive.onGuidance(NavGuidance(active = true, rerouting = true))
        assertEquals(PodRoute.NONE, rig.said.last())
        rig.drive.onGuidance(left(-1))
        assertEquals("the Pod still says recalculating", PodRoute.NONE, rig.said.last())
        rig.run(PodNavAdapter.WAIT_MS + 200)
        assertEquals("it went to its clock, and the distance has not come", PodRoute.WAITING_DISTANCE, rig.said.last())
        rig.drive.onGuidance(NavGuidance.INACTIVE)
        rig.run(20_000)
        assertEquals(PodRoute.NONE, rig.said.last())
        rig.drive.onGuidance(left(-1))
        rig.drive.reset()
        assertEquals(PodRoute.NONE, rig.said.last())
    }

    @Test
    fun `recalculations that alternate every second do not change what the phone says`() {
        val rig = ready()
        rig.drive.onGuidance(left(300))
        rig.drive.onGuidance(left(300).copy(rerouting = true))
        val from = rig.said.size - 1
        repeat(30) {
            rig.run(300)
            rig.drive.onGuidance(left(300))
            rig.run(700)
            rig.drive.onGuidance(left(300).copy(rerouting = true))
        }
        assertEquals(listOf(PodRoute.NONE), rig.said.drop(from).distinct())
        rig.drive.onGuidance(left(300))
        rig.drive.onGuidance(left(900))
        assertEquals(PodRoute.ARROWS, rig.said.last())
    }

    @Test
    fun `a distance that stops coming keeps the arrows while the adapter holds them and then waits`() {
        val rig = ready()
        rig.drive.onGuidance(left(300))
        rig.drive.onGuidance(left(-1))
        assertEquals(PodRoute.ARROWS, rig.said.last())
        rig.run(PodNavAdapter.HOLD_MS + 2_000)
        assertEquals(PodRoute.WAITING_DISTANCE, rig.said.last())
    }

    @Test
    fun `after the arrival nothing is waited for, until a route goes on`() {
        val rig = ready()
        val arrive = NavGuidance(active = true, maneuverType = 39, distanceToManeuverMeters = 10, distanceRemainingMeters = 10)
        rig.drive.onGuidance(arrive)
        assertEquals(PodRoute.ARROWS, rig.said.last())
        for (after in listOf(arrive.copy(distanceToManeuverMeters = -1), NavGuidance(active = true))) {
            rig.drive.onGuidance(after)
            rig.run(2_000)
            assertEquals("$after", PodRoute.NONE, rig.said.last())
        }
        rig.drive.onGuidance(left(-1))
        assertEquals("another maneuver: the route goes on", PodRoute.WAITING_DISTANCE, rig.said.last())
        rig.drive.onGuidance(arrive)
        rig.drive.onGuidance(NavGuidance.INACTIVE)
        rig.drive.onGuidance(arrive.copy(distanceToManeuverMeters = -1))
        assertEquals("a new route after the end of the last waits, whatever it says first", PodRoute.WAITING_DISTANCE, rig.said.last())
    }

    @Test
    fun `the headline says arrows going only when they are`() {
        assertEquals(R.string.headline_pod_idle, ScreenText.headline(Headline.POD_READY, PodRoute.NONE))
        assertEquals(R.string.headline_pod_waiting, ScreenText.headline(Headline.POD_READY, PodRoute.WAITING_DISTANCE))
        assertEquals(R.string.headline_pod_ready, ScreenText.headline(Headline.POD_READY, PodRoute.ARROWS))
        assertEquals("any other headline is as it was", R.string.headline_pod_lost, ScreenText.headline(Headline.POD_LOST, PodRoute.ARROWS))
        assertNotEquals(R.string.headline_pod_idle, R.string.headline_pod_ready)
    }
}
