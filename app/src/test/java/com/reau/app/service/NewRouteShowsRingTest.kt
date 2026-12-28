package com.reau.app.service

import com.reau.app.aa.AaScreen
import com.reau.app.aa.NavGuidance
import com.reau.app.dash.DashSession
import com.reau.app.dash.nav.DrivingSide
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The joystick's middle takes the pin off with no route; the route that starts later shows its arrow (the live sides' own `showGuidance`). */
class NewRouteShowsRingTest {
    private var now = 10_000L
    private val scope = CoroutineScope(SupervisorJob())
    private val session = DashSession(scope, clockMs = { now })
    private val notes = mutableListOf<String>()
    private val showGuidance = Class.forName("com.reau.app.service.LiveSidesKt").declaredMethods.single { it.name == "showGuidance" }.apply { isAccessible = true }
    private val turn = NavGuidance(active = true, maneuverType = 4, distanceToManeuverMeters = 300, distanceRemainingMeters = 5_000)

    @After
    fun tearDown() = scope.cancel()

    private fun after(ms: Long, guidance: NavGuidance) {
        now += ms
        showGuidance.invoke(null, session, guidance, false, false, DrivingSide.RIGHT_HAND)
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
        after(180_000, NavGuidance(active = true)) // the status "active" comes before the first step
        assertFalse(session.ringVisible)
        after(50, turn)
        assertTrue(session.ringVisible)
        assertEquals(1, notes.size)
    }

    @Test
    fun `hidden during a route it stays hidden through a recalculation, the dash's link and Android Auto's own`() {
        session.maneuverCircleEnabled = false
        after(0, turn)
        hideWithTheMiddle()
        after(1_000, turn.copy(distanceToManeuverMeters = 0))
        after(1_000, NavGuidance.INACTIVE_BY_STATUS)
        after(7_000, turn.copy(rerouting = true))
        session.disconnect()
        after(30_000, turn)
        after(1_000, NavGuidance.INACTIVE) // Android Auto's session ended
        after(60_000, turn)
        assertFalse(session.ringVisible)
        assertEquals(emptyList<String>(), notes)
    }

    @Test
    fun `a route ended and another begun shows it`() {
        session.maneuverCircleEnabled = false
        after(0, turn)
        hideWithTheMiddle()
        after(1_000, NavGuidance.INACTIVE_BY_STATUS)
        after(10_000, turn)
        assertTrue(session.ringVisible)
    }

    @Test
    fun `with the maneuver switch on nothing is said`() {
        hideWithTheMiddle()
        session.maneuverCircleEnabled = true // switched on after the middle hid it, before any route
        after(0, turn)
        assertTrue(session.ringVisible)
        assertEquals(emptyList<String>(), notes)
    }
}
