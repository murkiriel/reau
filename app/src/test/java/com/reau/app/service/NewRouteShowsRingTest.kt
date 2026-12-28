package com.reau.app.service

import com.google.protobuf.Message
import com.reau.app.aa.AaScreen
import com.reau.app.aa.AapControlNavigation
import com.reau.app.aa.AapMessage
import com.reau.app.aa.Channel
import com.reau.app.aa.NavGuidance
import com.reau.app.aa.proto.NavigationStatus
import com.reau.app.aa.proto.NavigationStatus.NavigationClusterStatus.NavigationStatusEnum
import com.reau.app.aa.proto.NavigationStatus.NavigationManeuver
import com.reau.app.aa.proto.NavigationStatus.NavigationManeuver.NavigationType
import com.reau.app.aa.proto.NavigationStatus.NavigationState
import com.reau.app.aa.proto.NavigationStatus.NavigationStep
import com.reau.app.dash.DashSession
import com.reau.app.dash.nav.DrivingSide
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The joystick's middle takes the pin off with no route; the route that starts later shows its arrow. From Android Auto's messages (the real reader of the navigation channel) to the dash session,
 * with the live sides' own `showGuidance`.
 */
class NewRouteShowsRingTest {
    private var now = 10_000L
    private val scope = CoroutineScope(SupervisorJob())
    private val session = DashSession(scope, clockMs = { now })
    private val notes = mutableListOf<String>()
    private val published = mutableListOf<NavGuidance>()
    private val showGuidance = Class.forName("com.reau.app.service.LiveSidesKt").declaredMethods.single { it.name == "showGuidance" }.apply { isAccessible = true }

    /** Android Auto's session, as the live sides wire it; a new one for every session. */
    private var androidAuto = newAndroidAuto()

    @After
    fun tearDown() = scope.cancel()

    private fun newAndroidAuto() = AapControlNavigation(onNoRoute = session::onNoRoute, onGuidance = ::show)

    private fun show(guidance: NavGuidance) {
        published += guidance
        showGuidance.invoke(null, session, guidance, false, false, DrivingSide.RIGHT_HAND)
    }

    /** The session ends (the receiver says "inactive" by itself, with no status) and another begins. */
    private fun sessionDrops() {
        show(NavGuidance.INACTIVE)
        androidAuto = newAndroidAuto()
    }

    private fun send(ms: Long, type: Int, proto: Message) {
        now += ms
        androidAuto.execute(AapMessage(Channel.ID_NAV, type, proto))
    }

    private fun status(ms: Long, value: NavigationStatusEnum) =
        send(ms, NavigationStatus.MsgType.INSTRUMENT_CLUSTER_NAVIGATION_STATUS_VALUE, NavigationStatus.NavigationClusterStatus.newBuilder().setStatus(value).buildPartial())

    /** A route as it starts and goes on: the status "active" and then the step with its maneuver. */
    private fun route(ms: Long, maneuver: NavigationType = NavigationType.TURN_NORMAL_LEFT) {
        status(ms, NavigationStatusEnum.ACTIVE)
        send(
            50, NavigationStatus.MsgType.INSTRUMENT_CLUSTER_NAVIGATION_STATE_VALUE,
            NavigationState.newBuilder().addSteps(NavigationStep.newBuilder().setManeuver(NavigationManeuver.newBuilder().setType(maneuver))).buildPartial(),
        )
    }

    /** The switch off, Waze on the screen, and the ring taken off by the joystick's middle. */
    private fun hideWithTheMiddle() {
        session.maneuverCircleEnabled = false
        session.ringAfterScreen(AaScreen.NAV)
        session.ringAfterPress(0x18)
        assertFalse(session.ringVisible)
        session.onRingChange = { notes += it }
    }

    @Test
    fun `hidden with no route, the arrow is back when the route starts 3 minutes later`() {
        hideWithTheMiddle()
        status(180_000, NavigationStatusEnum.ACTIVE)
        assertFalse("no step yet", session.ringVisible)
        route(0)
        assertTrue(session.ringVisible)
        assertEquals(1, notes.size)
    }

    @Test
    fun `a route that ended while Android Auto was away is over at the new session's status, which tells no new guidance`() {
        route(0)
        sessionDrops()
        val before = published.size
        status(30_000, NavigationStatusEnum.INACTIVE)
        assertEquals("the card, the speed and the Pod hear nothing", before, published.size)
        hideWithTheMiddle()
        route(60_000)
        assertTrue(session.ringVisible)
    }

    @Test
    fun `the same after the instrument cluster stops and starts`() {
        route(0)
        send(1_000, NavigationStatus.MsgType.INSTRUMENT_CLUSTER_STOP_VALUE, NavigationStatus.NavigationClusterStatus.getDefaultInstance())
        send(1_000, NavigationStatus.MsgType.INSTRUMENT_CLUSTER_START_VALUE, NavigationStatus.NavigationClusterStatus.getDefaultInstance())
        status(1_000, NavigationStatusEnum.INACTIVE)
        hideWithTheMiddle()
        route(60_000)
        assertTrue(session.ringVisible)
    }

    @Test
    fun `a status said again does not move the route's end forward`() {
        route(0)
        hideWithTheMiddle()
        status(1_000, NavigationStatusEnum.INACTIVE)
        status(8_000, NavigationStatusEnum.INACTIVE)
        route(2_000)
        assertTrue(session.ringVisible)
    }

    @Test
    fun `a new session in the middle of the route keeps the ring hidden, with a status inactive before it or none`() {
        session.maneuverCircleEnabled = false
        route(0)
        hideWithTheMiddle()
        sessionDrops()
        route(120_000)
        assertFalse("no status at the new session", session.ringVisible)
        sessionDrops()
        status(5_000, NavigationStatusEnum.INACTIVE)
        route(9_000)
        assertFalse("inactive and then the route within 10 s", session.ringVisible)
        assertEquals(emptyList<String>(), notes)
    }

    @Test
    fun `hidden during a route it stays hidden through a recalculation and the dash's link`() {
        session.maneuverCircleEnabled = false
        route(0)
        hideWithTheMiddle()
        status(1_000, NavigationStatusEnum.INACTIVE)
        status(7_000, NavigationStatusEnum.REROUTING)
        route(100)
        session.disconnect()
        route(30_000)
        assertFalse(session.ringVisible)
    }

    @Test
    fun `only the status inactive says there is no route, however long the step takes after another one`() {
        session.maneuverCircleEnabled = false
        route(0)
        hideWithTheMiddle()
        status(1_000, NavigationStatusEnum.REROUTING)
        status(1_000, NavigationStatusEnum.ACTIVE)
        route(15_000, NavigationType.TURN_NORMAL_RIGHT)
        assertFalse(session.ringVisible)
    }

    @Test
    fun `with the maneuver switch on nothing is said`() {
        hideWithTheMiddle()
        session.maneuverCircleEnabled = true // switched on after the middle hid it, before any route
        route(1_000)
        assertTrue(session.ringVisible)
        assertEquals(emptyList<String>(), notes)
    }

    @Test
    fun `the receiver hands the no-route word down to the reader, and the live sides take it to the session, the Pod not`() {
        fun source(path: String) = File("src/main/java/com/reau/app/$path").readText()
        assertTrue("private val onNoRoute = options.onNoRoute ?: {}" in source("aa/AaReceiver.kt"))
        assertTrue("onAudio, onDistanceSettled, onNoRoute)" in source("aa/AaReceiver.kt"))
        assertTrue("microphone, onDistanceSettled, onNoRoute)" in source("aa/AapMessageHandlerType.kt"))
        assertTrue("AapControlNavigation(onDistanceSettled, onNoRoute, it)" in source("aa/AapControl.kt"))
        assertTrue("options = options.copy(onNoRoute = session::onNoRoute)" in source("service/LiveSides.kt"))
        assertFalse("onNoRoute" in source("service/PodSides.kt"))
    }
}
