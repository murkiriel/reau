package com.reau.app.ui

import com.reau.app.ui.DashFindingLook.Help.ALLOW_LIST
import com.reau.app.ui.DashFindingLook.Help.LOCATION_OFF
import com.reau.app.ui.DashFindingLook.Help.RADIO_OFF
import com.reau.app.ui.DashFindingLook.Help.SEARCHING
import com.reau.app.ui.DashFindingLook.Look
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Wi-Fi screen while the dash is not known, state by state: with no list to come, the field of the name is there, with what to switch on. */
class DashFindingLookTest {
    private data class State(val known: Boolean, val allowed: Boolean, val locationOff: Boolean, val radioOff: Boolean)

    @Test
    fun `permission, Location, radio and name, every state`() {
        val table = mapOf(
            State(known = false, allowed = true, locationOff = false, radioOff = false) to Look(SEARCHING, false),
            State(known = false, allowed = true, locationOff = true, radioOff = false) to Look(LOCATION_OFF, true),
            State(known = false, allowed = true, locationOff = false, radioOff = true) to Look(RADIO_OFF, false),
            State(known = false, allowed = true, locationOff = true, radioOff = true) to Look(RADIO_OFF, false),
            // Without the permission the Location switch is not read as off (LocationSwitch), and would change nothing if it were.
            State(known = false, allowed = false, locationOff = false, radioOff = false) to Look(ALLOW_LIST, true),
            State(known = false, allowed = false, locationOff = true, radioOff = false) to Look(ALLOW_LIST, true),
            State(known = false, allowed = false, locationOff = false, radioOff = true) to Look(ALLOW_LIST, true),
            State(known = false, allowed = false, locationOff = true, radioOff = true) to Look(ALLOW_LIST, true),
        ) + listOf(true, false).flatMap { allowed ->
            listOf(true, false).flatMap { off ->
                listOf(true, false).map { radio -> State(known = true, allowed, off, radio) to Look(null, false) }
            }
        }
        assertEquals(16, table.size)
        table.forEach { (s, expected) -> assertEquals("$s", expected, DashFindingLook.of(s.known, s.allowed, s.locationOff, s.radioOff)) }
    }

    /** Read from the source, since the screen needs a device to run. */
    @Test
    fun `the screen is given the Location switch, read again when the focus comes back, and says how to switch it on`() {
        val screens = File("src/main/java/com/reau/app/MainScreens.kt").readText()
        assertTrue("locationOff = locationOffSeen(live.activity, live.state().locationOff)," in screens)
        assertTrue("remember(atResume, focused) { com.reau.app.ui.LocationSwitch.read(activity) }" in screens)
        val screen = File("src/main/java/com/reau/app/ui/WifiScreen.kt").readText()
        assertTrue("WifiGroup(settings, pairing, actions, scanAllowed, projectionRunning, wifiRadioOff, onOpenWifiPanel, locationOff, canForget)" in screen)
        assertTrue("val canForget = forgetDashShown(motos?.bikes)\n" in screen)
        assertTrue("DashFindingLook.of(known, scanAllowed, locationOff, wifiRadioOff)" in screen)
        assertTrue("DashFindingLook.Help.LOCATION_OFF -> LocationOff()" in screen)
        assertTrue("stringResource(R.string.warn_location)," in screen.substringAfter("private fun LocationOff()"))
    }
}
