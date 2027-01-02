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
    private class Ride(minutes: Int = 20, known: Boolean = true, paired: Boolean = true) {
        val rig = PodRig(paired = paired)
        val signs = PodRiderSigns { rig.clock.nowMs }
        var onCall = false

        /** What the trip history says of the bike ([com.reau.app.trips.TripWatch.movedMs]); null with it off, which is how every test here rides but the ones that say otherwise. */
        var movedMs: Long? = null
        val told = ArrayList<Int>()
        val toldOfTheDash = ArrayList<Int>()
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
            clock = { rig.clock.nowMs }, onNoDashStop = { toldOfTheDash += it }, onNoPodStop = { told += it }, noDashStopMs = { minutes * MINUTE },
            riderSignMs = ::sign,
        )
        val running get() = controller.state.phase == Phase.RUNNING

        /** As the service asks for it. */
        private fun sign(): Long? = PodAway.stopSignMs(controller.state, signs.look(onCall), movedMs)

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

        /** Rides for [ms] with the trip history on: it sees the bike cover ground every ten seconds. */
        fun rideRecorded(ms: Long) = repeat((ms / 10_000L).toInt()) {
            run(10_000L)
            movedMs = rig.clock.nowMs
        }

        /** The pod with no route: back on its clock, its link ended. */
        fun toTheClock() {
            run(5_000L)
            assertTrue(rig.runUntil { rig.session.state == PodState.STANDBY })
            assertTrue(controller.state.podOnClock)
        }

        /** The pod dies: silent, and the link falls. */
        fun die() {
            rig.pod.loseLink()
            rig.pod.advertising = false
        }

        fun bluetoothOff() {
            rig.pod.bluetoothOn = false
            rig.session.bluetoothChanged(false)
        }
    }

    private companion object {
        const val MINUTE = 60_000L
        const val LOOK = ProjectionController.POD_LOOK_MS
    }

    /** It stopped, told with the rider's minutes, between [fromMs] + the time and one look after it. */
    private fun Ride.assertStopped(minutes: Int, fromMs: Long) {
        assertEquals(listOf(minutes), told)
        assertTrue("told as the Pod's, not the dash's", toldOfTheDash.isEmpty())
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
    fun `switched off with nothing to show the pod is told as gone, and keeps the hour it had`() {
        val ride = Ride(minutes = 5)
        ride.toTheClock()
        val ended = checkNotNull(ride.controller.state.podLostAtMs)
        ride.rig.pod.ignitionOff()
        ride.run(MINUTE)
        assertEquals(PodLink.SCANNING, ride.controller.state.pod)
        assertEquals("not told as on its clock any more", false, ride.controller.state.podOnClock)
        assertTrue(ride.controller.state.podAtRest)
        ride.run(58 * MINUTE)
        assertTrue(ride.running)
        ride.run(2 * MINUTE)
        ride.assertStopped(60, ended)
    }

    @Test
    fun `with the pod connected and no route it never turns itself off, and the hour counts from when the pod is gone`() {
        // A pod that keeps the quiet link, as a real one does, and one that ends it over and over.
        for (holds in listOf(true, false)) {
            val ride = Ride(minutes = 5)
            ride.rig.pod.holdsIdleLink = holds
            ride.linkWithScreen()
            ride.rig.session.show(PodScreen.Clock)
            ride.run(4 * 60 * MINUTE)
            assertTrue("$holds: four hours with no route", ride.running)
            assertTrue("$holds: for the screen it is on its clock all along", ride.controller.state.podOnClock)
            if (holds) assertEquals("the quiet link is up", PodState.READY, ride.rig.session.state)
            val off = ride.rig.clock.nowMs
            ride.rig.pod.ignitionOff()
            ride.run(MINUTE)
            val gone = checkNotNull(ride.controller.state.podUnlinkedAtMs)
            assertTrue("$holds: $gone for $off", gone - off in -MINUTE..MINUTE)
            ride.run(57 * MINUTE)
            assertTrue("$holds", ride.running)
            ride.run(3 * MINUTE)
            ride.assertStopped(60, gone)
        }
    }

    @Test
    fun `a pod whose quiet link ends with nothing told is noticed in some four minutes, and the hour counts from there`() {
        for (minutes in listOf(5, 20)) {
            val ride = Ride(minutes)
            ride.rig.pod.holdsIdleLink = true
            ride.run(3 * 60 * MINUTE)
            assertTrue("$minutes: connected, with no route", ride.running && ride.controller.state.podConnected)
            val off = ride.rig.clock.nowMs
            ride.rig.pod.silentLoss()
            ride.rig.pod.ignitionOff()
            ride.run(5 * MINUTE)
            val noticed = checkNotNull(ride.controller.state.podUnlinkedAtMs)
            assertTrue("$minutes: after ${noticed - off} ms", noticed - off in 2 * MINUTE..4 * MINUTE + 11_000L)
            ride.run(noticed + 59 * MINUTE - ride.rig.clock.nowMs)
            assertTrue("$minutes", ride.running)
            ride.run(2 * MINUTE)
            ride.assertStopped(60, noticed)
        }
    }

    /** With nothing to show when the Bluetooth goes off, or a minute after it. */
    private val nothingToShow = listOf<Pair<String, (Ride) -> Unit>>(
        "no route since Ligar" to { ride -> ride.run(10 * MINUTE) },
        "the quiet link of a pod that was switched off and on" to { ride ->
            ride.linkWithScreen()
            ride.rig.session.show(PodScreen.Clock)
            ride.toTheClock()
            ride.run(MINUTE)
            ride.rig.pod.ignitionOff()
            ride.run(5 * MINUTE)
            ride.rig.pod.ignition()
            ride.run(MINUTE)
        },
        "a route that ends with the Bluetooth off" to { ride -> ride.linkWithScreen() },
    )

    @Test
    fun `the Bluetooth off with nothing to show leaves an hour, whatever shorter time was picked, and the pod is looked for when it is on again`() {
        for (minutes in listOf(5, 10, 20)) for ((way, begin) in nothingToShow) {
            val ride = Ride(minutes)
            ride.rig.pod.holdsIdleLink = true
            begin(ride)
            assertTrue("$way, $minutes", ride.controller.state.podLinked)
            ride.bluetoothOff()
            val off = ride.rig.clock.nowMs
            ride.run(MINUTE)
            ride.rig.session.show(PodScreen.Clock)
            ride.run(57 * MINUTE)
            assertTrue("$way, $minutes", ride.running)
            assertEquals(way, PodLink.BLUETOOTH_OFF, ride.controller.state.pod)
            ride.run(3 * MINUTE)
            ride.assertStopped(60, off)
        }
        for ((way, begin) in nothingToShow) {
            val ride = Ride(minutes = 5)
            ride.rig.pod.holdsIdleLink = true
            begin(ride)
            ride.bluetoothOff()
            ride.run(MINUTE)
            ride.rig.session.show(PodScreen.Clock)
            ride.run(20 * MINUTE)
            ride.rig.pod.bluetoothOn = true
            ride.rig.session.bluetoothChanged(true)
            ride.run(20_000L)
            assertEquals("$way: silent since the phone ended its link, it is not told as on its clock for long", PodLink.SCANNING, ride.controller.state.pod)
            ride.rig.pod.ignition()
            ride.run(MINUTE)
            assertTrue(way, ride.controller.state.podLinked)
            ride.run(60 * MINUTE)
            assertTrue("$way: and it holds the projection", ride.running)
        }
    }

    @Test
    fun `and the Bluetooth off leaves the hour to a pod whose PIN was only presumed too`() {
        val ride = Ride(minutes = 5, paired = false)
        ride.rig.pod.holdsIdleLink = true
        ride.rig.pod.answerPin = false
        assertTrue(ride.rig.runUntil { ride.rig.session.state == PodState.PIN_NEEDED })
        assertTrue(ride.rig.session.submitPin("123456"))
        ride.run(MINUTE)
        assertTrue(ride.controller.state.podLinked)
        ride.bluetoothOff()
        val off = ride.rig.clock.nowMs
        ride.run(59 * MINUTE)
        assertTrue(ride.running)
        ride.run(2 * MINUTE)
        ride.assertStopped(60, off)
    }

    @Test
    fun `the Bluetooth off with a route on has the rider's own time, as any pod that is lost`() {
        val ride = Ride(minutes = 5)
        ride.linkWithScreen()
        ride.bluetoothOff()
        val off = ride.rig.clock.nowMs
        ride.run(4 * MINUTE)
        assertTrue(ride.running)
        ride.run(2 * MINUTE)
        ride.assertStopped(5, off)
    }

    @Test
    fun `a pod that cannot be linked to again with no route, its PIN only presumed, keeps the hour from the end of its link`() {
        val ride = Ride(minutes = 5, paired = false)
        ride.rig.pod.holdsIdleLink = true
        ride.rig.pod.answerPin = false
        assertTrue(ride.rig.runUntil { ride.rig.session.state == PodState.PIN_NEEDED })
        assertTrue(ride.rig.session.submitPin("123456"))
        ride.linkWithScreen()
        ride.rig.session.show(PodScreen.Clock)
        assertTrue(ride.rig.runUntil { ride.rig.session.state == PodState.STANDBY })
        val ended = ride.rig.clock.nowMs
        ride.run(59 * MINUTE)
        assertEquals("not looked for", PodState.STANDBY, ride.rig.session.state)
        assertTrue(ride.running)
        ride.run(2 * MINUTE)
        ride.assertStopped(60, ended)
    }

    @Test
    fun `switched off and on with no route the pod is linked again, and the next time it goes has an hour of its own`() {
        val ride = Ride(minutes = 5)
        ride.rig.pod.holdsIdleLink = true
        ride.rig.pod.advertisesForMs = 30_000L
        ride.linkWithScreen()
        ride.rig.session.show(PodScreen.Clock)
        ride.run(40 * MINUTE)
        ride.rig.pod.ignitionOff()
        ride.run(10 * MINUTE)
        assertTrue(ride.controller.state.podGoneAtRest)
        ride.rig.pod.ignition()
        ride.run(MINUTE)
        assertTrue(ride.controller.state.podLinked)
        ride.run(30 * MINUTE)
        assertTrue("past the hour of before", ride.running)
        ride.rig.pod.ignitionOff()
        ride.run(MINUTE)
        val lost = checkNotNull(ride.controller.state.podUnlinkedAtMs)
        ride.run(58 * MINUTE)
        assertTrue(ride.running)
        ride.run(2 * MINUTE)
        ride.assertStopped(60, lost)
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

    @Test
    fun `with the trips recorded a ride with no route whose pod went silent is not turned off, and the hour counts from the last movement`() {
        val ride = Ride(minutes = 5)
        ride.toTheClock()
        ride.rig.pod.ignitionOff()
        ride.rideRecorded(3 * 60 * MINUTE)
        assertTrue("three hours with no route", ride.running)
        val arrived = checkNotNull(ride.movedMs)
        ride.run(59 * MINUTE)
        assertTrue("standing, it has the hour of always", ride.running)
        ride.run(2 * MINUTE)
        ride.assertStopped(60, arrived)
    }

    @Test
    fun `leaving again before the hour is over goes on, and a touch still counts`() {
        val ride = Ride()
        ride.toTheClock()
        ride.rig.pod.ignitionOff()
        ride.rideRecorded(30 * MINUTE)
        ride.run(50 * MINUTE)
        ride.rideRecorded(30 * MINUTE)
        ride.run(50 * MINUTE)
        ride.signs.touched()
        val touched = ride.rig.clock.nowMs
        ride.run(59 * MINUTE)
        assertTrue(ride.running)
        ride.run(2 * MINUTE)
        ride.assertStopped(60, touched)
    }

    @Test
    fun `with the trips recorded a pod that is lost in the middle of a ride does not turn it off, and the rider's time counts from the last movement`() {
        val ride = Ride(minutes = 5)
        ride.linkWithScreen()
        ride.die()
        ride.rideRecorded(3 * 60 * MINUTE)
        assertTrue("three hours with no pod", ride.running)
        assertEquals("it is looked for as long as always", PodLink.GAVE_UP, ride.controller.state.pod)
        val arrived = checkNotNull(ride.movedMs)
        ride.run(4 * MINUTE)
        assertTrue("standing, it has the time of always", ride.running)
        ride.run(2 * MINUTE)
        ride.assertStopped(5, arrived)
    }

    @Test
    fun `with the history off the sign is the rider's as it comes, and the screen never asks for the bike's`() {
        val states = listOf(away, away.copy(pod = PodLink.READY), away.copy(podLostAtMs = null, pod = PodLink.READY), Projection(), Projection(phase = Phase.RUNNING, dash = DashLink.READY))
        for (state in states) for (sign in listOf(null, 0L, 5L, lost, Long.MAX_VALUE)) assertEquals("$state", sign, PodAway.stopSignMs(state, sign, movedMs = null))
        assertNull("nothing is being recorded here", com.reau.app.trips.TripWatch.movedMs())
        for ((name, state) in listOf("on its clock" to away.copy(pod = PodLink.READY), "lost" to away, "given up" to away.copy(pod = PodLink.GAVE_UP))) {
            assertEquals(name, 9L, PodAway.stopSignMs(state, null, movedMs = 9L))
            assertEquals(name, 9L, PodAway.stopSignMs(state, 5L, movedMs = 9L))
            assertEquals(name, 12L, PodAway.stopSignMs(state, 12L, movedMs = 9L))
        }
        for ((name, link) in listOf("linked" to PodLink.READY, "not seen since Ligar" to PodLink.SCANNING)) {
            assertEquals(name, 5L, PodAway.stopSignMs(away.copy(pod = link, podLostAtMs = null), 5L, movedMs = 9L))
            assertNull(name, PodAway.stopSignMs(away.copy(pod = link, podLostAtMs = null), null, movedMs = 9L))
        }
        val main = java.io.File("src/main/java/com/reau/app")
        val askers = main.walkTopDown().filter { it.isFile && it.extension == "kt" && ("stopSignMs(" in it.readText() || "TripWatch.movedMs" in it.readText()) }.map { it.relativeTo(main).path }.toSet()
        assertEquals("the one place that turns REau off", setOf("service/PodAway.kt", "service/ProjectionService.kt"), askers)
    }

    private val lost = 1_000_000L
    private val away = Projection(phase = Phase.RUNNING, podMode = true, pod = PodLink.DROPPED, podWasReady = true, podLostAtMs = lost, podUnlinkedAtMs = lost)

    private fun stops(state: Projection, goneMs: Long, settingMin: Long) =
        ProjectionMachine.step(state, ProjectionEvent.PodAwayDue(null), nowMs = lost + goneMs, noDashStopMs = settingMin * MINUTE).state.phase == Phase.STOPPED

    @Test
    fun `the machine stops at the exact time, on the clock at the longer of the rider's and an hour, never staying never`() {
        val onClock = away.copy(pod = PodLink.READY)
        val over = away.copy(pod = PodLink.SCANNING, podGoneAtRest = true)
        for (setting in listOf(5L, 10L, 20L)) {
            assertEquals(false, stops(away, setting * MINUTE - 1, setting))
            assertTrue(stops(away, setting * MINUTE, setting))
            for (idle in listOf(onClock, over, over.copy(podGoneFromClock = true))) {
                assertEquals(false, stops(idle, 60 * MINUTE - 1, setting))
                assertTrue(stops(idle, 60 * MINUTE, setting))
            }
        }
        assertEquals("a longer time than the hour is kept", false, stops(onClock, 90 * MINUTE - 1, 90))
        assertTrue(stops(onClock, 90 * MINUTE, 90))
        assertEquals(false, stops(away, 24 * 60 * MINUTE, 0))
        assertEquals(false, stops(onClock, 24 * 60 * MINUTE, 0))
    }

    @Test
    fun `with a link of either kind up the machine never stops, and with none it counts from the end of the last one, not from the clock`() {
        val onClock = away.copy(pod = PodLink.READY)
        val quiet = onClock.copy(podUnlinkedAtMs = null)
        val linked = quiet.copy(podLostAtMs = null)
        for ((name, state) in listOf("quiet" to quiet, "linked" to linked)) for (setting in listOf(5L, 20L, 90L)) {
            assertTrue(name, state.podConnected)
            assertEquals("$name, $setting", false, stops(state, 24 * 60 * MINUTE, setting))
        }
        val since = onClock.copy(podUnlinkedAtMs = lost + 45 * MINUTE)
        assertEquals(false, since.podConnected)
        assertEquals("an hour from the clock", false, stops(since, 60 * MINUTE, 5))
        assertEquals(false, stops(since, 105 * MINUTE - 1, 5))
        assertTrue(stops(since, 105 * MINUTE, 5))
        assertEquals("the screen goes on counting from the clock", 60 * MINUTE, PodAway.goneMs(since, lost + 60 * MINUTE, 0L, null))
        assertEquals("with the quiet link up too", 60 * MINUTE, PodAway.goneMs(quiet, lost + 60 * MINUTE, 0L, null))
        val none = listOf(Projection(), Projection(phase = Phase.RUNNING), quiet.copy(phase = Phase.STOPPED), quiet.copy(podMode = false))
        for (state in none) assertEquals("$state", false, state.podConnected)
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
    fun `a route forgotten with the metres wavering turns it off at the rider's time`() {
        val ride = Ride()
        ride.linkWithScreen()
        ride.die()
        val lost = ride.rig.clock.nowMs
        val waver = listOf(0, 12, -9, 4, 21, -6, 15, -14, 8)
        repeat(300) {
            val off = waver[it % waver.size]
            ride.signs.guidance(NavGuidance(active = true, distanceToManeuverMeters = 340 + off, distanceRemainingMeters = 12_480 + off))
            ride.run(5_000L)
        }
        assertEquals(listOf(20), ride.told)
        assertTrue("${ride.stoppedAtMs} from $lost", checkNotNull(ride.stoppedAtMs) - lost in 19 * MINUTE..21 * MINUTE)
    }

    @Test
    fun `a bike creeping in traffic with the pod dead is never turned off`() {
        val ride = Ride(minutes = 5)
        ride.linkWithScreen()
        ride.die()
        var meters = 6_000
        repeat(180) {
            ride.signs.guidance(NavGuidance(active = true, distanceToManeuverMeters = meters - 500, distanceRemainingMeters = meters))
            meters -= 12
            ride.run(30_000L)
        }
        assertTrue("an hour and a half at walking pace and less", ride.running)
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
    fun `a whole call between two looks, then a Pod that does not come back, has an hour from the call's end`() {
        val ride = Ride(minutes = 5)
        ride.run(5_000L)
        assertTrue(ride.rig.runUntil { ride.rig.session.state == PodState.STANDBY })
        ride.rig.pod.advertising = false
        ride.run(40 * MINUTE)
        ride.signs.caller(true)
        ride.rig.session.setCallRinging(true)
        ride.run(10_000L)
        ride.signs.caller(false)
        val hungUp = ride.rig.clock.nowMs
        ride.rig.session.setCallRinging(false)
        assertEquals("the call took the Pod off its clock", false, ride.controller.state.podOnClock)
        ride.run(MINUTE)
        assertTrue("with nothing to show it is looked for as at rest, for the bike switched on again", ride.controller.state.podIdle)
        ride.run(58 * MINUTE)
        assertTrue(ride.running)
        ride.run(2 * MINUTE)
        ride.assertStopped(60, hungUp)
    }

    @Test
    fun `a route that ends on the phone with the bike switched off leaves an hour from the loss, and the bike switched on in it is linked to`() {
        for (back in listOf(false, true)) {
            val ride = Ride(minutes = 5)
            ride.rig.pod.holdsIdleLink = true
            ride.rig.pod.advertisesForMs = 30_000L
            ride.linkWithScreen()
            ride.rig.pod.ignitionOff()
            ride.run(MINUTE)
            val lost = checkNotNull(ride.controller.state.podLostAtMs)
            assertEquals("the rider's time while the route is on", false, ride.controller.state.podIdle)
            ride.run(2 * MINUTE)
            ride.rig.session.show(PodScreen.Clock)
            ride.run(50 * MINUTE)
            assertTrue(ride.running)
            assertEquals("the same absence", lost, ride.controller.state.podLostAtMs)
            if (back) {
                ride.rig.pod.ignition()
                ride.run(MINUTE)
                assertTrue(ride.controller.state.podLinked)
                ride.run(30 * MINUTE)
                assertTrue("past the hour of the loss", ride.running)
            } else {
                ride.run(6 * MINUTE)
                assertTrue(ride.running)
                ride.run(2 * MINUTE)
                ride.assertStopped(60, lost)
            }
        }
    }

    @Test
    fun `the call Android Auto tells of is a sign as it comes and as it goes, and no call is none`() {
        var now = 1_000L
        val signs = PodRiderSigns { now }
        signs.caller(false)
        assertNull(signs.look(false))
        signs.caller(true)
        assertEquals(1_000L, signs.look(false))
        now = 9_000L
        signs.caller(false)
        assertEquals(9_000L, signs.look(false))
        now = 20_000L
        signs.caller(false)
        assertEquals(9_000L, signs.look(false))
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
    fun `the Pod mode says the Pod's words, in the setting and in the notification, and every language has them`() {
        val main = java.io.File("src/main/java/com/reau/app")
        val row = main.resolve("ui/SettingsNoDashStop.kt").readText()
        for (key in listOf("title", "sub", "sub_never", "info")) {
            assertTrue(key, "if (pod) R.string.no_dash_stop_${key}_pod else R.string.no_dash_stop_$key)" in row ||
                "if (pod) R.string.no_dash_stop_${key}_pod else R.string.no_dash_stop_$key\n" in row)
        }
        assertTrue("NoDashStop(s, change, pod) }" in main.resolve("ui/SettingsScreen.kt").readText())
        assertTrue("if (pod) R.plurals.notif_text_no_pod_stopped else R.plurals.notif_text_no_dash_stopped" in main.resolve("service/ProjectionNotification.kt").readText())
        assertTrue("showStoppedNoDash(this, minutes, pod = true)" in main.resolve("service/ProjectionService.kt").readText())
        val folders = java.io.File("src/main/res").listFiles()!!.filter { it.name.startsWith("values") && it.resolve("strings.xml").exists() }
            .filter { "name=\"no_dash_stop_title\"" in it.resolve("strings.xml").readText() }
        assertEquals(10, folders.size)
        for (folder in folders) {
            val xml = folder.resolve("strings.xml").readText()
            for (name in listOf("title", "sub", "sub_never", "info")) assertTrue("${folder.name} $name", "name=\"no_dash_stop_${name}_pod\">" in xml)
            assertTrue(folder.name, "<plurals name=\"notif_text_no_pod_stopped\">" in xml)
        }
    }

    @Test
    fun `the service hands the controller the rider's signs`() {
        val service = java.io.File("src/main/java/com/reau/app/service/ProjectionService.kt").readText()
        assertTrue("riderSignMs = { PodAway.stopSignMs(controller.state, PodRiderSigns.shared.look(this), com.reau.app.trips.TripWatch.movedMs()) }," in service)
        assertEquals("said once: the screen kept lit has its own line, as it was", 1, Regex("movedMs").findAll(service).count())
        assertTrue("riderSignMs = if (state.podMode) PodRiderSigns.shared.look(this) else null)" in service)
    }
}
