package com.reau.app.trips

import com.reau.app.pod.PodRest
import com.reau.app.pod.PodState
import com.reau.app.service.Phase
import com.reau.app.service.PodAway
import com.reau.app.service.PodLink
import com.reau.app.service.PodLinks
import com.reau.app.service.PodRiderSigns
import com.reau.app.service.Projection
import com.reau.app.service.ProjectionController
import com.reau.app.service.ProjectionEvent
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * A Tripper Pod that is gone in the middle of a ride, and what then turns REau off by itself: the real controller beside the real recorder and its files, on one clock. With the trips recorded the bike that rides on keeps
 * REau on (the owner's decision of 28/12/2026). A bike that stands, whatever else the rider goes on in, a ride with no GPS and one that is not recorded have the turn off of always.
 */
class TripPodLostTest {
    @get:Rule val folder = TemporaryFolder()
    private var rides = 0

    /** REau from Ligar on, in the Pod mode, with [minutes] picked for the turn off by itself; [recorded]: the trip history is on. */
    private inner class Ride(private val minutes: Int, private var recorded: Boolean = true) {
        val trips = TripRig(File(folder.root, "ride ${rides++}"))
        private val signs = PodRiderSigns(::now)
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
            override fun schedule(delayMs: Long, action: () -> Unit): () -> Unit {
                val timer = (now() + delayMs) to action
                timers += timer
                return { timers.remove(timer) }
            }
        }
        private val controller: ProjectionController = ProjectionController(ports, {}, ::changed, ::now, noDashStopMs = { minutes * MINUTE }, riderSignMs = ::sign)
        val running get() = controller.state.phase == Phase.RUNNING

        /** When REau turned itself off. */
        var offMs: Long? = null
            private set

        init {
            controller.submit(ProjectionEvent.StartPodMode)
        }

        fun now(): Long = trips.clock.sinceStartMs()

        /** As the service asks for it. */
        private fun sign(): Long? = PodAway.stopSignMs(controller.state, signs.look(onCall = false), if (recorded) trips.recorder.movedMs else null)

        /** As the recording hears of the projection: it is open while REau is on. */
        private fun changed(state: Projection) {
            if (state.phase == Phase.STOPPED && offMs == null) offMs = now()
            if (!recorded) return
            when {
                state.phase != Phase.RUNNING -> if (trips.phone.isOn()) trips.turnOff()
                trips.phone.isOn() -> trips.now(state)
                else -> trips.turnOn(state)
            }
        }

        /** The rider turns the trip history on. */
        fun record() = apply {
            recorded = true
            trips.turnOn(controller.state)
        }

        fun pod(link: PodLink) = apply { controller.submit(ProjectionEvent.PodChanged(link)) }

        /** The route ended: the Pod shows its own clock, and says no more whether the bike is on. */
        fun onClock() = apply { controller.submit(ProjectionEvent.PodChanged(PodLink.READY, onClock = true)) }

        /** The Pod is looked for with nothing to show on it: it was not found at its clock, or the route ended with it away. */
        fun missed() = apply { controller.submit(ProjectionEvent.PodChanged(PodLink.SCANNING, goneAtRest = true)) }

        /** The Pod's session says this of it, with nothing to show. */
        fun told(state: PodState, rest: PodRest) = apply { controller.submit(PodLinks.change(state, null, rest)) }

        /** Where the bike is, as kept. */
        fun spot(): String? = trips.store.parkedPod.read()?.place

        /** [seconds] in which the phone goes at [mps]. */
        fun go(seconds: Int, mps: Double = 15.0, errorM: Float = 5f) = apply {
            repeat(seconds) {
                if (recorded) trips.ride(1, mps, errorM) else trips.clock.pass(1_000)
                timers.filter { it.first <= now() }.forEach { if (timers.remove(it)) it.second() }
            }
        }

        fun stand(seconds: Int) = go(seconds, 0.0)

        fun touch() = apply { signs.touched() }

        /** Whether it turned itself off [minutes] after [fromMs]: at the first look at the Pod from then on. The bike was last seen covering ground up to ten seconds before it stopped. */
        fun wasOffAfter(fromMs: Long) = offMs?.let { it - fromMs in minutes * MINUTE - 11_000..minutes * MINUTE + LOOK } ?: false
    }

    /** Ten minutes with the Pod, in the trip. */
    private fun riding(minutes: Int = 20, recorded: Boolean = true) = Ride(minutes, recorded).pod(PodLink.READY).go(600)

    private fun Ride.onlyTripMs() = trips.trips.single().totals.totalMs

    @Test
    fun `the Pod gone in the middle of a ride, REau stays on while the bike rides and the trip is whole, and standing it has the rider's time`() {
        for (link in listOf(PodLink.DROPPED, PodLink.SCANNING, PodLink.BLUETOOTH_OFF, PodLink.GAVE_UP)) {
            val ride = riding(minutes = 5).pod(link).go(3 * 3_600).stand(100).go(3_600)
            assertTrue("$link: four hours with no Pod", ride.running)
            val arrived = ride.now()
            ride.stand(280)
            assertTrue("$link", ride.running)
            ride.stand(60)
            assertTrue("$link: ${ride.offMs} from $arrived", ride.wasOffAfter(arrived))
            assertEquals("$link", (600 + 3 * 3_600 + 100 + 3_600) * 1_000, ride.onlyTripMs())
            assertFalse("$link", ride.trips.phone.gps)
        }
    }

    @Test
    fun `with the bike parked and the Pod gone with it, a walk and another vehicle change nothing of when REau turns itself off, and are in no trip`() {
        val leaving = mapOf<String, Ride.() -> Ride>(
            "nobody" to { stand(2 * 3_600) },
            "a walk" to { stand(310).go(2 * 3_600, 1.4) },
            "a car" to { stand(310).go(2 * 3_600, 20.0) },
            "a walk at once, in a hurry, and a car from where it ends" to { go(310, 3.9).go(2 * 3_600, 20.0) },
        )
        for (minutes in listOf(5, 20)) for ((what, leave) in leaving) {
            fun parked(recorded: Boolean) = riding(minutes, recorded).stand(20).pod(PodLink.DROPPED).stand(20).leave()
            val ride = parked(recorded = true)
            assertFalse("$what, $minutes min", ride.running)
            assertEquals("$what, $minutes min: as with the history off", parked(recorded = false).offMs, ride.offMs)
            assertEquals("$what, $minutes min", 600_000, ride.onlyTripMs())
        }
    }

    @Test
    fun `with the Pod on its clock a walk away from the parked bike is in no trip and holds nothing on, and the bike does both`() {
        for (mps in listOf(1.4, 2.5, 3.9)) {
            val ride = riding(minutes = 5).onClock().go(300)
            val parked = ride.now()
            ride.stand(30).go(2 * 3_600, mps)
            assertEquals("$mps m/s: an hour from the bike, on its clock", true, ride.offMs?.let { it - parked in PodAway.ON_CLOCK_STOP_MS - 11_000..PodAway.ON_CLOCK_STOP_MS + LOOK })
            assertEquals("$mps m/s", 900_000, ride.onlyTripMs())
        }
        val rides = riding(minutes = 5).onClock().go(300).stand(600).go(3 * 3_600)
        assertTrue("the bike itself, after ten minutes parked", rides.running)
        assertFalse("parked for good", rides.stand(2 * 3_600).running)
        assertEquals((600 + 300 + 600 + 3 * 3_600) * 1_000, rides.onlyTripMs())
    }

    /** The trips as they are without the Pod being missed, in [after] each way of leaving the bike; the GPS is on then ten minutes after, or it is not ([gps]). */
    private fun sameTrips(gps: Boolean, before: Ride.() -> Ride) {
        val after = mapOf<String, Ride.() -> Ride>(
            "parked for good" to { stand(2 * 3_600) },
            "off again after a quarter of an hour" to { stand(900).go(900).stand(2 * 3_600) },
            "a walk" to { stand(310).go(2 * 3_600, 1.4) },
            "a car" to { stand(310).go(2 * 3_600, 20.0) },
        )
        for ((what, leave) in after) {
            fun trips(missed: Boolean) = riding().before().run { if (missed) missed() else this }.leave().trips.trips.map { it.totals.totalMs }
            assertEquals(what, trips(missed = false), trips(missed = true))
        }
        for (missed in listOf(false, true)) assertEquals("$missed", gps, riding().before().run { if (missed) missed() else this }.stand(600).trips.phone.gps)
    }

    @Test
    fun `a Pod found missing from its clock changes nothing of the trips, for the hour that REau stays on`() {
        sameTrips(gps = true) { onClock().stand(45) }
        val ride = riding(minutes = 5).onClock()
        val parked = ride.now()
        ride.stand(45).missed().stand(1_200).go(600)
        val legs = ride.trips.trips.map { it.totals.totalMs }
        assertEquals("twenty minutes parked and off again: $legs", 2, legs.size)
        assertTrue("the bike, as it was seen to leave: $legs", legs.all { it in 590_000..600_000 })
        assertTrue(ride.running)
        val left = ride.stand(2 * 3_600).offMs
        assertTrue("$left from $parked", left != null && left - parked > PodAway.ON_CLOCK_STOP_MS)
    }

    @Test
    fun `the Bluetooth off for a while with the bike away is no Pod that comes, and leaves where the bike is`() {
        for (missed in listOf(false, true)) {
            val ride = riding().stand(30)
            val spot = ride.spot()
            assertNotNull(spot)
            val rest = if (missed) PodRest.GONE else PodRest.CLOCK
            // The quiet link is up, or the Pod went from its clock before.
            ride.told(if (missed) PodState.STANDBY else PodState.READY, rest).stand(if (missed) 60 else 0).told(PodState.BLUETOOTH_OFF, rest)
            ride.stand(600).told(PodState.STANDBY, rest).stand(20).told(PodState.STANDBY, PodRest.GONE).stand(60)
            assertEquals("$missed", spot, ride.spot())
        }
    }

    @Test
    fun `nor does a route that ends with the Pod already lost, for which the GPS goes off as it always did`() {
        sameTrips(gps = false) { pod(PodLink.DROPPED).stand(45) }
    }

    @Test
    fun `what leaves within five minutes of the bike standing is taken for it, up to its own stop of five minutes`() {
        val ride = riding(minutes = 20).stand(20).pod(PodLink.DROPPED).stand(270).go(3_600)
        assertTrue(ride.running)
        val stopped = ride.now()
        ride.stand(310).go(3_600)
        assertTrue("${ride.offMs} from $stopped", ride.wasOffAfter(stopped))
    }

    @Test
    fun `with the GPS lost too it has the rider's time from the last of the way that was seen`() {
        val ride = riding(minutes = 5).pod(PodLink.DROPPED).go(600).go(60, errorM = 60f).go(600)
        val seen = ride.now()
        assertTrue("through a tunnel", ride.running)
        ride.go(3_600, errorM = 60f)
        assertTrue("${ride.offMs} from $seen", ride.wasOffAfter(seen))
        // Out of a longer one it is not known to be the bike any more.
        val out = riding().pod(PodLink.DROPPED).go(600)
        val under = out.now()
        out.go(310, errorM = 60f).go(3_600)
        assertTrue("${out.offMs} from $under", out.wasOffAfter(under))
    }

    @Test
    fun `a touch still counts, and so does the Pod coming back`() {
        val ride = riding(minutes = 5).pod(PodLink.DROPPED).go(600).stand(200).touch()
        val touched = ride.now()
        ride.stand(400)
        assertTrue("${ride.offMs} from $touched", ride.wasOffAfter(touched))
        val back = riding(minutes = 5).pod(PodLink.DROPPED).go(600).stand(200).pod(PodLink.READY).stand(3_600)
        assertTrue(back.running)
        val lost = back.pod(PodLink.DROPPED).now()
        back.stand(400)
        assertTrue("${back.offMs} from $lost", back.wasOffAfter(lost))
    }

    @Test
    fun `with nothing being recorded the bike holds nothing on`() {
        for (minutes in listOf(5, 20)) {
            val off = riding(minutes, recorded = false).pod(PodLink.DROPPED)
            val lost = off.now()
            assertTrue("the history off", off.go(3_600).wasOffAfter(lost))
            val late = riding(minutes, recorded = false).pod(PodLink.DROPPED).record()
            assertEquals("turned on with the Pod gone, it waits for the Pod", off.offMs, late.go(3_600).offMs)
            assertTrue(late.trips.trips.isEmpty())
            val noRoom = riding(minutes).pod(PodLink.DROPPED)
            noRoom.trips.phone.free = 0
            assertTrue("the phone is full, as the next look at it finds", noRoom.go(3_600).wasOffAfter(lost))
            val unseen = Ride(minutes)
            val on = unseen.now()
            assertTrue("a Pod not seen since Ligar", unseen.go(3_600).wasOffAfter(on))
        }
    }

    private companion object {
        const val MINUTE = 60_000L
        const val LOOK = ProjectionController.POD_LOOK_MS + 1_000
    }
}
