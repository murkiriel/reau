package com.reau.app.aa

import com.google.protobuf.Message
import com.reau.app.aa.proto.NavigationStatus
import com.reau.app.aa.proto.NavigationStatus.NavigationClusterStatus.NavigationStatusEnum
import com.reau.app.aa.proto.NavigationStatus.NavigationDistance
import com.reau.app.aa.proto.NavigationStatus.NavigationDistance.DistanceUnits
import com.reau.app.aa.proto.NavigationStatus.NavigationManeuver.NavigationType
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** When the distance Android Auto says is to be taken as the one of its maneuver ([SettledDistance]), by the messages the receiver reads: "settled" is written after the guidance it is of. */
class SettledDistanceTest {
    /** The distance of each guidance and each "settled", in the order they came; emptied by [told]. */
    private val heard = mutableListOf<String>()
    private val control = AapControlNavigation({ heard += "settled" }) { heard += if (it.active) "${it.maneuverType}: ${it.distanceToManeuverMeters}" else "none" }

    private fun on(type: NavigationStatus.MsgType, proto: Message) = control.execute(AapMessage(Channel.ID_NAV, type.number, proto))

    private fun status(value: NavigationStatusEnum) =
        on(NavigationStatus.MsgType.INSTRUMENT_CLUSTER_NAVIGATION_STATUS, NavigationStatus.NavigationClusterStatus.newBuilder().setStatus(value).buildPartial())

    private fun state(type: NavigationType) {
        val step = NavigationStatus.NavigationStep.newBuilder().setManeuver(NavigationStatus.NavigationManeuver.newBuilder().setType(type).buildPartial()).buildPartial()
        on(NavigationStatus.MsgType.INSTRUMENT_CLUSTER_NAVIGATION_STATE, NavigationStatus.NavigationState.newBuilder().addSteps(step).buildPartial())
    }

    private fun position(distance: NavigationDistance?, seconds: Long? = null) {
        val step = NavigationStatus.NavigationStepDistance.newBuilder()
        distance?.let { step.setDistance(it) }
        seconds?.let { step.setTimeToStepSeconds(it) }
        val position = NavigationStatus.NavigationCurrentPosition.newBuilder()
        if (distance != null || seconds != null) position.setStepDistance(step.buildPartial())
        on(NavigationStatus.MsgType.INSTRUMENT_CLUSTER_NAVIGATION_CURRENT_POSITION, position.buildPartial())
    }

    /** What Google Maps says: the meters are the ones it shows, and 0 has none. */
    private fun rounded(meters: Int): NavigationDistance =
        NavigationDistance.newBuilder().setDisplayValue("$meters").setDisplayUnits(DistanceUnits.METERS).also { if (meters > 0) it.setMeters(meters) }.buildPartial()

    private fun shown(meters: Int, text: String, unit: DistanceUnits): NavigationDistance =
        NavigationDistance.newBuilder().setMeters(meters).setDisplayValue(text).setDisplayUnits(unit).buildPartial()

    private fun told(): List<String> = heard.toList().also { heard.clear() }

    private fun going() {
        status(NavigationStatusEnum.ACTIVE)
        state(NavigationType.TURN_NORMAL_LEFT)
        position(rounded(10))
        told()
    }

    private val left = NavigationType.TURN_NORMAL_LEFT.number
    private val right = NavigationType.TURN_NORMAL_RIGHT.number

    @Test
    fun `the first distance after a maneuver may be the old one, and the next settles it, the same number or another`() {
        going()
        state(NavigationType.TURN_NORMAL_RIGHT)
        position(rounded(0))
        assertEquals(listOf("$right: 10", "$right: 0"), told())
        position(rounded(0))
        assertEquals("the 0 m again, which changes no guidance", listOf("settled"), told())
        state(NavigationType.TURN_NORMAL_LEFT)
        position(rounded(0))
        position(rounded(120))
        assertEquals("told after the guidance that says it", listOf("$left: 0", "$left: 120", "settled"), told())
    }

    @Test
    fun `a run of distances settles it once`() {
        going()
        repeat(4) { position(rounded(10)) }
        assertEquals(listOf("settled"), told())
    }

    @Test
    fun `the same maneuver said again starts over, for the distance that follows it may still be the old one`() {
        going()
        state(NavigationType.TURN_NORMAL_RIGHT)
        position(rounded(0))
        repeat(3) {
            state(NavigationType.TURN_NORMAL_RIGHT)
            position(rounded(0))
        }
        assertEquals(listOf("$right: 10", "$right: 0"), told())
        position(rounded(0))
        assertEquals(listOf("settled"), told())
    }

    @Test
    fun `a recalculation starts over`() {
        going()
        status(NavigationStatusEnum.REROUTING)
        position(rounded(10))
        status(NavigationStatusEnum.ACTIVE)
        position(rounded(10))
        assertTrue("nothing is settled: $heard", "settled" !in told())
        position(rounded(10))
        assertEquals(listOf("settled"), told())
    }

    @Test
    fun `a position with no distance to the maneuver says nothing of it`() {
        going()
        repeat(3) { position(null) }
        assertEquals(emptyList<String>(), told())
        position(null, seconds = 12)
        assertEquals("the time alone", listOf("$left: 10"), told())
        position(rounded(10))
        assertEquals("the second distance said", listOf("settled"), told())
    }

    @Test
    fun `an app that says its distances to the meter settles it with the first one, in the whole route`() {
        going()
        position(shown(162, "160", DistanceUnits.METERS))
        told()
        state(NavigationType.TURN_NORMAL_RIGHT)
        position(shown(162, "160", DistanceUnits.METERS))
        assertEquals(listOf("$right: 162", "settled"), told())
        // The number can be the one shown, and 0 comes with no meters: it is the same app.
        state(NavigationType.TURN_NORMAL_LEFT)
        position(rounded(0))
        assertEquals(listOf("$left: 162", "$left: 0", "settled"), told())
        repeat(3) { position(rounded(0)) }
        assertEquals("the second one too, and no more", listOf("settled"), told())
    }

    @Test
    fun `the end of the route forgets the app that said its distances to the meter`() {
        for (end in listOf<() -> Unit>(
            { status(NavigationStatusEnum.INACTIVE) },
            { on(NavigationStatus.MsgType.INSTRUMENT_CLUSTER_START, NavigationStatus.NavigationStatusStart.newBuilder().buildPartial()) },
            { on(NavigationStatus.MsgType.INSTRUMENT_CLUSTER_STOP, NavigationStatus.NavigationStatusStop.newBuilder().buildPartial()) },
        )) {
            going()
            position(shown(162, "160", DistanceUnits.METERS))
            end()
            going()
            state(NavigationType.TURN_NORMAL_RIGHT)
            position(rounded(10))
            assertTrue("$heard", "settled" !in told())
        }
    }

    @Test
    fun `a rounded distance in another unit, and one with no text, are not to the meter`() {
        for (distance in listOf(
            shown(8_700, "8.7", DistanceUnits.KILOMETERS_P1), shown(15_000, "15", DistanceUnits.KILOMETERS), shown(152, "500", DistanceUnits.FEET), shown(46, "50", DistanceUnits.YARDS),
            shown(1_609, "1", DistanceUnits.MILES), shown(162, "", DistanceUnits.METERS), NavigationDistance.newBuilder().setMeters(162).buildPartial(), rounded(160),
            NavigationDistance.newBuilder().setDisplayValue("160").setDisplayUnits(DistanceUnits.METERS).buildPartial(),
        )) {
            going()
            state(NavigationType.TURN_NORMAL_RIGHT)
            position(distance)
            assertTrue("$distance", "settled" !in told())
        }
    }

    @Test
    fun `the receiver's option reaches the reader of the messages`() {
        fun source(file: String) = File("src/main/java/com/reau/app/aa/$file").readText()
        assertTrue("onVideoSize = options.onVideoSize\n    private val onDistanceSettled = options.onDistanceSettled ?: {}" in source("AaReceiver.kt"))
        assertTrue("onNavigation, microphone, cards, onAudio, onDistanceSettled)" in source("AaReceiver.kt"))
        assertTrue("AapControlGateway(transport, config, navigation, microphone, onDistanceSettled)" in source("AapMessageHandlerType.kt"))
        assertTrue("onNavigation?.let { AapControlNavigation(onDistanceSettled, it) }," in source("AapControl.kt"))
    }
}
