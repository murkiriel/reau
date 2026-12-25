package com.reau.app.service

import com.google.protobuf.Message
import com.reau.app.aa.AapControlNavigation
import com.reau.app.aa.AapMessage
import com.reau.app.aa.Channel
import com.reau.app.aa.NavGuidance
import com.reau.app.aa.proto.NavigationStatus
import com.reau.app.aa.proto.NavigationStatus.NavigationCurrentPosition
import com.reau.app.aa.proto.NavigationStatus.NavigationDistance
import com.reau.app.aa.proto.NavigationStatus.NavigationManeuver
import com.reau.app.aa.proto.NavigationStatus.NavigationManeuver.NavigationType
import com.reau.app.aa.proto.NavigationStatus.NavigationState
import com.reau.app.aa.proto.NavigationStatus.NavigationStep
import com.reau.app.aa.proto.NavigationStatus.NavigationStepDistance
import com.reau.app.aa.proto.NavigationStatus.NextTurnDetail
import com.reau.app.dash.DashSession
import com.reau.app.dash.nav.AaManeuvers
import com.reau.app.dash.nav.DashManeuverGlyphs
import com.reau.app.dash.nav.DrivingSide
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Android Auto sends a new maneuver before its distance: what the dash's own nav card says until the distance comes, from the guidance (the live sides' own `showGuidance`) to the bytes of the packets,
 * with a virtual clock. When the packets go is DashSessionKeptCardTest's.
 */
class DashManeuverDistanceTest {
    private var now = 10_000L
    private val scope = CoroutineScope(SupervisorJob())
    private val session = DashSession(scope, clockMs = { now })

    /** The function the live sides hand every guidance to, private to its file. */
    private val showGuidance = Class.forName("com.reau.app.service.LiveSidesKt").declaredMethods.single { it.name == "showGuidance" }.apply { isAccessible = true }

    /** The same figures in a session that is never told to wait: what went to the dash before there was a wait. */
    private val plain = DashSession(scope, clockMs = { now })

    @After
    fun tearDown() = scope.cancel()

    private fun g(type: Int, meters: Int, exit: Int = 0, road: String = "", total: Int = 5_000, rerouting: Boolean = false) = NavGuidance(
        active = true, rerouting = rerouting, maneuverType = type, roundaboutExitNumber = exit, road = road, distanceToManeuverMeters = meters,
        distanceRemainingMeters = total, timeToArrivalSeconds = 600L, estimatedTimeAtArrival = "01:30",
    )

    /** Android Auto says [guidance], [ms] after what it said before. */
    private fun after(ms: Long, guidance: NavGuidance) {
        now += ms
        showGuidance.invoke(null, session, guidance, false, false, DrivingSide.RIGHT_HAND)
        val nav = AaManeuvers.toDash(guidance) ?: return plain.clearNavInfo(now)
        plain.updateNavInfo(
            nav.maneuver, nav.primaryDist, nav.primaryUnit, nav.totalDist, nav.totalUnit, nav.eta, nav.road, guidance.timeToArrivalSeconds, nav.next,
        )
    }

    /** The fields of a packet by their type and sub. */
    private fun fields(packet: ByteArray): Map<Int, ByteArray> = buildMap {
        var i = HEADER
        while (i + 4 <= packet.size) {
            val len = u16(packet, i + 2)
            put(u16(packet, i), packet.copyOfRange(i + 4, i + 4 + len))
            i += 4 + len
        }
    }

    private fun u16(b: ByteArray, at: Int) = (b[at].toInt() and 0xFF shl 8) or (b[at + 1].toInt() and 0xFF)

    private fun packet() = fields(session.navPacketNow()!!)

    /** The arrow and the metres the nav packet says now; the route card, which has no distance of its own, says the same arrow. */
    private fun shown(): Pair<Int, Int> {
        val arrow = packet().getValue(0x0502).single().toInt() and 0xFF
        assertEquals("the card's arrow", arrow, fields(session.routeCardNow()).getValue(0x0502).single().toInt() and 0xFF)
        return arrow to u16(packet().getValue(0x0504), 0)
    }

    private fun street() = packet()[0x0501]?.let { String(it, Charsets.ISO_8859_1).trimEnd('\u0000') }

    /** Nothing of the wait is on: the packets are, byte by byte, the ones of a session that never waits. */
    private fun assertAsEver(why: String) {
        assertArrayEquals(why, plain.navPacketNow(), session.navPacketNow())
        assertArrayEquals(why, plain.routeCardNow(), session.routeCardNow())
    }

    /** The turn left at [meters], then the turn right that says the same distance. */
    private fun turnAt(meters: Int) {
        after(0, g(LEFT, meters))
        after(1_000, g(RIGHT, meters))
    }

    // ---- The sequences of the rides ----

    @Test
    fun `a new arrow does not go with the 0 m of the turn before while its own distance is on the way`() {
        after(0, g(LEFT, 0))
        after(100, g(RIGHT, 0))
        assertEquals(LEFT_ARROW to 0, shown())
        now += 1_000
        assertEquals("with no other message", LEFT_ARROW to 0, shown())
        after(900, g(RIGHT, 150))
        assertEquals(RIGHT_ARROW to 150, shown())
    }

    @Test
    fun `10 m of the turn before, a 0 in between, then 280 m`() {
        after(0, g(LEFT, 10))
        after(1_000, g(RIGHT, 10))
        assertEquals(LEFT_ARROW to 10, shown())
        after(40, g(RIGHT, 0))
        assertEquals("the 0 is a count that has not begun", LEFT_ARROW to 10, shown())
        after(950, g(RIGHT, 280))
        assertEquals(RIGHT_ARROW to 280, shown())
        assertAsEver("the wait left nothing behind")
    }

    @Test
    fun `the distance that comes with the maneuver goes with it, and nothing waits`() {
        after(0, g(LEFT, 0))
        after(1_000, g(RIGHT, 300))
        assertEquals(RIGHT_ARROW to 300, shown())
        assertAsEver("no wait")
    }

    @Test
    fun `the old protocol says the turn and the distance in two messages, and the turn waits for it`() {
        val receiver = AapControlNavigation { after(0, it) }
        fun on(type: Int, proto: Message) = receiver.execute(AapMessage(Channel.ID_NAV, type, proto))
        fun turn(side: NextTurnDetail.Side) = on(
            NavigationStatus.MsgType.NEXTTURNDETAILS_VALUE,
            NextTurnDetail.newBuilder().setRoad("A").setNextTurn(NextTurnDetail.NextEvent.TURN).setSide(side).buildPartial(),
        )
        fun distance(meters: Int) = on(
            NavigationStatus.MsgType.NEXTTURNDISTANCEANDTIME_VALUE,
            NavigationStatus.NextTurnDistanceEvent.newBuilder().setDistanceMeters(meters).setTimeToTurnSeconds(9).buildPartial(),
        )
        turn(NextTurnDetail.Side.LEFT)
        distance(8)
        assertEquals(LEFT_ARROW to 8, shown())
        now += 1_000
        turn(NextTurnDetail.Side.RIGHT)
        assertEquals(LEFT_ARROW to 8, shown())
        now += 200
        distance(700)
        assertEquals(RIGHT_ARROW to 700, shown())
        // Its distances settle nothing (SettledDistance): two turns that really are at the same one wait the whole time.
        turn(NextTurnDetail.Side.LEFT)
        repeat(3) {
            now += 1_000
            distance(700)
            assertEquals(RIGHT_ARROW to 700, shown())
        }
        now += 100
        assertEquals(LEFT_ARROW to 700, shown())
    }

    // ---- What is repeated while it waits ----

    @Test
    fun `the packets of the wait are the ones before it, byte by byte`() {
        after(0, g(LEFT, 10, road = "A"))
        val packet = session.navPacketNow()
        val card = session.routeCardNow()
        after(1_000, g(RIGHT, 10, road = "B"))
        repeat(5) {
            assertArrayEquals(packet, session.navPacketNow())
            assertArrayEquals(card, session.routeCardNow())
            now += 200
        }
    }

    @Test
    fun `what is left of the route goes on while the maneuver before is repeated`() {
        after(0, g(LEFT, 0, road = "A", total = 900))
        after(1_000, g(RIGHT, 0, road = "B", total = 900))
        after(1_000, g(RIGHT, 0, road = "B", total = 800).copy(timeToArrivalSeconds = 480L, estimatedTimeAtArrival = "01:40"))
        assertEquals(LEFT_ARROW to 0, shown())
        assertEquals("A", street())
        assertEquals("the total", 800, u16(packet().getValue(0x0509), 0))
        val card = fields(session.routeCardNow())
        assertEquals("the time left", "000800", String(card.getValue(0x050B), Charsets.US_ASCII))
        assertEquals("the arrival", "0140", String(card.getValue(0x0508), Charsets.US_ASCII))
        after(200, g(RIGHT, 90, road = "B", total = 790))
        assertEquals(RIGHT_ARROW to 90, shown())
        assertEquals("B", street())
    }

    // ---- The limit ----

    @Test
    fun `the third distance comes a little after the third second, and its arrow does not go at 0 m just before it`() {
        after(0, g(LEFT, 0))
        after(1_000, g(RIGHT, 0))
        after(1_020, g(RIGHT, 0, total = 4_990))
        after(1_010, g(RIGHT, 0, total = 4_980))
        now += 1_019
        assertEquals("3.05 s after the change", LEFT_ARROW to 0, shown())
        after(1, g(RIGHT, 370, total = 4_970))
        assertEquals(RIGHT_ARROW to 370, shown())
        assertAsEver("the wait is over")
    }

    @Test
    fun `the card before stays for a little more than three seconds, and then the new one goes with no other message`() {
        for (meters in listOf(0, 1, 300)) {
            turnAt(meters)
            now += 3_099
            assertEquals(LEFT_ARROW to meters, shown())
            now += 1
            assertEquals(RIGHT_ARROW to meters, shown())
            assertAsEver("the time is up")
            after(1_000, g(RIGHT, meters + 50))
        }
    }

    @Test
    fun `the time counts from the change of maneuver, whatever is said meanwhile`() {
        turnAt(0)
        after(1_000, g(RIGHT, 0, total = 4_990))
        after(1_000, g(RIGHT, 0, total = 4_980))
        now += 1_099
        assertEquals(LEFT_ARROW to 0, shown())
        now += 1
        assertEquals(RIGHT_ARROW to 0, shown())
    }

    @Test
    fun `a second change during the wait begins it again, for twice the time in all at most`() {
        turnAt(300)
        after(1_000, g(SLIGHT_LEFT, 300))
        assertEquals("the last card that had its distance", LEFT_ARROW to 300, shown())
        now += 2_100
        assertEquals("the first change's time is up", LEFT_ARROW to 300, shown())
        now += 1_000
        assertEquals(DashManeuverGlyphs.SLIGHT_LEFT to 300, shown())
        after(1_000, g(RIGHT, 300))
        after(2_000, g(LEFT, 300))
        after(2_000, g(RIGHT, 300))
        now += 2_199
        assertEquals(DashManeuverGlyphs.SLIGHT_LEFT to 300, shown())
        now += 1
        assertEquals("6,2 s after the first of them", RIGHT_ARROW to 300, shown())
    }

    @Test
    fun `a change after a wait that ran out in silence waits like any other`() {
        turnAt(0)
        now += 3_200
        assertEquals(RIGHT_ARROW to 0, shown())
        after(0, g(SLIGHT_LEFT, 0))
        assertEquals(RIGHT_ARROW to 0, shown())
        now += 3_099
        assertEquals(RIGHT_ARROW to 0, shown())
        after(1, g(SLIGHT_LEFT, 120))
        assertEquals(DashManeuverGlyphs.SLIGHT_LEFT to 120, shown())
    }

    // ---- The distance that comes a second before its maneuver ----

    @Test
    fun `a distance that went up in the last second is the next turn's, and its card goes in a moment`() {
        for ((ms, wait) in listOf(1_027L to 150L, 1_250L to 150L, 1_251L to 3_100L)) {
            after(5_000, g(LEFT, 0))
            after(1_000, g(LEFT, 250))
            assertEquals("the card has no other to say it with", LEFT_ARROW to 250, shown())
            after(ms, g(RIGHT, 250))
            now += wait - 1
            assertEquals("$ms ms before", LEFT_ARROW to 250, shown())
            now += 1
            assertEquals("$ms ms before", RIGHT_ARROW to 250, shown())
            assertAsEver("$ms ms before")
        }
    }

    @Test
    fun `a rise of up to 20 m, one followed by a fall, one that ended a wait and one before a 0 wait like any other`() {
        val said = mapOf(
            "20 m" to listOf(g(LEFT, 30), g(LEFT, 50), g(RIGHT, 50)),
            "a fall" to listOf(g(LEFT, 0), g(LEFT, 250), g(LEFT, 240), g(RIGHT, 240)),
            "a wait" to listOf(g(SLIGHT_LEFT, 0), g(LEFT, 0), g(LEFT, 250), g(RIGHT, 250)),
            "a 0" to listOf(g(LEFT, 0), g(LEFT, 250), g(RIGHT, 250), g(RIGHT, 0)),
        )
        for ((what, guidances) in said) {
            after(5_000, NavGuidance.INACTIVE)
            after(0, guidances.first())
            guidances.drop(1).forEach { after(if (it.distanceToManeuverMeters == 0) 40 else 400, it) }
            val metres = guidances[guidances.lastIndex - 1].distanceToManeuverMeters
            now += if (what == "a 0") 3_059 else 3_099
            assertEquals(what, LEFT_ARROW to metres, shown())
            now += 1
            assertEquals(what, RIGHT_ARROW to guidances.last().distanceToManeuverMeters, shown())
        }
    }

    @Test
    fun `the first distance of a route is its turn's own, though the card said 0 m until it came`() {
        after(0, NavGuidance.INACTIVE.copy(active = true))
        after(40, g(LEFT, -1))
        assertEquals(LEFT_ARROW to 0, shown())
        after(40, g(LEFT, 250))
        after(1_000, g(RIGHT, 250))
        now += 3_099
        assertEquals(LEFT_ARROW to 250, shown())
    }

    @Test
    fun `the distance of a recalculation, and the one that went up before it, are of no turn that comes after`() {
        after(0, g(LEFT, 0))
        after(1_000, g(LEFT, 250))
        after(200, g(LEFT, 250, rerouting = true))
        after(200, g(LEFT, 250))
        after(40, g(RIGHT, 250))
        now += 3_059
        assertEquals("it went up before", COMPASS to 250, shown())
        for (ms in listOf(40L, 4_000L)) {
            after(5_000, g(LEFT, 100))
            after(1_000, g(LEFT, 100, rerouting = true))
            after(2_000, g(LEFT, 100))
            after(ms, g(LEFT, 400))
            assertEquals("the new route's own, $ms ms after it", LEFT_ARROW to 400, shown())
            after(500, g(RIGHT, 400))
            now += 1_000
            assertEquals("the first one, $ms ms after it", LEFT_ARROW to 400, shown())
            after(0, g(RIGHT, 60))
            assertEquals(RIGHT_ARROW to 60, shown())
        }
        after(1_000, g(RIGHT, 500))
        after(1_000, g(LEFT, 500))
        now += 150
        assertEquals("not the ones that come later", LEFT_ARROW to 500, shown())
    }

    @Test
    fun `a distance that goes up when the wait of its turn is over is the next turn's`() {
        after(0, g(LEFT, 0))
        after(1_000, g(RIGHT, 0))
        after(4_000, g(RIGHT, 180))
        assertEquals(RIGHT_ARROW to 180, shown())
        after(1_008, g(LEFT, 180))
        now += 150
        assertEquals(LEFT_ARROW to 180, shown())
    }

    // ---- The distance that Android Auto says again ----

    @Test
    fun `a distance said again lets the new card go before the time is up`() {
        for (meters in listOf(0, 300)) {
            turnAt(meters)
            after(1_000, g(RIGHT, meters))
            assertEquals(LEFT_ARROW to meters, shown())
            session.onDistanceSettled()
            assertEquals(RIGHT_ARROW to meters, shown())
            assertAsEver("$meters m")
            after(400, g(RIGHT, meters, total = 4_990))
            assertAsEver("the wait does not come back with what is said next")
            after(1_000, g(RIGHT, meters + 50))
        }
    }

    @Test
    fun `a turn that comes after a distance said again has the whole time to wait`() {
        turnAt(0)
        after(1_000, g(RIGHT, 0))
        session.onDistanceSettled()
        after(1_000, g(SLIGHT_LEFT, 0))
        now += 3_099
        assertEquals(RIGHT_ARROW to 0, shown())
        now += 1
        assertEquals(DashManeuverGlyphs.SLIGHT_LEFT to 0, shown())
    }

    @Test
    fun `with nothing waiting it changes nothing, and the next turn waits like any other`() {
        session.onDistanceSettled()
        assertNull("no route", session.navPacketNow())
        after(0, g(LEFT, 90))
        session.onDistanceSettled()
        assertAsEver("a turn that did not wait")
        after(1_000, g(RIGHT, 90))
        assertEquals(LEFT_ARROW to 90, shown())
    }

    @Test
    fun `from the messages, the distance right after the maneuver is the old one, and the next one is its own whatever it says`() {
        val receiver = AapControlNavigation(session::onDistanceSettled) { after(0, it) }
        fun on(type: Int, proto: Message) = receiver.execute(AapMessage(Channel.ID_NAV, type, proto))
        fun maneuver(type: NavigationType) = on(
            NavigationStatus.MsgType.INSTRUMENT_CLUSTER_NAVIGATION_STATE_VALUE,
            NavigationState.newBuilder().addSteps(NavigationStep.newBuilder().setManeuver(NavigationManeuver.newBuilder().setType(type))).buildPartial(),
        )
        fun zero() = on(
            NavigationStatus.MsgType.INSTRUMENT_CLUSTER_NAVIGATION_CURRENT_POSITION_VALUE,
            NavigationCurrentPosition.newBuilder().setStepDistance(
                NavigationStepDistance.newBuilder().setDistance(NavigationDistance.newBuilder().setDisplayValue("0").setDisplayUnits(NavigationDistance.DistanceUnits.METERS)),
            ).buildPartial(),
        )
        maneuver(NavigationType.TURN_NORMAL_LEFT)
        zero()
        now += 1_000
        maneuver(NavigationType.TURN_NORMAL_RIGHT)
        now += 40
        zero()
        assertEquals(LEFT_ARROW to 0, shown())
        now += 960
        zero()
        assertEquals("long before the time is up", RIGHT_ARROW to 0, shown())
    }

    // ---- What is another maneuver ----

    @Test
    fun `the same maneuver goes on counting with no wait`() {
        for (meters in listOf(300, 300, 290, 290, 10, 0, 0)) {
            after(1_000, g(RIGHT, meters, road = "A", total = 5_000 + meters / 7))
            assertEquals(RIGHT_ARROW to meters, shown())
            assertAsEver("$meters m")
        }
    }

    @Test
    fun `another exit of the roundabout is another maneuver`() {
        after(0, g(ROUNDABOUT, 60, exit = 1))
        val before = shown()
        after(1_000, g(ROUNDABOUT, 60, exit = 2))
        assertEquals(before, shown())
        after(1_000, g(ROUNDABOUT, 200, exit = 2))
        assertEquals(before.first + 1 to 200, shown())
    }

    @Test
    fun `two turns to the same side are told apart by the street when the first is a few metres away`() {
        after(0, g(RIGHT, 20, road = "A"))
        after(1_000, g(RIGHT, 20, road = "B"))
        assertEquals("A", street())
        after(1_000, g(RIGHT, 350, road = "B"))
        assertEquals("B", street())
        assertEquals(RIGHT_ARROW to 350, shown())
    }

    @Test
    fun `farther than that the street in other words changes at once`() {
        after(0, g(RIGHT, 21, road = "A"))
        after(1_000, g(RIGHT, 21, road = "B"))
        assertEquals("B", street())
        assertAsEver("the same turn")
    }

    @Test
    fun `a street that only now has a name is no other turn`() {
        after(0, g(RIGHT, 5))
        after(1_000, g(RIGHT, 5, road = "A"))
        assertEquals("A", street())
        assertAsEver("the same turn")
    }

    // ---- The start, the end and a stop on the way ----

    @Test
    fun `the first maneuver of a route goes at once, with no distance yet, as ever`() {
        after(0, NavGuidance.INACTIVE.copy(active = true))
        after(40, g(RIGHT, -1))
        assertEquals(RIGHT_ARROW to 0, shown())
        assertAsEver("nothing before it")
    }

    @Test
    fun `the first turn after the departure waits for its distance, which nothing said yet`() {
        after(0, g(DEPARTURE, -1))
        after(1_000, g(RIGHT, -1))
        assertEquals(DashManeuverGlyphs.DEPART to 0, shown())
        after(40, g(RIGHT, 90))
        assertEquals(RIGHT_ARROW to 90, shown())
    }

    @Test
    fun `a departure is at 0 m, and goes as soon as that is said`() {
        for (meters in listOf(460, 0)) {
            after(1_000, g(LEFT, meters))
            after(1_000, g(DEPARTURE, meters))
            if (meters > 0) assertEquals("still the turn's distance", LEFT_ARROW to meters, shown())
            after(4, g(DEPARTURE, 0))
            assertEquals(DashManeuverGlyphs.DEPART to 0, shown())
            assertAsEver("its own distance")
        }
    }

    @Test
    fun `an arrival waits for its distance, and one that never comes is shown at the limit`() {
        after(0, g(LEFT, 0))
        after(1_000, g(ARRIVAL, 0))
        assertEquals(LEFT_ARROW to 0, shown())
        after(1_000, g(ARRIVAL, 60))
        assertEquals(DashManeuverGlyphs.ARRIVE to 60, shown())
        after(10_000, g(ARRIVAL, 0))
        assertEquals("its own 0 m", DashManeuverGlyphs.ARRIVE to 0, shown())
    }

    @Test
    fun `a stop on the way keeps the arrival until the next turn has its distance, and the card is never empty`() {
        after(0, g(ARRIVAL, 0))
        after(5_000, g(LEFT, 0))
        repeat(20) {
            assertNotNull(session.navPacketNow())
            assertEquals(DashManeuverGlyphs.ARRIVE to 0, shown())
            now += 100
        }
        after(0, g(LEFT, 400))
        assertEquals(LEFT_ARROW to 400, shown())
    }

    @Test
    fun `the end of the route during a wait ends the card at once, and the next route owes it nothing`() {
        turnAt(0)
        after(100, NavGuidance.INACTIVE_BY_STATUS)
        assertNull(session.navPacketNow())
        assertAsEver("no route")
        after(100, NavGuidance.INACTIVE.copy(active = true))
        after(40, g(LEFT, -1))
        assertEquals("the first maneuver of a route has none before it", LEFT_ARROW to 0, shown())
        assertAsEver("a new route")
    }

    // ---- The recalculation ----

    @Test
    fun `a recalculation during a wait shows its compass at once, and it stays until the new route's distance`() {
        turnAt(0)
        after(500, g(RIGHT, 0, rerouting = true))
        assertEquals(COMPASS to 0, shown())
        assertAsEver("a recalculation waits for nothing")
        after(300, g(RIGHT, 0))
        now += 3_099
        assertEquals("a wait of its own", COMPASS to 0, shown())
        after(0, g(RIGHT, 90))
        assertEquals(RIGHT_ARROW to 90, shown())
        assertAsEver("the wait is over")
    }

    /** Seen on a phone for four minutes: Android Auto went back to the route and recalculated it again every second, with no maneuver and no distance in between. */
    @Test
    fun `recalculations that alternate every second keep the compass, packet by packet, until the new route comes`() {
        after(0, g(RIGHT, 240, road = "A"))
        after(700, g(RIGHT, 240, road = "A", rerouting = true))
        val compass = session.navPacketNow()
        repeat(90) {
            after(300, g(RIGHT, 240, road = "A"))
            now += 699
            assertEquals("back to the route, $it", COMPASS to 240, shown())
            assertArrayEquals("back to the route, $it", compass, session.navPacketNow())
            after(1, g(RIGHT, 240, road = "A", rerouting = true))
            assertAsEver("recalculating, $it")
        }
        after(300, g(RIGHT, 240, road = "A"))
        after(38, g(LEFT, 240, road = "B"))
        assertEquals("not yet its distance", COMPASS to 240, shown())
        after(12, g(LEFT, 900, road = "B"))
        assertEquals(LEFT_ARROW to 900, shown())
        assertAsEver("the new route")
    }

    @Test
    fun `a recalculation that ends with nothing new gives the arrow back soon, or with the next distance`() {
        fun recalculated() {
            after(5_000, g(LEFT, 240))
            after(1_000, g(LEFT, 240, rerouting = true))
            after(300, g(LEFT, 240))
        }
        recalculated()
        now += 1_349
        assertEquals(COMPASS to 240, shown())
        now += 1
        assertEquals("the same route goes on", LEFT_ARROW to 240, shown())
        assertAsEver("the time is up")
        recalculated()
        after(700, g(LEFT, 230))
        assertEquals(LEFT_ARROW to 230, shown())
        assertAsEver("its next distance")
    }

    @Test
    fun `the old distance said again between two recalculations keeps the compass`() {
        after(0, g(LEFT, 240))
        after(1_000, g(LEFT, 240, rerouting = true))
        after(300, g(LEFT, 240))
        session.onDistanceSettled()
        assertEquals(COMPASS to 240, shown())
        now += 1_350
        assertEquals(LEFT_ARROW to 240, shown())
    }

    @Test
    fun `the maneuver of the new route waits for its distance, and it is the compass that stays, not the arrow of the one left behind`() {
        after(0, g(LEFT, 240))
        after(1_000, g(LEFT, 240, rerouting = true))
        after(300, g(LEFT, 240))
        after(38, g(RIGHT, 240))
        assertEquals(COMPASS to 240, shown())
        after(12, g(RIGHT, 900))
        assertEquals(RIGHT_ARROW to 900, shown())
    }

    @Test
    fun `the departure of the new route says no distance at 0 m, and the compass stays until the first maneuver has one`() {
        after(0, g(LEFT, 460))
        after(1_000, g(LEFT, 460, rerouting = true))
        after(300, g(LEFT, 460))
        after(40, g(DEPARTURE, 460))
        assertEquals("still the turn's distance", COMPASS to 460, shown())
        after(4, g(DEPARTURE, 0))
        assertEquals(COMPASS to 460, shown())
        session.onDistanceSettled()
        assertEquals("said again, it is no more of a distance", COMPASS to 460, shown())
        now += 7_999
        assertEquals(COMPASS to 460, shown())
        now += 1
        assertEquals("not for ever", DashManeuverGlyphs.DEPART to 0, shown())
        after(500, g(DEPARTURE, 0, rerouting = true))
        after(300, g(DEPARTURE, 0))
        assertEquals(COMPASS to 0, shown())
        after(40, g(RIGHT, 300))
        assertEquals(RIGHT_ARROW to 300, shown())
    }

    @Test
    fun `the departure that comes after the old maneuver said again after a recalculation keeps the compass too`() {
        after(0, g(LEFT, 106))
        after(1_000, g(LEFT, 106, rerouting = true))
        after(300, g(LEFT, 106))
        after(5, g(DEPARTURE, 106))
        after(30, g(DEPARTURE, 0))
        assertEquals(COMPASS to 106, shown())
        after(1_400, g(RIGHT, 0))
        assertEquals("the new route's first turn waits for its distance", COMPASS to 106, shown())
        after(40, g(RIGHT, 350))
        assertEquals(RIGHT_ARROW to 350, shown())
    }

    /** A recalculation, then the departure of the route it gives, at 0 m: the compass is in its place. */
    private fun departingAfterARecalculation() {
        after(0, g(LEFT, 460))
        after(1_000, g(LEFT, 460, rerouting = true))
        after(300, g(DEPARTURE, 0))
        assertEquals(COMPASS to 460, shown())
    }

    @Test
    fun `the departure of a route with no recalculation before it shows its pin at 0 m at once, the first card of the route included`() {
        after(0, g(DEPARTURE, 0))
        assertEquals(DashManeuverGlyphs.DEPART to 0, shown())
        assertAsEver("a new route")
        after(1_000, g(LEFT, 90))
        after(1_000, g(LEFT, 90, rerouting = true))
        after(300, NavGuidance.INACTIVE)
        after(300, g(DEPARTURE, 0))
        assertEquals("the recalculation was of the route that ended", DashManeuverGlyphs.DEPART to 0, shown())
    }

    @Test
    fun `a departure of the new route that gets a distance of its own goes at once with it, and a 0 m after that is a departure's`() {
        departingAfterARecalculation()
        after(2_000, g(DEPARTURE, 80))
        assertEquals(DashManeuverGlyphs.DEPART to 80, shown())
        assertAsEver("its own distance")
        after(1_000, g(DEPARTURE, 0))
        assertEquals(DashManeuverGlyphs.DEPART to 0, shown())
    }

    @Test
    fun `the end of the route while the departure is held ends the card at once, and the next departure shows its pin`() {
        departingAfterARecalculation()
        after(1_000, NavGuidance.INACTIVE)
        assertNull(session.navPacketNow())
        after(100, g(DEPARTURE, 0))
        assertEquals(DashManeuverGlyphs.DEPART to 0, shown())
        assertAsEver("a new route")
    }

    @Test
    fun `another recalculation while the departure is held shows its compass, and the departure after it has the whole time again`() {
        departingAfterARecalculation()
        after(5_000, g(DEPARTURE, 0, rerouting = true))
        assertEquals(COMPASS to 0, shown())
        after(300, g(DEPARTURE, 0))
        now += 7_999
        assertEquals(COMPASS to 0, shown())
        now += 1
        assertEquals(DashManeuverGlyphs.DEPART to 0, shown())
    }

    @Test
    fun `what else is said while the departure is held does not give it more time`() {
        departingAfterARecalculation()
        after(5_000, g(DEPARTURE, 0, total = 4_990))
        now += 2_999
        assertEquals(COMPASS, shown().first)
        now += 1
        assertEquals(DashManeuverGlyphs.DEPART to 0, shown())
        after(1_000, g(DEPARTURE, 0, total = 4_980))
        assertEquals("and it is not held again", DashManeuverGlyphs.DEPART to 0, shown())
    }

    @Test
    fun `a link that comes back while the departure is held repeats no card of the old one`() {
        departingAfterARecalculation()
        session.disconnect()
        assertNull(session.navPacketNow())
        session.onDistanceSettled()
        assertNull(session.navPacketNow())
        after(1_000, g(DEPARTURE, 0))
        assertEquals("nothing before it on this link to keep", DashManeuverGlyphs.DEPART to 0, shown())
        after(1_000, g(RIGHT, 300))
        assertEquals(RIGHT_ARROW to 300, shown())
    }

    @Test
    fun `once the departure is over a distance said again lets the next turn go, as ever`() {
        departingAfterARecalculation()
        after(1_000, g(RIGHT, 0))
        assertEquals(COMPASS to 460, shown())
        session.onDistanceSettled()
        assertEquals(RIGHT_ARROW to 0, shown())
        after(1_000, g(LEFT, 0))
        session.onDistanceSettled()
        assertEquals("and the one after it", LEFT_ARROW to 0, shown())
    }

    @Test
    fun `a departure that comes when the card on the dash is already a turn of the new route shows its pin, the turn is not held in the compass's place`() {
        val releases = mapOf<String, () -> Unit>(
            "its wait ran out in silence" to { now += 3_100 },
            "its wait ran out with another turn said, which waits" to { after(3_100, g(ARRIVAL, 460)) },
            "its distance was said again" to { session.onDistanceSettled() },
        )
        for ((why, release) in releases) {
            after(1_000, NavGuidance.INACTIVE)
            after(1_000, g(LEFT, 460))
            after(1_000, g(LEFT, 460, rerouting = true))
            after(300, g(RIGHT, 460))
            assertEquals(why, COMPASS to 460, shown())
            release()
            assertEquals("$why: the turn's card is on the dash", RIGHT_ARROW to 460, shown())
            after(100, g(DEPARTURE, 0))
            assertEquals(why, DashManeuverGlyphs.DEPART to 0, shown())
        }
    }

    @Test
    fun `a distance said again during a recalculation is the old route's, and the wait after it goes on`() {
        after(0, g(LEFT, 240))
        after(1_000, g(LEFT, 240, rerouting = true))
        session.onDistanceSettled()
        assertEquals(COMPASS to 240, shown())
        after(300, g(RIGHT, 240))
        assertEquals(COMPASS to 240, shown())
        session.onDistanceSettled()
        assertEquals("after its end it is the new route's", RIGHT_ARROW to 240, shown())
    }

    @Test
    fun `a distance said again during a recalculation that began in a wait leaves the wait after it`() {
        turnAt(240)
        after(100, g(RIGHT, 240, rerouting = true))
        session.onDistanceSettled()
        after(300, g(RIGHT, 240))
        assertEquals("the turn has no distance of its own yet", COMPASS to 240, shown())
    }

    @Test
    fun `a recalculation before any distance keeps the compass until the first one`() {
        after(0, g(LEFT, -1))
        after(1_000, g(LEFT, -1, rerouting = true))
        after(300, g(LEFT, -1))
        assertEquals(COMPASS to 0, shown())
        after(500, g(LEFT, 300))
        assertEquals(LEFT_ARROW to 300, shown())
    }

    /** Android Auto says that a recalculation is over before it says another maneuver, so none should come like this. If one does, the compass says nothing wrong, and the arrow would. */
    @Test
    fun `a recalculation that ends in another maneuver at the same distance keeps its compass until the new route's distance comes`() {
        fun recalculated() {
            after(5_000, g(LEFT, 240))
            after(1_000, g(LEFT, 240, rerouting = true))
            after(1_000, g(RIGHT, 240))
            assertEquals(COMPASS to 240, shown())
        }
        recalculated()
        after(40, g(RIGHT, 900))
        assertEquals("its own distance", RIGHT_ARROW to 900, shown())
        recalculated()
        session.onDistanceSettled()
        assertEquals("the same one, said again", RIGHT_ARROW to 240, shown())
        recalculated()
        now += 3_099
        assertEquals(COMPASS to 240, shown())
        now += 1
        assertEquals("the time is up", RIGHT_ARROW to 240, shown())
        assertAsEver("the wait is over")
    }

    // ---- What is not the card ----

    @Test
    fun `a maneuver the dash cannot draw keeps the last arrow, in a wait or not`() {
        after(0, g(LEFT, 500))
        after(1_000, g(UNKNOWN, 500))
        assertEquals(LEFT_ARROW to 500, shown())
        now += 5_000
        assertEquals(LEFT_ARROW to 500, shown())
        assertAsEver("the same arrow")
    }

    @Test
    fun `the end of the link leaves no card of the old one to repeat`() {
        turnAt(0)
        session.disconnect()
        assertNull(session.navPacketNow())
        after(200, g(RIGHT, 0, total = 4_990))
        assertEquals("nothing before it on this link", RIGHT_ARROW to 0, shown())
        after(1_000, g(RIGHT, 70, total = 4_990))
        assertEquals(RIGHT_ARROW to 70, shown())
    }

    @Test
    fun `the video, the speed and the count of maneuvers read what Android Auto says, never the card that waits`() {
        val live = File("src/main/java/com/reau/app/service/LiveSides.kt").readText()
        val show = live.substringAfter("val show: (com.reau.app.aa.NavGuidance) -> Unit = {").substringBefore("val guidance: (com.reau.app.aa.NavGuidance) -> Unit = show")
        val order = listOf("guidanceNow = it", "navSpeed.onGuidance(it, android.os.SystemClock.elapsedRealtime())", "session.showGuidance(it, ").map(show::indexOf)
        assertTrue("$order", order.all { it >= 0 } && order == order.sorted())
        val card = live.substringAfter("private fun DashSession.showGuidance(").substringBefore("A call answered or ended by the joystick")
        assertTrue("the wait is asked at every guidance, before anything returns", card.indexOf("val keepMs = keepCardMs(guidance)") in 0 until card.indexOf("if (guidance.active)"))
        assertTrue(card, "summary.maneuver(0, guidance.maneuverType," in card)
        assertTrue("the word that a distance was said again reaches the session", "options.copy(onNavigation = guidance, onDistanceSettled = session::onDistanceSettled)" in live)
    }

    private companion object {
        /** Where the fields begin, after the packet's own header. */
        const val HEADER = 17
        const val UNKNOWN = 0
        const val DEPARTURE = 1
        const val SLIGHT_LEFT = 5
        const val LEFT = 7
        const val RIGHT = 8
        const val ROUNDABOUT = 34
        const val ARRIVAL = 39
        const val LEFT_ARROW = DashManeuverGlyphs.TURN_LEFT
        const val RIGHT_ARROW = DashManeuverGlyphs.TURN_RIGHT
        const val COMPASS = DashManeuverGlyphs.RECALCULATING
    }
}
