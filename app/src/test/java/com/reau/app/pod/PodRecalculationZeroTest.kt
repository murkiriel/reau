package com.reau.app.pod

import com.google.protobuf.Message
import com.reau.app.aa.AapControlNavigation
import com.reau.app.aa.AapMessage
import com.reau.app.aa.Channel
import com.reau.app.aa.NavGuidance
import com.reau.app.aa.proto.NavigationStatus
import com.reau.app.aa.proto.NavigationStatus.NavigationClusterStatus.NavigationStatusEnum
import com.reau.app.aa.proto.NavigationStatus.NavigationDistance.DistanceUnits
import com.reau.app.aa.proto.NavigationStatus.NavigationManeuver.NavigationType
import java.time.LocalTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Right after a recalculation Google Maps sends the departure of the new route with the distance "0" and no meters (seen three times in a ride of 22/12/2026), and the receiver reads it as
 * 0: the pod drew "departure, 0 m" for about 1.5 s. It can also end a recalculation and begin another every second, for minutes. The messages go through the real receiver to the drive, with the gaps
 * that they had between them.
 */
class PodRecalculationZeroTest {
    private val pod = PodRig(paired = true)
    private val adapter = PodNavAdapter(pod.clock::read, { LocalTime.of(14, 5) })
    private val drive = PodDrive(pod.session, adapter, pod.clock::read)
    private var said: NavGuidance = NavGuidance.INACTIVE
    private val receiver = AapControlNavigation(drive::onDistanceSettled) {
        said = it
        drive.onGuidance(it)
    }

    private fun run(ms: Long) {
        val end = pod.clock.nowMs + ms
        while (pod.clock.nowMs < end) {
            pod.run(PodRig.SLICE_MS)
            drive.tick()
        }
    }

    private fun on(type: Int, proto: Message) = receiver.execute(AapMessage(Channel.ID_NAV, type, proto))

    private fun status(value: NavigationStatusEnum) =
        on(NavigationStatus.MsgType.INSTRUMENT_CLUSTER_NAVIGATION_STATUS_VALUE, NavigationStatus.NavigationClusterStatus.newBuilder().setStatus(value).buildPartial())

    private fun state(type: NavigationType) {
        val maneuver = NavigationStatus.NavigationManeuver.newBuilder().setType(type).buildPartial()
        val step = NavigationStatus.NavigationStep.newBuilder().setManeuver(maneuver).buildPartial()
        on(NavigationStatus.MsgType.INSTRUMENT_CLUSTER_NAVIGATION_STATE_VALUE, NavigationStatus.NavigationState.newBuilder().addSteps(step).buildPartial())
    }

    private fun position(distance: NavigationStatus.NavigationDistance) = on(
        NavigationStatus.MsgType.INSTRUMENT_CLUSTER_NAVIGATION_CURRENT_POSITION_VALUE,
        NavigationStatus.NavigationCurrentPosition.newBuilder()
            .setStepDistance(NavigationStatus.NavigationStepDistance.newBuilder().setDistance(distance).buildPartial()).buildPartial(),
    )

    private fun meters(m: Int) = NavigationStatus.NavigationDistance.newBuilder().setMeters(m).buildPartial()

    private val zeroShown = NavigationStatus.NavigationDistance.newBuilder().setDisplayValue("0").setDisplayUnits(DistanceUnits.FEET).buildPartial()

    /** The icon and the distance of each frame of the navigation screen's kind written from [fromMs] on, repeats taken out. */
    private fun frames(fromMs: Long) =
        pod.received(fromMs).filter { it.opcode == 0x10 }.map { (it.bytes[2].toInt() and 0xFF) to ((it.bytes[3].toInt() and 0xFF) * 256 + (it.bytes[4].toInt() and 0xFF)) }
            .fold(emptyList<Pair<Int, Int>>()) { all, frame -> if (all.lastOrNull() == frame) all else all + frame }

    private fun going() {
        pod.session.start()
        assertTrue(pod.runUntil { pod.ready() })
        status(NavigationStatusEnum.ACTIVE)
        state(NavigationType.TURN_NORMAL_LEFT)
        position(meters(464))
        run(1_000)
    }

    @Test
    fun `after a recalculation the pod stays on the recalculating screen until the first maneuver, with no departure at 0 m`() {
        going()
        val from = pod.clock.nowMs
        status(NavigationStatusEnum.REROUTING)
        run(480)
        status(NavigationStatusEnum.ACTIVE)
        run(40)
        state(NavigationType.DEPART)
        pod.run(5)
        position(zeroShown)
        assertEquals("the receiver reads it as 0", 0, said.distanceToManeuverMeters)
        run(1_480)
        assertEquals("the phone says no more than the pod", PodRoute.NONE, adapter.routeOf(adapter.refresh()))
        assertEquals(listOf(PodManeuverMap.RECALCULATING to 0), frames(from))
        state(NavigationType.TURN_NORMAL_RIGHT)
        pod.run(40)
        position(meters(429))
        run(1_000)
        assertEquals(listOf(PodManeuverMap.RECALCULATING to 0, PodManeuverMap.TURN_RIGHT to 429), frames(from))
    }

    /** Android Auto recalculates again [laps] times, a second apart, and goes back to the route for most of each second with nothing new to say. */
    private fun alternate(laps: Int) = repeat(laps) {
        status(NavigationStatusEnum.REROUTING)
        run(280)
        status(NavigationStatusEnum.ACTIVE)
        if (it < laps - 1) run(720)
    }

    @Test
    fun `recalculations a second apart keep the pod on the recalculating screen, and the new arrow goes as soon as it comes`() {
        going()
        val from = pod.clock.nowMs
        alternate(60)
        run(40)
        assertEquals(listOf(PodManeuverMap.RECALCULATING to 0), frames(from))
        state(NavigationType.TURN_NORMAL_RIGHT)
        run(40)
        position(meters(429))
        run(1_000)
        assertEquals(listOf(PodManeuverMap.RECALCULATING to 0, PodManeuverMap.TURN_RIGHT to 429), frames(from))
    }

    @Test
    fun `when nothing new comes after the last one the route goes on with its arrow, a little after three seconds`() {
        going()
        val from = pod.clock.nowMs
        alternate(5)
        val end = pod.clock.nowMs
        run(PodDistanceWait.LIMIT_MS - 100)
        assertEquals(listOf(PodManeuverMap.RECALCULATING to 0), frames(from))
        run(300)
        assertEquals(listOf(PodManeuverMap.RECALCULATING to 0, PodManeuverMap.TURN_LEFT to 464), frames(from))
        assertEquals("what was said last is the old route", 464, said.distanceToManeuverMeters)
        assertTrue(pod.clock.nowMs - end < 3_500)
    }

    @Test
    fun `a 0 m at the maneuver and at the arrival is still drawn`() {
        going()
        for ((type, icon) in listOf(NavigationType.TURN_NORMAL_LEFT to PodManeuverMap.TURN_LEFT, NavigationType.DESTINATION to PodManeuverMap.ARRIVE)) {
            state(type)
            position(meters(10))
            run(1_000)
            val from = pod.clock.nowMs
            position(zeroShown)
            run(1_000)
            assertEquals(icon to 0, frames(from).last())
        }
    }
}
