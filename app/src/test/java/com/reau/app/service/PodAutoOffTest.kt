package com.reau.app.service

import com.reau.app.aa.NavGuidance
import com.reau.app.pod.PodCompass
import com.reau.app.pod.PodPinDesk
import com.reau.app.pod.PodRig
import com.reau.app.pod.PodScreen
import com.reau.app.pod.PodState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The projection turns itself off in the Tripper Pod mode: the real controller and machine, the real session over a fake pod, all on the rig's clock, which also runs the controller's
 * timers. The rider's time is the one of "Turn off by itself without the dash".
 */
class PodAutoOffTest {
    private class Ride(minutes: Int = 20, known: Boolean = true) {
        val rig = PodRig(paired = true)
        val signs = PodRiderSigns { rig.clock.nowMs }
        var onCall = false
        val told = ArrayList<Int>()
        var stoppedAtMs: Long? = null
        private val timers = ArrayList<Pair<Long, () -> Unit>>()
        private val ports = object : ProjectionController.Ports {
            override fun prepare(): String? = null
            override fun release() = Unit
            override fun startAndroidAuto() = Unit
            override fun stopAndroidAuto() = Unit
            override fun startDash() = Unit
            override fun stopDash() = Unit
            override fun startVideo() = Unit
            override fun stopVideo() = Unit
            override fun startPod() = rig.session.start()
            override fun stopPod() = rig.session.stop()
            override fun schedule(delayMs: Long, action: () -> Unit): () -> Unit {
                val timer = (rig.clock.nowMs + delayMs) to action
                timers += timer
                return { timers.remove(timer) }
            }
        }
        val controller: ProjectionController = ProjectionController(
            ports, {}, onChange = { if (it.phase == Phase.STOPPED && stoppedAtMs == null) stoppedAtMs = rig.clock.nowMs },
            clock = { rig.clock.nowMs }, onNoDashStop = { told += it }, noDashStopMs = { minutes * MINUTE }, riderSignMs = { signs.look(onCall) },
        )
        val running get() = controller.state.phase == Phase.RUNNING

        init {
            rig.pod.advertising = known
            rig.session.events = PodSideEvents(controller::submit, PodPinDesk(), rig.session::submitPin, {}, {}, {}, rig.clock::read, { rig.session.failure })
            controller.submit(ProjectionEvent.StartPodMode)
        }

        fun run(ms: Long) {
            val end = rig.clock.nowMs + ms
            while (rig.clock.nowMs < end) {
                rig.run(minOf(1_000L, end - rig.clock.nowMs))
                timers.filter { it.first <= rig.clock.nowMs }.forEach { if (timers.remove(it)) it.second() }
            }
        }

        fun linkWithScreen() {
            run(5_000L)
            rig.session.show(PodScreen.Compass(PodCompass.N, false))
            run(5_000L)
            assertTrue(controller.state.podLinked)
        }

        /** The pod dies: silent, and the link falls. */
        fun die() {
            rig.pod.loseLink()
            rig.pod.advertising = false
        }
    }

    private companion object {
        const val MINUTE = 60_000L
        const val LOOK = ProjectionController.POD_LOOK_MS
    }

    /** It stopped, told with the rider's minutes, between [fromMs] + the time and one look after it. */
    private fun Ride.assertStopped(minutes: Int, fromMs: Long) {
        assertEquals(listOf(minutes), told)
        assertEquals(Phase.STOPPED, controller.state.phase)
        val at = checkNotNull(stoppedAtMs)
        assertTrue("$at from $fromMs", at - fromMs in minutes * MINUTE..minutes * MINUTE + LOOK)
        assertEquals(PodState.IDLE, rig.session.state)
    }

    @Test
    fun `forgotten in the garage, the pod on its clock and the ignition off, it turns itself off after an hour, whatever shorter time was picked`() {
        for (minutes in listOf(5, 10, 20)) {
            val ride = Ride(minutes)
            ride.run(5_000L)
            assertTrue(ride.rig.runUntil { ride.rig.session.state == PodState.STANDBY })
            val lost = checkNotNull(ride.controller.state.podLostAtMs)
            ride.rig.pod.advertising = false
            ride.run(59 * MINUTE)
            assertTrue("$minutes", ride.running)
            ride.run(2 * MINUTE)
            ride.assertStopped(60, lost)
        }
    }

    @Test
    fun `from the clock to lost - a route starts and the pod does not come back - the rider's time counts from the route's start`() {
        val ride = Ride(minutes = 5)
        ride.run(5_000L)
        assertTrue(ride.rig.runUntil { ride.rig.session.state == PodState.STANDBY })
        ride.rig.pod.advertising = false
        ride.run(40 * MINUTE)
        val start = ride.rig.clock.nowMs
        ride.signs.guidance(NavGuidance(active = true, distanceToManeuverMeters = 500))
        ride.rig.session.show(PodScreen.Compass(PodCompass.N, false))
        ride.run(4 * MINUTE)
        assertTrue(ride.running)
        assertEquals(false, ride.controller.state.podOnClock)
        // It may be found connecting at the look that reaches the time: put off for that look, no more.
        ride.run(2 * MINUTE)
        assertEquals(listOf(5), ride.told)
        assertTrue(checkNotNull(ride.stoppedAtMs) - start in 5 * MINUTE..5 * MINUTE + PodAway.COMING_BACK_MS + LOOK)
    }

    private val lost = 1_000_000L
    private val away = Projection(phase = Phase.RUNNING, podMode = true, pod = PodLink.DROPPED, podWasReady = true, podLostAtMs = lost)

    private fun stops(state: Projection, goneMs: Long, settingMin: Long) =
        ProjectionMachine.step(state, ProjectionEvent.PodAwayDue(null), nowMs = lost + goneMs, noDashStopMs = settingMin * MINUTE).state.phase == Phase.STOPPED

    @Test
    fun `the machine stops at the exact time, on the clock at the longer of the rider's and an hour, never staying never`() {
        val onClock = away.copy(pod = PodLink.READY)
        for (setting in listOf(5L, 10L, 20L)) {
            assertEquals(false, stops(away, setting * MINUTE - 1, setting))
            assertTrue(stops(away, setting * MINUTE, setting))
            assertEquals(false, stops(onClock, 60 * MINUTE - 1, setting))
            assertTrue(stops(onClock, 60 * MINUTE, setting))
        }
        assertEquals("a longer time than the hour is kept", false, stops(onClock, 90 * MINUTE - 1, 90))
        assertTrue(stops(onClock, 90 * MINUTE, 90))
        assertEquals(false, stops(away, 24 * 60 * MINUTE, 0))
        assertEquals(false, stops(onClock, 24 * 60 * MINUTE, 0))
    }

    @Test
    fun `a pod on its way back puts it off, for five minutes past the time at most`() {
        for (link in listOf(PodLink.CONNECTING, PodLink.PIN_NEEDED)) {
            val back = away.copy(pod = link)
            assertEquals("$link", false, stops(back, 20 * MINUTE, 20))
            assertEquals("$link", false, stops(back, 25 * MINUTE - 1, 20))
            assertTrue("$link: stuck there", stops(back, 25 * MINUTE, 20))
        }
        for (link in listOf(PodLink.SCANNING, PodLink.DROPPED, PodLink.GAVE_UP, PodLink.BLUETOOTH_OFF)) assertTrue("$link", stops(away.copy(pod = link), 20 * MINUTE, 20))
    }

    @Test
    fun `a pod that dies in the middle of a route never turns it off while the route moves, and does after the route stops saying anything`() {
        val ride = Ride()
        ride.linkWithScreen()
        ride.die()
        var meters = 90_000
        repeat(180) {
            ride.signs.guidance(NavGuidance(active = true, distanceToManeuverMeters = meters))
            meters -= 100
            ride.run(30_000L)
        }
        assertTrue("an hour and a half with the route moving", ride.running)
        val lastRoute = ride.rig.clock.nowMs - 30_000L
        ride.run(21 * MINUTE)
        ride.assertStopped(20, lastRoute)
    }

    @Test
    fun `the touch and the call start the count again, and a call going on holds it`() {
        val ride = Ride(minutes = 5)
        ride.linkWithScreen()
        ride.die()
        ride.run(4 * MINUTE)
        ride.signs.touched()
        ride.run(4 * MINUTE)
        assertTrue(ride.running)
        ride.onCall = true
        ride.run(30 * MINUTE)
        assertTrue("a call of half an hour", ride.running)
        ride.onCall = false
        val hungUp = ride.rig.clock.nowMs - LOOK
        ride.run(6 * MINUTE)
        ride.assertStopped(5, hungUp)
    }

    @Test
    fun `a pod that falls and comes back many times counts each absence from its own loss`() {
        val ride = Ride(minutes = 5)
        ride.linkWithScreen()
        repeat(6) {
            ride.die()
            ride.run(4 * MINUTE)
            assertTrue("turn $it", ride.running)
            ride.rig.pod.ignition()
            ride.run(MINUTE)
            assertTrue(ride.controller.state.podLinked)
        }
        assertNull(ride.controller.state.podLostAtMs)
        val lost = ride.rig.clock.nowMs
        ride.die()
        ride.run(7 * MINUTE)
        ride.assertStopped(5, lost)
    }

    @Test
    fun `a pod never found turns it off from the start, the giving up of the search changing nothing`() {
        val ride = Ride(known = false)
        ride.run(19 * MINUTE)
        assertTrue(ride.running)
        ride.run(2 * MINUTE)
        ride.assertStopped(20, 0L)
        ride.run(30 * MINUTE)
        assertEquals("told once", listOf(20), ride.told)
    }

    @Test
    fun `with the time on never it never turns off`() {
        val ride = Ride(minutes = 0, known = false)
        ride.run(3 * 60 * MINUTE)
        assertTrue(ride.running)
        assertTrue(ride.told.isEmpty())
    }

    @Test
    fun `a linked pod never turns it off`() {
        val ride = Ride(minutes = 5)
        ride.linkWithScreen()
        ride.run(60 * MINUTE)
        assertTrue(ride.running)
    }

    @Test
    fun `a stop by the rider ends the looks, and a new start counts from its own beginning`() {
        val ride = Ride(minutes = 5, known = false)
        ride.run(4 * MINUTE)
        ride.controller.submit(ProjectionEvent.Stop)
        ride.run(MINUTE)
        ride.stoppedAtMs = null
        val again = ride.rig.clock.nowMs
        ride.controller.submit(ProjectionEvent.StartPodMode)
        ride.run(4 * MINUTE)
        assertTrue(ride.running)
        ride.run(2 * MINUTE)
        ride.assertStopped(5, again)
    }

    @Test
    fun `the dash, the card and the network server do not hear the look at the pod`() {
        for (phase in Phase.entries) for (dash in DashLink.entries) for (server in listOf(false, true)) for (card in listOf(false, true)) {
            val state = Projection(phase = phase, dash = dash, networkServer = server, card = card, dashGoneAtMs = 1L, dashWasReady = true)
            val step = ProjectionMachine.step(state, ProjectionEvent.PodAwayDue(null), nowMs = 100 * 60 * MINUTE, noDashStopMs = MINUTE)
            assertEquals(state, step.state)
            assertTrue(step.effects.isEmpty())
        }
    }

    @Test
    fun `the service hands the controller the rider's signs`() {
        val service = java.io.File("src/main/java/com/reau/app/service/ProjectionService.kt").readText()
        assertTrue("riderSignMs = { PodRiderSigns.shared.look(this) }" in service)
    }
}
