package com.reau.app.service

import android.media.AudioManager
import com.reau.app.pod.PodPinDesk
import com.reau.app.pod.PodRig
import com.reau.app.pod.PodState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The screen kept lit in the Tripper Pod mode (the review of 0.5.0): a Pod that is away stops the light at the same limits as a dash that is away. The real session over a fake pod, what the
 * sides tell the machine, the machine and the keeper's memory of the absence, on the rig's clock. Pure, no Android.
 */
class PodScreenKeepTest {
    private val limit = ScreenKeepPanel.SHORT_MS

    /** A running pod mode: the session's states go to the machine through [PodSideEvents], as in the app. */
    private class Ride(paired: Boolean = true) {
        val rig = PodRig(paired = paired)
        var state = Projection()
        private var lightAtMs = 0L
        val hold = ScreenKeepPanel.Hold({ rig.clock.nowMs }, { since -> ScreenKeepPanel.absentMs(state, lightAtMs + since, since) })

        init {
            on(ProjectionEvent.StartPodMode)
            on(ProjectionEvent.Prepared)
            rig.session.events = PodSideEvents(::on, PodPinDesk(), rig.session::submitPin, {}, {}, {}, rig.clock::read, { rig.session.failure })
            light()
        }

        fun on(event: ProjectionEvent) {
            state = ProjectionMachine.step(state, event, nowMs = rig.clock.nowMs).state
        }

        /** The lock mode goes on now. */
        fun light() {
            lightAtMs = rig.clock.nowMs
            hold.begin()
        }

        /** The keeper's limit now, the rider's time being 5 minutes. */
        val screenLimit get() = PodAway.screenLimitMs(state.podAtRest, 5)

        fun gone(): Long? = hold.absence(screenLimit)?.goneMs

        /** The keeper's decision now, remembered as the keeper remembers it. */
        fun decide(): String? {
            val absence = hold.absence(screenLimit)
            return ScreenKeepPolicy.why(true, null, panel = absence).also { hold.decided(it, absence) }
        }

        /** The ignition off: the pod is silent and the link falls. */
        fun ignitionOff() {
            rig.pod.loseLink()
            rig.pod.advertising = false
        }
    }

    @Test
    fun `a pod that never connected counts from the light's start, through the search and the giving up`() {
        val ride = Ride()
        ride.rig.pod.advertising = false
        ride.rig.session.start()
        ride.light()
        ride.rig.run(limit - 1_000L)
        assertNull("lit under the limit", ride.decide())
        ride.rig.run(1_000L)
        assertEquals(ScreenKeepPolicy.WHY_NO_PANEL, ride.decide())
        ride.rig.run(31 * 60_000L)
        assertEquals(PodState.GAVE_UP, ride.rig.session.state)
        assertEquals(31 * 60_000L + limit, ride.gone())
        assertEquals(ScreenKeepPolicy.WHY_NO_PANEL, ride.decide())
    }

    @Test
    fun `a connected pod with its screen has no absence, however long`() {
        val ride = Ride()
        assertTrue(ride.rig.connect())
        ride.rig.session.show(com.reau.app.pod.PodScreen.Compass(com.reau.app.pod.PodCompass.N, false))
        ride.rig.run(2 * limit)
        assertEquals(PodState.READY, ride.rig.session.state)
        assertNull(ride.gone())
        assertNull(ride.decide())
    }

    @Test
    fun `the ignition off with a screen on counts from the loss, and the tries to reconnect do not start it again`() {
        val ride = Ride()
        assertTrue(ride.rig.connect())
        ride.rig.session.show(com.reau.app.pod.PodScreen.Compass(com.reau.app.pod.PodCompass.N, false))
        ride.rig.run(3_600_000L)
        ride.light()
        ride.ignitionOff()
        ride.rig.run(1_000L)
        val lostAt = checkNotNull(ride.state.podLostAtMs)
        ride.rig.run(limit - 2_000L)
        assertNull("lit under the limit", ride.decide())
        ride.rig.run(1_100L)
        assertEquals(ride.rig.clock.nowMs - lostAt, ride.gone())
        assertEquals(ScreenKeepPolicy.WHY_NO_PANEL, ride.decide())
        assertTrue("it went on trying", ride.rig.pod.connectCalls + ride.rig.pod.scans > 3)
    }

    @Test
    fun `the pod on its clock has no link, so it counts too, lit for 30 minutes - the ignition off at a stop with no route`() {
        val ride = Ride()
        assertTrue(ride.rig.connect())
        // Nothing to show: the pod ends the link by itself and is looked for with a light scan.
        assertTrue(ride.rig.runUntil { ride.rig.session.state == PodState.STANDBY })
        val lostAt = checkNotNull(ride.state.podLostAtMs)
        assertEquals("the app still says the pod is fine", PodLink.READY, ride.state.pod)
        assertTrue(ride.state.podOnClock)
        ride.ignitionOff()
        ride.rig.run(lostAt + 30 * 60_000L - 10L - ride.rig.clock.nowMs)
        assertNull("still lit a moment before", ride.decide())
        ride.rig.run(10L)
        assertEquals(PodState.STANDBY, ride.rig.session.state)
        assertEquals("told as lost by now, with the time of always", PodLink.SCANNING, ride.state.pod)
        assertEquals(30 * 60_000L, ride.gone())
        assertEquals(ScreenKeepPolicy.WHY_NO_PANEL, ride.decide())
    }

    @Test
    fun `linked again with nothing to show, the pod is on its clock still and the 30 minutes go on from the first loss`() {
        val ride = Ride()
        ride.rig.pod.holdsIdleLink = true
        ride.rig.session.show(com.reau.app.pod.PodScreen.Compass(com.reau.app.pod.PodCompass.N, false))
        assertTrue(ride.rig.connect())
        ride.rig.run(40_000L)
        ride.rig.session.show(com.reau.app.pod.PodScreen.Clock)
        assertTrue(ride.rig.runUntil { ride.rig.session.state == PodState.STANDBY })
        val lostAt = checkNotNull(ride.state.podLostAtMs)
        assertTrue(ride.rig.runUntil { ride.rig.ready() })
        assertTrue(ride.state.podOnClock)
        ride.rig.run(lostAt + 30 * 60_000L - 10L - ride.rig.clock.nowMs)
        assertNull("still lit a moment before", ride.decide())
        ride.rig.run(10L)
        assertTrue("the link is up all the while", ride.rig.ready())
        assertEquals(30 * 60_000L, ride.gone())
        assertEquals(ScreenKeepPolicy.WHY_NO_PANEL, ride.decide())
    }

    @Test
    fun `from the clock to lost - the route starts and the pod does not come back - the short limit counts from the route's start`() {
        val ride = Ride()
        assertTrue(ride.rig.connect())
        assertTrue(ride.rig.runUntil { ride.rig.session.state == PodState.STANDBY })
        ride.ignitionOff()
        ride.rig.run(20 * 60_000L)
        assertNull("20 minutes on the clock: lit", ride.decide())
        val signs = PodRiderSigns { ride.rig.clock.nowMs }
        fun gone() = ScreenKeepPanel.absentMs(ride.state, ride.rig.clock.nowMs, 0L, signs.look(onCall = false))
        val start = ride.rig.clock.nowMs
        signs.guidance(com.reau.app.aa.NavGuidance(active = true, distanceToManeuverMeters = 500))
        ride.rig.session.show(com.reau.app.pod.PodScreen.Compass(com.reau.app.pod.PodCompass.N, false))
        ride.rig.run(limit - 10L)
        assertEquals("lost now", false, ride.state.podOnClock)
        assertEquals(limit, ride.screenLimit)
        assertEquals(ride.rig.clock.nowMs - start, gone())
        assertTrue("lit a moment before", checkNotNull(gone()) < limit)
        ride.rig.run(10L)
        assertEquals(limit, gone())
    }

    @Test
    fun `a route over with the pod already lost leaves the limit and the count that the loss had`() {
        val ride = Ride()
        assertTrue(ride.rig.connect())
        ride.rig.session.show(com.reau.app.pod.PodScreen.Compass(com.reau.app.pod.PodCompass.N, false))
        ride.rig.run(60_000L)
        ride.light()
        ride.ignitionOff()
        ride.rig.run(60_000L)
        val lostAt = checkNotNull(ride.state.podLostAtMs)
        ride.rig.session.show(com.reau.app.pod.PodScreen.Clock)
        ride.rig.run(60_000L)
        assertEquals("looked for with nothing to show", PodState.STANDBY, ride.rig.session.state)
        assertTrue(ride.state.podIdle)
        assertEquals(limit, ride.screenLimit)
        ride.rig.run(lostAt + limit - 10L - ride.rig.clock.nowMs)
        assertNull("lit a moment before", ride.decide())
        assertTrue("and the full screen holds the display on", PodAway.holdsScreen(ride.state, ride.rig.clock.nowMs, 0L, null, 5))
        ride.rig.run(10L)
        assertEquals(ScreenKeepPolicy.WHY_NO_PANEL, ride.decide())
        assertEquals(false, PodAway.holdsScreen(ride.state, ride.rig.clock.nowMs, 0L, null, 5))
    }

    @Test
    fun `back on its clock after the Bluetooth, the long limit again, and linked, none`() {
        val ride = Ride()
        assertTrue(ride.rig.connect())
        ride.rig.pod.bluetoothOn = false
        ride.rig.session.bluetoothChanged(false)
        assertEquals("the Bluetooth off is a pod lost", false, ride.state.podOnClock)
        assertEquals("from its clock", 30 * 60_000L, ride.screenLimit)
        ride.rig.pod.bluetoothOn = true
        ride.rig.session.bluetoothChanged(true)
        assertEquals(PodState.STANDBY, ride.rig.session.state)
        assertTrue(ride.state.podOnClock)
        assertEquals(30 * 60_000L, ride.screenLimit)
        ride.rig.pod.ignition()
        ride.rig.session.show(com.reau.app.pod.PodScreen.Compass(com.reau.app.pod.PodCompass.N, false))
        assertTrue(ride.rig.runUntil { ride.rig.ready() })
        assertEquals(false, ride.state.podOnClock)
        assertNull(ride.gone())
    }

    @Test
    fun `the screen's limits, on the clock and lost, for every time the rider can pick`() {
        for (minutes in com.reau.app.settings.REauSettings.NO_DASH_STOP_MINUTES) {
            assertEquals("$minutes", 30 * 60_000L, PodAway.screenLimitMs(true, minutes))
            assertEquals("$minutes", ScreenKeepPanel.limitMs(minutes), PodAway.screenLimitMs(false, minutes))
        }
    }

    @Test
    fun `only a route that starts or whose maneuver or distance changes is a sign, not its times`() {
        var now = 0L
        val signs = PodRiderSigns { now }
        val route = com.reau.app.aa.NavGuidance(active = true, maneuverType = 1, distanceToManeuverMeters = 900, distanceRemainingMeters = 9_000)
        fun said(g: com.reau.app.aa.NavGuidance): Boolean {
            now += 1_000L
            signs.guidance(g)
            return signs.look(onCall = false) == now
        }
        assertTrue("the start of a route", said(route))
        assertEquals("the same", false, said(route))
        assertEquals("the times alone", false, said(route.copy(timeToArrivalSeconds = 600L, estimatedTimeAtArrival = "18:05", timeToManeuverSeconds = 70)))
        assertEquals("the road's name alone", false, said(route.copy(road = "x")))
        assertTrue("the distance to the maneuver", said(route.copy(distanceToManeuverMeters = 800)))
        assertTrue("the distance in all", said(route.copy(distanceToManeuverMeters = 800, distanceRemainingMeters = 8_900)))
        val moved = route.copy(distanceToManeuverMeters = 800, distanceRemainingMeters = 8_900, maneuverType = 2)
        assertTrue("the maneuver", said(moved))
        val exit = moved.copy(roundaboutExitNumber = 3)
        assertTrue("the roundabout's exit", said(exit))
        assertEquals("a distance that goes unknown is no movement", false, said(exit.copy(distanceToManeuverMeters = -1)))
        assertEquals("nor the one in all", false, said(exit.copy(distanceToManeuverMeters = -1, distanceRemainingMeters = -1)))
        assertEquals("the end", false, said(com.reau.app.aa.NavGuidance.INACTIVE))
        assertEquals("back on the same ground at once is a route that wavers, not one that moves", false, said(route))
        said(com.reau.app.aa.NavGuidance.INACTIVE)
        now += RouteGround.LATELY_MS
        assertTrue("a route that starts again later", said(route))
    }

    @Test
    fun `a pod that comes back ends the absence, the held screen is released, and the next loss counts from zero`() {
        val ride = Ride()
        assertTrue(ride.rig.connect())
        assertTrue(ride.rig.runUntil { ride.rig.session.state == PodState.STANDBY })
        ride.rig.run(30 * 60_000L)
        assertEquals(ScreenKeepPolicy.WHY_NO_PANEL, ride.decide())
        assertEquals(false, ride.hold.released(ride.screenLimit))
        // A route begins: a screen is asked for and the pod connects again.
        ride.rig.pod.ignition()
        ride.rig.session.show(com.reau.app.pod.PodScreen.Compass(com.reau.app.pod.PodCompass.N, false))
        assertTrue(ride.rig.runUntil { ride.rig.ready() })
        assertNull(ride.gone())
        assertTrue(ride.hold.released(limit))
        assertNull(ride.decide())
        val before = ride.rig.clock.nowMs
        ride.ignitionOff()
        ride.rig.run(10_000L)
        assertTrue("stamped at this loss", checkNotNull(ride.state.podLostAtMs) >= before)
        assertEquals(ride.rig.clock.nowMs - checkNotNull(ride.state.podLostAtMs), ride.gone())
    }

    @Test
    fun `the phone's Bluetooth off is a pod away, from a link and from before any`() {
        val ride = Ride()
        assertTrue(ride.rig.connect())
        ride.rig.session.show(com.reau.app.pod.PodScreen.Compass(com.reau.app.pod.PodCompass.N, false))
        ride.rig.pod.bluetoothOn = false
        ride.rig.session.bluetoothChanged(false)
        val lostAt = checkNotNull(ride.state.podLostAtMs)
        ride.rig.run(limit)
        assertEquals(ride.rig.clock.nowMs - lostAt, ride.gone())
        // And from before any link: the session waits for the Bluetooth, and the count is the light's.
        val never = Ride()
        never.rig.pod.bluetoothOn = false
        never.rig.session.start()
        never.light()
        never.rig.run(limit)
        assertEquals(PodState.BLUETOOTH_OFF, never.rig.session.state)
        assertEquals(PodLink.BLUETOOTH_OFF, never.state.pod)
        assertNull(never.state.podLostAtMs)
        assertEquals(limit, never.gone())
        assertEquals(ScreenKeepPolicy.WHY_NO_PANEL, never.decide())
    }

    @Test
    fun `the signs of the rider start the count again, a route that stops saying anything does not hold it for ever`() {
        val ride = Ride()
        ride.rig.pod.advertising = false
        ride.rig.session.start()
        var now = 0L
        val signs = PodRiderSigns { now }
        fun gone() = ScreenKeepPanel.absentMs(ride.state, now, sinceStartMs = now, riderSignMs = signs.look(onCall = false))
        now = 7 * 60_000L
        assertEquals(now, gone())
        signs.touched()
        assertEquals("a touch", 0L, gone())
        now += limit
        assertEquals(limit, gone())
        signs.guidance(com.reau.app.aa.NavGuidance(active = true, distanceToManeuverMeters = 900))
        assertEquals("a route that moves", 0L, gone())
        now += limit
        assertEquals("the route says nothing new: over the limit all the same", limit, gone())
        signs.guidance(com.reau.app.aa.NavGuidance.INACTIVE)
        assertEquals("the end of a route is no sign", limit, gone())
        signs.call(false)
        assertEquals(limit, gone())
        assertEquals("a call going on", 0L, ScreenKeepPanel.absentMs(ride.state, now, now, signs.look(onCall = true)))
    }

    @Test
    fun `a call is the ringing, the telephone's and an app's, and nothing else`() {
        for (mode in listOf(AudioManager.MODE_RINGTONE, AudioManager.MODE_IN_CALL, AudioManager.MODE_IN_COMMUNICATION)) assertTrue("$mode", PodRiderSigns.isCall(mode))
        for (mode in listOf(AudioManager.MODE_NORMAL, AudioManager.MODE_INVALID, AudioManager.MODE_CURRENT)) assertEquals("$mode", false, PodRiderSigns.isCall(mode))
    }

    @Test
    fun `the service lights the held screen when the Pod is linked again, and the app's touches and the route are signs`() {
        val main = java.io.File("src/main/java/com/reau/app")
        val service = main.resolve("service/ProjectionService.kt").readText()
        assertTrue("if (after.podLinked && !before.podLinked) screenKeeper.panelBack()" in service)
        assertTrue("podOnClock = { controller.state.podAtRest }," in service)
        assertTrue("PodAway.screenLimitMs(podOnClock(), settings().noDashStopMinutes)" in main.resolve("service/ScreenKeeper.kt").readText())
        assertTrue("riderSignMs = if (state.podMode) PodRiderSigns.shared.look(this) else null" in service)
        assertTrue("PodRiderSigns.shared.guidance(guidance)" in main.resolve("service/PodSides.kt").readText())
        val activity = main.resolve("MainActivity.kt").readText()
        val watch = main.resolve("ui/IdleLockWatch.kt").readText()
        assertTrue("PodRiderSigns.shared.touched()" in watch.substringAfter("fun IdleLockWatch.riderTouched()").substringBefore("}"))
        assertTrue("riderTouched()" in activity.substringAfter("override fun onUserInteraction()").substringBefore("}"))
        assertTrue("LocalUserTouch provides idleWatch::riderTouched" in activity)
    }

    @Test
    fun `the dash mode, the wallpaper and the network server answer exactly as before`() {
        // The rule of 0.5.0 before this change, written out: it is what every state that is not the pod mode must still answer.
        fun before(state: Projection, nowMs: Long, sinceStartMs: Long): Long? = when {
            state.phase != Phase.RUNNING || state.networkServer || state.dash == DashLink.READY -> null
            state.dashGoneAtMs != null -> (nowMs - state.dashGoneAtMs).coerceAtLeast(0L)
            state.dashWasReady -> null
            else -> sinceStartMs.coerceAtLeast(0L)
        }
        var seen = 0
        for (phase in Phase.entries) for (dash in DashLink.entries) for (goneAt in listOf(null, 1_000L, 900_000L)) {
            for (wasReady in listOf(false, true)) for (server in listOf(false, true)) for (card in listOf(false, true)) for (pod in PodLink.entries) {
                val state = Projection(
                    phase = phase, dash = dash, dashGoneAtMs = goneAt, dashWasReady = wasReady, networkServer = server, card = card, pod = pod, podWasReady = wasReady,
                )
                for (since in listOf(-5L, 0L, 3_600_000L)) {
                    seen++
                    assertEquals("$state since $since", before(state, 600_000L, since), ScreenKeepPanel.absentMs(state, 600_000L, since))
                    assertEquals("the rider's signs are not read", before(state, 600_000L, since), ScreenKeepPanel.absentMs(state, 600_000L, since, riderSignMs = 599_999L))
                }
            }
        }
        assertTrue("$seen states", seen > 10_000)
    }
}
