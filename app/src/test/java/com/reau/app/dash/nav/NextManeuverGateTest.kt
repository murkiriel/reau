package com.reau.app.dash.nav

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The hysteresis of the maneuver after the next: on at 500 m, off only past 530 m, and the state is the caller's. */
class NextManeuverGateTest {
    /** The state after each of the distances in order, from [start]. */
    private fun walk(vararg meters: Int, start: Boolean = false): List<Boolean> {
        var on = start
        return meters.map { m -> NextManeuverGate.shown(m, on).also { on = it } }
    }

    @Test
    fun `it appears as the distance reaches the limit, not before`() {
        assertFalse(NextManeuverGate.shown(501, wasShown = false))
        assertTrue(NextManeuverGate.shown(500, wasShown = false))
        assertTrue(NextManeuverGate.shown(80, wasShown = false))
    }

    @Test
    fun `once on it goes away only past the limit by more than 30 m`() {
        assertTrue(NextManeuverGate.shown(530, wasShown = true))
        assertFalse(NextManeuverGate.shown(531, wasShown = true))
        assertFalse(NextManeuverGate.shown(2_000, wasShown = true))
    }

    @Test
    fun `a wobble of 10 m around the limit does not blink, on the way in and on the way out`() {
        // Coming in: 510, 495, 505, 490, 510, 495: on at the first 495 and still on at every later one.
        assertEquals(listOf(false, true, true, true, true, true), walk(510, 495, 505, 490, 510, 495))
        // Going out (on, then the distance grows past 500 and wobbles by 10 m): still on up to 530.
        assertEquals(listOf(true, true, true, true), walk(495, 510, 495, 510))
        assertEquals(listOf(true, true, true, true), walk(520, 510, 525, 505, start = true))
    }

    @Test
    fun `the real crossing works both ways`() {
        // Approaching: far, then in.
        assertEquals(listOf(false, false, true, true, true), walk(900, 600, 500, 300, 100))
        // Receding (a re-route, or a longer step): on until 530 m, off from 531 m, and off stays off until it is back to 500 m.
        assertEquals(listOf(true, true, false, false, false, true), walk(400, 530, 531, 520, 510, 500, start = true))
    }

    @Test
    fun `a new route starts from off whatever the last one left`() {
        // A route that ended on (state true) and a new one that starts at 520 m: the caller resets, so the first figure decides alone and it is off.
        assertFalse(NextManeuverGate.shown(520, wasShown = false))
        assertTrue(NextManeuverGate.shown(520, wasShown = true))
    }

    @Test
    fun `the numbers are the ones the dash's proximity bar draws`() {
        assertEquals(500, NextManeuverGate.LIMIT_M)
        assertEquals(30, NextManeuverGate.MARGIN_M)
    }
}
