package com.reau.app.aa

import com.google.protobuf.Message
import com.reau.app.aa.proto.NavigationStatus
import com.reau.app.aa.proto.NavigationStatus.NavigationClusterStatus.NavigationStatusEnum
import com.reau.app.aa.proto.NavigationStatus.NavigationManeuver.NavigationType
import com.reau.app.aa.proto.NavigationStatus.NextTurnDetail
import com.reau.app.dash.nav.AaManeuvers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The navigation status channel as MOTO-HUB reads it (aa/AapNavigationStatus.kt, copied). MOTO-HUB has
 * no test for it: this is a characterization test, written AFTER the code, of what each message does to the guidance.
 */
class AapControlNavigationTest {
    private val seen = mutableListOf<NavGuidance>()
    private val control = AapControlNavigation { seen += it }

    private fun on(type: Int, proto: Message) = control.execute(AapMessage(Channel.ID_NAV, type, proto))

    private fun status(value: NavigationStatusEnum) =
        on(NavigationStatus.MsgType.INSTRUMENT_CLUSTER_NAVIGATION_STATUS_VALUE, NavigationStatus.NavigationClusterStatus.newBuilder().setStatus(value).buildPartial())

    private fun state(type: NavigationType, road: String = "", exit: Int? = null) {
        val maneuver = NavigationStatus.NavigationManeuver.newBuilder().setType(type)
        exit?.let { maneuver.setRoundaboutExitNumber(it) }
        val step = NavigationStatus.NavigationStep.newBuilder().setManeuver(maneuver.buildPartial())
        if (road.isNotEmpty()) step.setRoad(NavigationStatus.NavigationRoad.newBuilder().setName(road).buildPartial())
        on(NavigationStatus.MsgType.INSTRUMENT_CLUSTER_NAVIGATION_STATE_VALUE, NavigationStatus.NavigationState.newBuilder().addSteps(step.buildPartial()).buildPartial())
    }

    private fun position(toManeuverM: Int, toDestinationM: Int) {
        fun d(m: Int) = NavigationStatus.NavigationDistance.newBuilder().setMeters(m).buildPartial()
        on(
            NavigationStatus.MsgType.INSTRUMENT_CLUSTER_NAVIGATION_CURRENT_POSITION_VALUE,
            NavigationStatus.NavigationCurrentPosition.newBuilder()
                .setStepDistance(NavigationStatus.NavigationStepDistance.newBuilder().setDistance(d(toManeuverM)).buildPartial())
                .addDestinationDistances(NavigationStatus.NavigationDestinationDistance.newBuilder().setDistance(d(toDestinationM)).buildPartial())
                .buildPartial(),
        )
    }

    @Test
    fun `the modern messages build up the guidance`() {
        status(NavigationStatusEnum.ACTIVE)
        state(NavigationType.TURN_NORMAL_LEFT, road = "Rua Augusta")
        position(250, 3_200)
        val g = seen.last()
        assertTrue(g.active)
        assertEquals(NavigationType.TURN_NORMAL_LEFT.number, g.maneuverType)
        assertEquals("Rua Augusta", g.road)
        assertEquals(250, g.distanceToManeuverMeters)
        assertEquals(3_200, g.distanceRemainingMeters)
    }

    /** The second step of the route is the maneuver after the next one (the dash's 05 03). */
    @Test
    fun `the second step is the maneuver after the next, and none when the route has one step`() {
        fun step(type: NavigationType, exit: Int? = null): NavigationStatus.NavigationStep {
            val maneuver = NavigationStatus.NavigationManeuver.newBuilder().setType(type)
            exit?.let { maneuver.setRoundaboutExitNumber(it) }
            return NavigationStatus.NavigationStep.newBuilder().setManeuver(maneuver.buildPartial()).buildPartial()
        }
        on(
            NavigationStatus.MsgType.INSTRUMENT_CLUSTER_NAVIGATION_STATE_VALUE,
            NavigationStatus.NavigationState.newBuilder().addSteps(step(NavigationType.TURN_NORMAL_LEFT))
                .addSteps(step(NavigationType.ROUNDABOUT_ENTER_AND_EXIT_CCW, exit = 3)).buildPartial(),
        )
        assertEquals(NavigationType.ROUNDABOUT_ENTER_AND_EXIT_CCW.number, seen.last().nextManeuverType)
        assertEquals(3, seen.last().nextRoundaboutExit)
        state(NavigationType.TURN_NORMAL_RIGHT)
        assertEquals("one step: no next maneuver", -1, seen.last().nextManeuverType)
    }

    @Test
    fun `a roundabout carries its exit, and a road is kept when the next step has none`() {
        state(NavigationType.TURN_NORMAL_RIGHT, road = "Av. Paulista")
        state(NavigationType.ROUNDABOUT_ENTER_AND_EXIT_CCW, exit = 2)
        assertEquals(2, seen.last().roundaboutExitNumber)
        assertEquals("Av. Paulista", seen.last().road)
    }

    @Test
    fun `rerouting is said, and guidance ending drops the turn`() {
        state(NavigationType.TURN_NORMAL_LEFT)
        status(NavigationStatusEnum.REROUTING)
        assertTrue(seen.last().rerouting)
        status(NavigationStatusEnum.INACTIVE)
        assertEquals(NavGuidance.INACTIVE, seen.last())
    }

    @Test
    fun `the status inactive is told apart from the other ends of a guidance, though it is equal to them`() {
        state(NavigationType.TURN_NORMAL_LEFT)
        status(NavigationStatusEnum.INACTIVE)
        assertTrue(seen.last().endedByStatus)
        assertEquals("equal to the plain end, so nothing that compares notices", NavGuidance.INACTIVE, seen.last())
        state(NavigationType.STRAIGHT)
        status(NavigationStatusEnum.UNAVAILABLE)
        assertFalse(seen.last().endedByStatus)
        assertEquals(NavGuidance.INACTIVE, seen.last())
        state(NavigationType.STRAIGHT)
        on(NavigationStatus.MsgType.INSTRUMENT_CLUSTER_STOP_VALUE, NavigationStatus.NavigationStatusStop.newBuilder().buildPartial())
        assertFalse("a cluster stop is no recalculation", seen.last().endedByStatus)
        assertFalse(NavGuidance.INACTIVE.endedByStatus)
        assertFalse(NavGuidance(active = true).endedByStatus)
    }

    /**
     * The "inactive" status when the destination is a few meters away (C15 of the pending list; the hold of recalculations that looked at those 100 m went
     * with the experimental switches): nothing special happens near the destination, it ends the guidance like anywhere else, so the card goes and no
     * distance of the old route is left for the next one.
     */
    @Test
    fun `the status inactive under 100 m from the destination ends the guidance like anywhere else and leaves no distance behind`() {
        for (toDestinationM in listOf(3_200, 100, 99, 40, 0)) {
            seen.clear()
            status(NavigationStatusEnum.ACTIVE)
            state(NavigationType.DESTINATION, road = "Rua Augusta")
            position(toDestinationM, toDestinationM)
            assertEquals("$toDestinationM m: the route was on", toDestinationM, seen.last().distanceRemainingMeters)
            assertNotNull("$toDestinationM m: the dash had a card", AaManeuvers.toDash(seen.last()))
            status(NavigationStatusEnum.INACTIVE)
            val ended = seen.last()
            assertTrue("$toDestinationM m: told by the status", ended.endedByStatus)
            assertFalse(ended.active)
            assertEquals("$toDestinationM m: nothing of the route is held", NavGuidance.INACTIVE, ended)
            assertEquals(-1, ended.distanceRemainingMeters)
            assertEquals(-1, ended.distanceToManeuverMeters)
            assertNull("$toDestinationM m: the dash has no card", AaManeuvers.toDash(ended))
            state(NavigationType.TURN_NORMAL_LEFT)
            assertEquals("$toDestinationM m: a new route starts without the old distance", -1, seen.last().distanceRemainingMeters)
        }
    }

    @Test
    fun `the cluster stopping ends the guidance`() {
        state(NavigationType.STRAIGHT)
        on(NavigationStatus.MsgType.INSTRUMENT_CLUSTER_STOP_VALUE, NavigationStatus.NavigationStatusStop.newBuilder().buildPartial())
        assertEquals(NavGuidance.INACTIVE, seen.last())
    }

    @Test
    fun `the legacy turn detail is folded into the same maneuver numbers`() {
        fun legacy(event: NextTurnDetail.NextEvent, side: NextTurnDetail.Side) = on(
            NavigationStatus.MsgType.NEXTTURNDETAILS_VALUE,
            NextTurnDetail.newBuilder().setNextTurn(event).setSide(side).setRoad("Rua X").buildPartial(),
        )
        legacy(NextTurnDetail.NextEvent.TURN, NextTurnDetail.Side.LEFT)
        assertEquals(NavigationType.TURN_NORMAL_LEFT.number, seen.last().maneuverType)
        legacy(NextTurnDetail.NextEvent.SHARP_TURN, NextTurnDetail.Side.RIGHT)
        assertEquals(NavigationType.TURN_SHARP_RIGHT.number, seen.last().maneuverType)
        legacy(NextTurnDetail.NextEvent.ROUNDABOUT_ENTER_AND_EXIT, NextTurnDetail.Side.LEFT)
        assertEquals("driving on the left: clockwise", NavigationType.ROUNDABOUT_ENTER_AND_EXIT_CW.number, seen.last().maneuverType)
        // What Waze sends ("Nav: next turn event=ROUNDABOUT_ENTER_AND_EXIT side=RIGHT"): driving on the right, the
        // roundabout turns counterclockwise; it was always clockwise (the dash drew it backwards)
        legacy(NextTurnDetail.NextEvent.ROUNDABOUT_ENTER_AND_EXIT, NextTurnDetail.Side.RIGHT)
        assertEquals("driving on the right: counterclockwise", NavigationType.ROUNDABOUT_ENTER_AND_EXIT_CCW.number, seen.last().maneuverType)
        // No side said (UNSPECIFIED, or not sent at all): no direction either; REau draws it by the driving side it knows.
        legacy(NextTurnDetail.NextEvent.ROUNDABOUT_ENTER_AND_EXIT, NextTurnDetail.Side.UNSPECIFIED)
        assertEquals("no side: no direction", NavigationType.ROUNDABOUT_ENTER.number, seen.last().maneuverType)
        on(
            NavigationStatus.MsgType.NEXTTURNDETAILS_VALUE,
            NextTurnDetail.newBuilder().setNextTurn(NextTurnDetail.NextEvent.ROUNDABOUT_ENTER_AND_EXIT).setRoad("Rua Y").buildPartial(),
        )
        assertEquals("side absent: no direction either", NavigationType.ROUNDABOUT_ENTER.number, seen.last().maneuverType)
        legacy(NextTurnDetail.NextEvent.DESTINATION, NextTurnDetail.Side.RIGHT)
        assertEquals(NavigationType.DESTINATION.number, seen.last().maneuverType)
    }

    @Test
    fun `a legacy turn with no side said never gets a made-up side, and keeps its road and distance`() {
        val turns = mapOf(
            NextTurnDetail.NextEvent.SLIGHT_TURN to (NavigationType.TURN_SLIGHT_LEFT to NavigationType.TURN_SLIGHT_RIGHT),
            NextTurnDetail.NextEvent.TURN to (NavigationType.TURN_NORMAL_LEFT to NavigationType.TURN_NORMAL_RIGHT),
            NextTurnDetail.NextEvent.SHARP_TURN to (NavigationType.TURN_SHARP_LEFT to NavigationType.TURN_SHARP_RIGHT),
            NextTurnDetail.NextEvent.U_TURN to (NavigationType.U_TURN_LEFT to NavigationType.U_TURN_RIGHT),
            NextTurnDetail.NextEvent.ON_RAMP to (NavigationType.ON_RAMP_NORMAL_LEFT to NavigationType.ON_RAMP_NORMAL_RIGHT),
            NextTurnDetail.NextEvent.OFFRAMP to (NavigationType.OFF_RAMP_NORMAL_LEFT to NavigationType.OFF_RAMP_NORMAL_RIGHT),
            NextTurnDetail.NextEvent.FORK to (NavigationType.FORK_LEFT to NavigationType.FORK_RIGHT),
            NextTurnDetail.NextEvent.MERGE to (NavigationType.MERGE_LEFT to NavigationType.MERGE_RIGHT),
        )
        fun shown(event: NextTurnDetail.NextEvent, side: NextTurnDetail.Side?): Int {
            // Another turn first, so that an arrow left from before would be seen.
            state(NavigationType.DESTINATION)
            position(420, 3_200)
            val road = "Rua $event $side"
            val detail = NextTurnDetail.newBuilder().setNextTurn(event).setRoad(road)
            side?.let { detail.setSide(it) }
            on(NavigationStatus.MsgType.NEXTTURNDETAILS_VALUE, detail.buildPartial())
            assertEquals("$event $side says its road", road, seen.last().road)
            assertEquals("$event $side keeps the distance", 420, seen.last().distanceToManeuverMeters)
            return seen.last().maneuverType
        }
        turns.forEach { (event, types) ->
            assertEquals("$event left", types.first.number, shown(event, NextTurnDetail.Side.LEFT))
            assertEquals("$event right", types.second.number, shown(event, NextTurnDetail.Side.RIGHT))
            val unsided = when (event) {
                NextTurnDetail.NextEvent.U_TURN -> NavGuidance.U_TURN_NO_SIDE
                NextTurnDetail.NextEvent.MERGE -> NavigationType.MERGE_SIDE_UNSPECIFIED.number
                else -> NavigationType.STRAIGHT.number
            }
            assertEquals("$event unspecified", unsided, shown(event, NextTurnDetail.Side.UNSPECIFIED))
            assertEquals("$event absent", unsided, shown(event, null))
        }
    }

    @Test
    fun `the legacy distance event gives the distance to the turn`() {
        on(
            NavigationStatus.MsgType.NEXTTURNDISTANCEANDTIME_VALUE,
            NavigationStatus.NextTurnDistanceEvent.newBuilder().setDistanceMeters(420).setTimeToTurnSeconds(30).buildPartial(),
        )
        assertEquals(420, seen.last().distanceToManeuverMeters)
        assertEquals(30, seen.last().timeToManeuverSeconds)
    }

    @Test
    fun `the same guidance twice is passed on once`() {
        state(NavigationType.STRAIGHT)
        state(NavigationType.STRAIGHT)
        assertEquals(1, seen.size)
    }

    @Test
    fun `a broken message costs that message only`() {
        // A field that says 127 bytes follow, then one byte: not a message.
        val body = byteArrayOf(0x0A, 0x7F, 0x01)
        val type = NavigationStatus.MsgType.INSTRUMENT_CLUSTER_NAVIGATION_STATE_VALUE
        control.execute(AapMessage(Channel.ID_NAV, 0x0B.toByte(), type, HEADER, body.size, ByteArray(HEADER) + body))
        state(NavigationType.STRAIGHT)
        assertEquals(NavigationType.STRAIGHT.number, seen.last().maneuverType)
    }

    @Test
    fun `the street names Android Auto sends never reach the log, only the maneuver`() {
        val lines = mutableListOf<String>()
        AaLog.sink = { lines += it }
        try {
            state(NavigationType.TURN_NORMAL_LEFT, road = "Rua Augusta")
            on(
                NavigationStatus.MsgType.NEXTTURNDETAILS_VALUE,
                NextTurnDetail.newBuilder().setRoad("Avenida Paulista").setNextTurn(NextTurnDetail.NextEvent.TURN).buildPartial(),
            )
        } finally {
            AaLog.sink = null
        }
        assertEquals("Avenida Paulista", seen.last().road) // the guidance keeps it, for the dash
        val nav = lines.filter { "Nav:" in it }
        assertEquals("both messages logged: $lines", 2, nav.size)
        assertTrue("no street in $nav", nav.none { "Augusta" in it || "Paulista" in it || "road=" in it })
        assertTrue("the maneuver stays: $nav", nav.any { "TURN_NORMAL_LEFT" in it })
        assertTrue("a side that did not come is said so: $nav", nav.any { "side=absent" in it })
    }

    /** A ride had a route and no speed; the log now says what the position carries, so the cause can be read. */
    @Test
    fun `the position's distances reach the log, once in a few seconds`() {
        val lines = mutableListOf<String>()
        AaLog.sink = { lines += it }
        try {
            position(250, 3_200)
            position(200, 3_150)
        } finally {
            AaLog.sink = null
        }
        val logged = lines.filter { "Nav: position" in it }
        assertEquals("one line for two messages in a row: $lines", 1, logged.size)
        assertTrue(logged.single(), "step=250m" in logged.single() && "destination=3200m" in logged.single())
    }

    @Test
    fun `the summary says none for what the position did not carry and no meters, with the text, for a text only`() {
        val none = NavigationStatus.NavigationCurrentPosition.newBuilder().buildPartial()
        assertEquals("step=none time=none destination=none", AapControlNavigation.positionSummary(none))
        val text = NavigationStatus.NavigationDistance.newBuilder().setDisplayValue("1,2").buildPartial()
        val onlyText = NavigationStatus.NavigationCurrentPosition.newBuilder()
            .setStepDistance(NavigationStatus.NavigationStepDistance.newBuilder().setDistance(text).setTimeToStepSeconds(9).buildPartial())
            .buildPartial()
        assertEquals("step=(no meters, shown 1,2) time=9s destination=none", AapControlNavigation.positionSummary(onlyText))
        val bare = NavigationStatus.NavigationCurrentPosition.newBuilder()
            .setStepDistance(NavigationStatus.NavigationStepDistance.newBuilder().setDistance(NavigationStatus.NavigationDistance.newBuilder().buildPartial()).buildPartial())
            .buildPartial()
        assertEquals("a distance with neither meters nor text", "step=(no meters) time=none destination=none", AapControlNavigation.positionSummary(bare))
        val control = NavigationStatus.NavigationDistance.newBuilder().setDisplayValue("0.2\nkm").buildPartial()
        val withControl = NavigationStatus.NavigationCurrentPosition.newBuilder()
            .setStepDistance(NavigationStatus.NavigationStepDistance.newBuilder().setDistance(control).buildPartial())
            .buildPartial()
        assertEquals("no control character reaches the log", "step=(no meters, shown 0.2km) time=none destination=none", AapControlNavigation.positionSummary(withControl))
    }

    @Test
    fun `the summary says the text Android Auto shows for a distance, with or without meters`() {
        fun position(distance: NavigationStatus.NavigationDistance, destination: NavigationStatus.NavigationDistance? = null) =
            NavigationStatus.NavigationCurrentPosition.newBuilder()
                .setStepDistance(NavigationStatus.NavigationStepDistance.newBuilder().setDistance(distance).buildPartial())
                .also { b ->
                    destination?.let { b.addDestinationDistances(NavigationStatus.NavigationDestinationDistance.newBuilder().setDistance(it).buildPartial()) }
                }.buildPartial()
        val textOnly = NavigationStatus.NavigationDistance.newBuilder().setDisplayValue("0.2")
            .setDisplayUnits(NavigationStatus.NavigationDistance.DistanceUnits.KILOMETERS_P1).buildPartial()
        assertEquals("step=(no meters, shown 0.2 km) time=none destination=none", AapControlNavigation.positionSummary(position(textOnly)))
        val both = NavigationStatus.NavigationDistance.newBuilder().setMeters(120).setDisplayValue("100")
            .setDisplayUnits(NavigationStatus.NavigationDistance.DistanceUnits.METERS).buildPartial()
        assertEquals("step=120m (shown 100 m) time=none destination=none", AapControlNavigation.positionSummary(position(both)))
        val miles = NavigationStatus.NavigationDistance.newBuilder().setDisplayValue("0.5")
            .setDisplayUnits(NavigationStatus.NavigationDistance.DistanceUnits.MILES_P1).buildPartial()
        val metersOnly = NavigationStatus.NavigationDistance.newBuilder().setMeters(250).buildPartial()
        assertEquals("step=250m time=none destination=(no meters, shown 0.5 mi)", AapControlNavigation.positionSummary(position(metersOnly, miles)))
        val unitOnly = NavigationStatus.NavigationDistance.newBuilder().setDisplayUnits(NavigationStatus.NavigationDistance.DistanceUnits.FEET).buildPartial()
        assertEquals("step=(no meters, shown ft) time=none destination=none", AapControlNavigation.positionSummary(position(unitOnly)))
        val long = NavigationStatus.NavigationDistance.newBuilder().setDisplayValue("x".repeat(80)).buildPartial()
        assertEquals("step=(no meters, shown ${"x".repeat(12)}) time=none destination=none", AapControlNavigation.positionSummary(position(long)))
    }

    @Test
    fun `the summary carries the seconds and the clock of the arrival when Android Auto says them`() {
        val destination = NavigationStatus.NavigationDestinationDistance.newBuilder()
            .setTimeToArrivalSeconds(480).setEstimatedTimeAtArrival("06:59").buildPartial()
        val withArrival = NavigationStatus.NavigationCurrentPosition.newBuilder().addDestinationDistances(destination).buildPartial()
        assertEquals(
            "step=none time=none destination=none arrival=480s eta=06:59", AapControlNavigation.positionSummary(withArrival),
        )
    }

    /** A state whose first maneuver (and the one after) has [type] by its number, as the wire carries one the generated class does not know. */
    private fun stateByNumber(type: Int) {
        fun step() = NavigationStatus.NavigationStep.newBuilder()
            .setManeuver(NavigationStatus.NavigationManeuver.parseFrom(byteArrayOf(0x08, type.toByte()))).buildPartial()
        on(NavigationStatus.MsgType.INSTRUMENT_CLUSTER_NAVIGATION_STATE_VALUE, NavigationStatus.NavigationState.newBuilder().addSteps(step()).addSteps(step()).buildPartial())
    }

    @Test
    fun `the maneuver types past the generated class are read by their number`() {
        for (type in (1..50)) {
            stateByNumber(type)
            assertEquals(type, seen.last().maneuverType)
            assertEquals("the one after", type, seen.last().nextManeuverType)
        }
        for (type in listOf(51, 99, 0)) {
            stateByNumber(43)
            stateByNumber(type)
            assertEquals("type $type is unknown", 0, seen.last().maneuverType)
        }
    }

    private fun shownOnly(text: String?) {
        val distance = NavigationStatus.NavigationDistance.newBuilder()
        text?.let { distance.setDisplayValue(it).setDisplayUnits(NavigationStatus.NavigationDistance.DistanceUnits.METERS) }
        on(
            NavigationStatus.MsgType.INSTRUMENT_CLUSTER_NAVIGATION_CURRENT_POSITION_VALUE,
            NavigationStatus.NavigationCurrentPosition.newBuilder()
                .setStepDistance(NavigationStatus.NavigationStepDistance.newBuilder().setDistance(distance.buildPartial()).buildPartial()).buildPartial(),
        )
    }

    @Test
    fun `at the maneuver Android Auto shows 0 with no meters, and the distance is 0, not the one before`() {
        for (zero in listOf("0", "0.0", "0,0", "\u0966")) {
            state(NavigationType.TURN_NORMAL_LEFT)
            position(50, 3_200)
            shownOnly(zero)
            assertEquals("shown $zero", 0, seen.last().distanceToManeuverMeters)
            assertEquals("the rest stays", 3_200, seen.last().distanceRemainingMeters)
        }
        position(150, 3_100)
        assertEquals("the next maneuver counts as ever", 150, seen.last().distanceToManeuverMeters)
    }

    @Test
    fun `with no meters and no zero shown the distance before stays`() {
        position(50, 3_200)
        for (text in listOf("0.2", "10", "", "-", null)) {
            shownOnly(text)
            assertEquals("shown $text", 50, seen.last().distanceToManeuverMeters)
        }
    }

    @Test
    fun `a departure with no distance yet is not at 0 m`() {
        status(NavigationStatusEnum.ACTIVE)
        state(NavigationType.DEPART)
        shownOnly("0")
        assertEquals(-1, seen.last().distanceToManeuverMeters)
    }

    /** A position whose destination says only the text Android Auto shows, or only an arrival time (no distance at all, [text] null), with [toManeuverM] to the maneuver when given. */
    private fun destinationShownOnly(text: String?, toManeuverM: Int? = null) {
        val position = NavigationStatus.NavigationCurrentPosition.newBuilder()
        toManeuverM?.let {
            val distance = NavigationStatus.NavigationDistance.newBuilder().setMeters(it).buildPartial()
            position.setStepDistance(NavigationStatus.NavigationStepDistance.newBuilder().setDistance(distance).buildPartial())
        }
        val destination = NavigationStatus.NavigationDestinationDistance.newBuilder().setEstimatedTimeAtArrival("01:30")
        text?.let {
            val distance = NavigationStatus.NavigationDistance.newBuilder().setDisplayValue(it).setDisplayUnits(NavigationStatus.NavigationDistance.DistanceUnits.METERS)
            destination.setDistance(distance.buildPartial())
        }
        on(
            NavigationStatus.MsgType.INSTRUMENT_CLUSTER_NAVIGATION_CURRENT_POSITION_VALUE,
            position.addDestinationDistances(destination.buildPartial()).buildPartial(),
        )
    }

    @Test
    fun `at the destination Android Auto shows 0 with no meters, and what is left is 0, not what it was`() {
        position(20, 20)
        destinationShownOnly("0")
        assertEquals(0, seen.last().distanceRemainingMeters)
        assertEquals("the maneuver stays", 20, seen.last().distanceToManeuverMeters)
    }

    @Test
    fun `a destination with no distance, or with no meters and no zero shown, keeps what was left`() {
        position(50, 3_200)
        for (text in listOf("0.2", "", null)) {
            destinationShownOnly(text)
            assertEquals("shown $text", 3_200, seen.last().distanceRemainingMeters)
        }
        shownOnly("0")
        assertEquals("a position with no destination", 3_200, seen.last().distanceRemainingMeters)
    }

    @Test
    fun `a 0 to the destination with meters still to the maneuver is not the arrival`() {
        position(10, 27_000)
        destinationShownOnly("0", toManeuverM = 10)
        assertEquals(27_000, seen.last().distanceRemainingMeters)
        assertEquals(10, seen.last().distanceToManeuverMeters)
    }

    private companion object {
        /** Channel, flags, two length bytes and the two type bytes. */
        const val HEADER = 6
    }
}
