package com.reau.app.pod

import com.google.protobuf.Message
import com.reau.app.aa.AapControlNavigation
import com.reau.app.aa.AapMessage
import com.reau.app.aa.Channel
import com.reau.app.aa.proto.NavigationStatus.MsgType
import com.reau.app.aa.proto.NavigationStatus.NavigationClusterStatus
import com.reau.app.aa.proto.NavigationStatus.NavigationClusterStatus.NavigationStatusEnum
import com.reau.app.aa.proto.NavigationStatus.NavigationCurrentPosition
import com.reau.app.aa.proto.NavigationStatus.NavigationDistance
import com.reau.app.aa.proto.NavigationStatus.NavigationDistance.DistanceUnits
import com.reau.app.aa.proto.NavigationStatus.NavigationManeuver
import com.reau.app.aa.proto.NavigationStatus.NavigationManeuver.NavigationType
import com.reau.app.aa.proto.NavigationStatus.NavigationState
import com.reau.app.aa.proto.NavigationStatus.NavigationStep
import com.reau.app.aa.proto.NavigationStatus.NavigationStepDistance
import java.time.LocalTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The distance that comes after its maneuver, from Android Auto's messages to the frames the pod gets, with the gaps seen in rides: about one distance a second, a stale one right after each maneuver. */
class PodLateDistanceTest {
    private val pod = PodRig(paired = true)
    private val drive = PodDrive(pod.session, PodNavAdapter(pod.clock::read, { LocalTime.of(14, 5) }), pod.clock::read)
    private val receiver = AapControlNavigation(drive::onDistanceSettled, onGuidance = drive::onGuidance)

    private fun run(ms: Long) {
        val end = pod.clock.nowMs + ms
        while (pod.clock.nowMs < end) {
            pod.run(PodRig.SLICE_MS)
            drive.tick()
        }
    }

    private fun on(type: MsgType, proto: Message) = receiver.execute(AapMessage(Channel.ID_NAV, type.number, proto))

    /** A maneuver and the distance that comes [gapMs] after it. */
    private fun maneuver(type: NavigationType, meters: Int, gapMs: Long = 40, text: String = "$meters") {
        state(type)
        run(gapMs)
        position(meters, text)
    }

    /** A maneuver alone. */
    private fun state(type: NavigationType) {
        val step = NavigationStep.newBuilder().setManeuver(NavigationManeuver.newBuilder().setType(type).buildPartial()).buildPartial()
        on(MsgType.INSTRUMENT_CLUSTER_NAVIGATION_STATE, NavigationState.newBuilder().addSteps(step).buildPartial())
    }

    /** A distance as Android Auto says it: at 0 the text alone. */
    private fun position(meters: Int, text: String = "$meters") {
        val distance = NavigationDistance.newBuilder().setDisplayValue(text).setDisplayUnits(DistanceUnits.METERS).also { if (meters > 0) it.setMeters(meters) }.buildPartial()
        val step = NavigationStepDistance.newBuilder().setDistance(distance).buildPartial()
        on(MsgType.INSTRUMENT_CLUSTER_NAVIGATION_CURRENT_POSITION, NavigationCurrentPosition.newBuilder().setStepDistance(step).buildPartial())
    }

    /** The icon, the metres and the first time of each screen written from [fromMs] on. */
    private fun screens(fromMs: Long): List<Pair<Pair<Int, Int>, Long>> =
        pod.received(fromMs).filter { it.opcode == 0x10 }
            .map { ((it.bytes[2].toInt() and 0xFF) to ((it.bytes[3].toInt() and 0xFF) * 256 + (it.bytes[4].toInt() and 0xFF))) to it.atMs - fromMs }
            .fold(emptyList()) { all, frame -> if (all.lastOrNull()?.first == frame.first) all else all + frame }

    /** A left turn on the pod's screen, 0 m away, and the time its last screen was sent. */
    private fun atTheLeftTurn(): Long {
        pod.session.start()
        assertTrue(pod.runUntil { pod.ready() })
        on(MsgType.INSTRUMENT_CLUSTER_NAVIGATION_STATUS, NavigationClusterStatus.newBuilder().setStatus(NavigationStatusEnum.ACTIVE).buildPartial())
        maneuver(NavigationType.TURN_NORMAL_LEFT, 10)
        run(1_000)
        position(0)
        run(1_000)
        return pod.clock.nowMs
    }

    private val left = PodManeuverMap.TURN_LEFT
    private val right = PodManeuverMap.TURN_RIGHT

    @Test
    fun `a distance that comes two seconds late goes with its arrow, which is not drawn at 0 m before`() {
        val from = atTheLeftTurn()
        maneuver(NavigationType.TURN_NORMAL_RIGHT, 0)
        run(1_960)
        maneuver(NavigationType.TURN_NORMAL_RIGHT, 230)
        run(500)
        val all = screens(from)
        assertEquals(listOf(left to 0, right to 230), all.map { it.first })
        assertTrue("with no other wait: $all", all.last().second in 2_040L..2_150L)
    }

    @Test
    fun `a distance that comes a little after the third second goes with its arrow, which is not drawn at 0 m just before it`() {
        atTheLeftTurn()
        // Away from the second the pod's screen is repeated at, which would hold back an arrow that goes too early.
        run(500)
        val from = pod.clock.nowMs
        repeat(3) {
            maneuver(NavigationType.TURN_NORMAL_RIGHT, 0)
            run(if (it < 2) 960 else 970)
        }
        maneuver(NavigationType.TURN_NORMAL_RIGHT, 370)
        run(500)
        val all = screens(from)
        assertEquals(listOf(left to 0, right to 370), all.map { it.first })
        assertTrue("$all", all.last().second in 3_050L..3_150L)
    }

    @Test
    fun `the second of two turns in a row is drawn at 0 m when Android Auto says it again, before the third comes`() {
        val from = atTheLeftTurn()
        maneuver(NavigationType.TURN_NORMAL_RIGHT, 0)
        run(960)
        position(0)
        run(1_000)
        maneuver(NavigationType.TURN_NORMAL_LEFT, 120)
        run(500)
        val all = screens(from)
        assertEquals(listOf(left to 0, right to 0, left to 120), all.map { it.first })
        assertTrue("at the second distance: $all", all[1].second in 1_000L..1_150L)
        assertTrue("$all", all[2].second in 2_040L..2_150L)
    }

    @Test
    fun `an app that says its distances to the meter waits for nothing`() {
        atTheLeftTurn()
        position(162, "160")
        run(1_000)
        val from = pod.clock.nowMs
        maneuver(NavigationType.TURN_NORMAL_RIGHT, 162, text = "160")
        run(500)
        val first = screens(from).first { it.first.first == right }
        assertEquals(right to 162, first.first)
        assertTrue("$first", first.second in 40L..150L)
    }

    /** Seen on a phone: the distance of the right turn came a second before it, with the left one still on, and no other came until the turn after it. */
    @Test
    fun `an arrow whose distance came a second before it is drawn, though no other distance comes`() {
        atTheLeftTurn()
        position(250)
        run(1_027)
        val from = pod.clock.nowMs
        state(NavigationType.TURN_NORMAL_RIGHT)
        run(1_004)
        state(NavigationType.TURN_NORMAL_RIGHT)
        run(2_003)
        maneuver(NavigationType.TURN_NORMAL_LEFT, 390)
        run(500)
        val all = screens(from)
        assertEquals(listOf(left to 250, right to 250, left to 390), all.map { it.first })
        assertTrue("with no wait worth the name: $all", all[1].second in 150L..300L)
    }

    /** Seen on a phone: an app that never says the destination ended its route a second after the last turn, with no arrival said. */
    @Test
    fun `a route that ends at its last turn leaves the arrow for the clock, with no recalculating screen`() {
        val from = atTheLeftTurn()
        on(MsgType.INSTRUMENT_CLUSTER_NAVIGATION_STATUS, NavigationClusterStatus.newBuilder().setStatus(NavigationStatusEnum.INACTIVE).buildPartial())
        run(9_000)
        assertEquals("the pod goes to its clock when no screen comes", emptyList<Any>(), screens(from + 100))
    }

    @Test
    fun `a distance that does not come at all lets the arrow go a little after the third second`() {
        val from = atTheLeftTurn()
        maneuver(NavigationType.TURN_NORMAL_RIGHT, 0)
        run(4_000)
        val all = screens(from)
        assertEquals(listOf(left to 0, right to 0), all.map { it.first })
        assertTrue("$all", all.last().second in PodDistanceWait.LIMIT_MS..PodDistanceWait.LIMIT_MS + 150)
    }
}
