package com.reau.app.dash

import com.reau.app.dash.protocol.DashCommands
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * In the wallpaper mode the picture is all the dash shows: its maneuver ring is never sent, by a rule of the code and not by the rider's switch. Neither the switch on, nor a touch of the
 * joystick in the map mode (which brings the ring back with the switch off), nor a call, nor the dash's analog screen puts it on the glass; the route card goes with the bubble hidden.
 */
class DashSessionWallpaperModeTest {
    @get:Rule val phonePorts = PhonePortsRule()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val session = DashSession(scope).also { it.wallpaperMode = true }
    private val socket = DashSocket()
    private val hidden = DashCommands.NAV_MANEUVER_NONE

    @After
    fun tearDown() {
        session.disconnect()
        scope.cancel()
    }

    private fun glyph(): Int {
        val pkt = session.routeCardNow()
        var i = 17
        while (i + 4 <= pkt.size) {
            val len = ((pkt[i + 2].toInt() and 0xFF) shl 8) or (pkt[i + 3].toInt() and 0xFF)
            if ((pkt[i].toInt() and 0xFF) == 5 && (pkt[i + 1].toInt() and 0xFF) == 0x02) return pkt[i + 4].toInt() and 0xFF
            i += 4 + len
        }
        error("no glyph in the route card")
    }

    private fun tlv(type: Int, sub: Int, value: ByteArray) =
        byteArrayOf(type.toByte(), sub.toByte(), ((value.size shr 8) and 0xFF).toByte(), (value.size and 0xFF).toByte()) + value

    private fun screen(value: Int) = byteArrayOf(0x00, 0x00, 0x00, 1, 0x00, 0x00, 0x00, 0x00) + tlv(0x09, 0x07, byteArrayOf(value.toByte()))

    @Test
    fun `with the switch on the ring is still not sent`() {
        session.maneuverCircleEnabled = true
        assertFalse(session.ringVisible)
        assertEquals(hidden, glyph())
    }

    @Test
    fun `without the wallpaper mode the same switch sends it`() {
        session.wallpaperMode = false
        session.maneuverCircleEnabled = true
        assertTrue(session.ringVisible)
        assertEquals(0x3C, glyph())
    }

    @Test
    fun `a touch of the joystick in the map mode does not bring the ring back`() {
        session.maneuverCircleEnabled = false
        for (code in listOf(0x13, 0x14, 0x15, 0x12, 0x18)) {
            assertFalse("0x%02X".format(code), session.ringAfterPress(code))
            assertFalse(session.ringVisible)
            assertEquals(hidden, glyph())
        }
    }

    @Test
    fun `the screen of Android Auto does not bring it back either, and says nothing of it`() {
        val notes = mutableListOf<String>()
        session.onRingChange = { notes += it }
        session.maneuverCircleEnabled = false
        assertFalse(session.ringAfterScreen(com.reau.app.aa.AaScreen.NAV))
        assertEquals(emptyList<String>(), notes)
        assertEquals(hidden, glyph())
    }

    @Test
    fun `a call does not put it on the glass`() {
        session.maneuverCircleEnabled = false
        session.showCaller("someone")
        assertFalse(session.ringVisible)
        assertEquals(hidden, glyph())
    }

    @Test
    fun `the dash's analog screen does not put it on the glass`() {
        session.maneuverCircleEnabled = false
        session.dispatchIncoming(screen(0x55), socket)
        assertFalse(session.ringVisible)
        assertEquals(hidden, glyph())
    }

    @Test
    fun `the info ring is not shown, and the dash's down button does not turn it`() {
        session.ringCycleOn = true
        assertFalse(session.infoVisible)
        val step = session.ringStep
        session.ringAfterPress(0x15)
        assertEquals("the choice kept for the next ride with Android Auto is left as it was", step, session.ringStep)
    }

    @Test
    fun `without the wallpaper mode the info ring shows`() {
        session.wallpaperMode = false
        session.ringCycleOn = true
        assertTrue(session.infoVisible)
    }
}
