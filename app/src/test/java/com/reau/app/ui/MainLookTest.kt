package com.reau.app.ui

import com.reau.app.R
import com.reau.app.aa.AaLinkState
import com.reau.app.service.DashLink
import com.reau.app.service.Phase
import com.reau.app.service.Projection
import com.reau.app.ui.MainLook.Warning
import com.reau.app.ui.components.StatusKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNull
import org.junit.Test

/** The main screen: how it shows each state. */
class MainLookTest {
    private fun running(aa: AaLinkState = AaLinkState.CONNECTING, dash: DashLink = DashLink.CONNECTING, card: Boolean = false) =
        Projection(phase = Phase.RUNNING, androidAuto = aa, dash = dash, card = card)

    @Test
    fun `each Android Auto state takes its colour`() {
        val expected = mapOf(
            AaLinkState.IDLE to StatusKind.IDLE,
            AaLinkState.CONNECTING to StatusKind.CONNECTING,
            AaLinkState.DROPPED to StatusKind.CONNECTING,
            AaLinkState.ACTIVE to StatusKind.OK,
            AaLinkState.SERVER_OFF to StatusKind.ERROR,
            AaLinkState.UNRESPONSIVE to StatusKind.ERROR,
            AaLinkState.CLOSING_PREVIOUS to StatusKind.CONNECTING,
            AaLinkState.NOT_CALLING to StatusKind.ERROR,
        )
        assertEquals(AaLinkState.entries.toSet(), expected.keys)
        for ((state, kind) in expected) assertEquals(state.name, kind, MainLook.androidAutoKind(running(aa = state)))
        assertEquals(StatusKind.IDLE, MainLook.androidAutoKind(Projection()))
    }

    @Test
    fun `each dash state takes its colour`() {
        val expected = mapOf(
            DashLink.OFF to StatusKind.IDLE,
            DashLink.CONNECTING to StatusKind.CONNECTING,
            DashLink.DROPPED to StatusKind.CONNECTING,
            DashLink.READY to StatusKind.OK,
            DashLink.TAKEN to StatusKind.ERROR,
            DashLink.NAME_NEEDED to StatusKind.ERROR,
        )
        assertEquals(DashLink.entries.toSet(), expected.keys)
        for ((link, kind) in expected) assertEquals(link.name, kind, MainLook.dashKind(running(dash = link)))
    }

    @Test
    fun `preparing, both sides are connecting`() {
        val preparing = Projection(phase = Phase.PREPARING)
        assertEquals(StatusKind.CONNECTING, MainLook.androidAutoKind(preparing))
        assertEquals(StatusKind.CONNECTING, MainLook.dashKind(preparing))
    }

    @Test
    fun `the card in place of Android Auto is ready once running`() {
        assertEquals(StatusKind.OK, MainLook.androidAutoKind(running(aa = AaLinkState.IDLE, card = true)))
    }

    @Test
    fun `each headline has its line under it`() {
        assertEquals(R.string.sub_stopped, MainLook.sub(Projection()))
        assertEquals(R.string.sub_stopping, MainLook.sub(Projection(stopping = true)))
        assertNull("a failed start says its reason instead", MainLook.sub(Projection(problem = "SecurityException")))
        assertEquals(R.string.sub_preparing, MainLook.sub(Projection(phase = Phase.PREPARING)))
        assertEquals(R.string.sub_connecting, MainLook.sub(running()))
        assertEquals("the wallpaper mode waits for the dash alone", R.string.sub_connecting_wallpaper, MainLook.sub(running().copy(card = true)))
        assertEquals(R.string.sub_streaming, MainLook.sub(running(AaLinkState.ACTIVE, DashLink.READY)))
        assertEquals(R.string.sub_card, MainLook.sub(running(AaLinkState.ACTIVE, DashLink.READY, card = true)))
        assertEquals(R.string.sub_server_off, MainLook.sub(running(aa = AaLinkState.SERVER_OFF)))
        assertEquals(R.string.sub_unresponsive, MainLook.sub(running(aa = AaLinkState.UNRESPONSIVE)))
        assertEquals(R.string.sub_closing_previous, MainLook.sub(running(aa = AaLinkState.CLOSING_PREVIOUS)))
        assertEquals(R.string.sub_dash_searching, MainLook.sub(running(AaLinkState.ACTIVE, DashLink.DROPPED)))
        assertEquals(R.string.sub_dash_join_ask, MainLook.sub(running(AaLinkState.ACTIVE, DashLink.DROPPED).copy(dashFirstJoin = true)))
        // Dash not seen in the scan (flag off): no "tap Connect" promise, the old line.
        assertEquals(R.string.sub_dash_searching, MainLook.sub(running(AaLinkState.ACTIVE, DashLink.DROPPED).copy(dashFirstJoin = false)))
        assertEquals(R.string.sub_dash_lost, MainLook.sub(running(AaLinkState.ACTIVE, DashLink.DROPPED).copy(dashWasReady = true)))
        assertEquals(R.string.sub_dash_taken, MainLook.sub(running(AaLinkState.ACTIVE, DashLink.TAKEN)))
        assertEquals(R.string.sub_name_needed, MainLook.sub(running(AaLinkState.ACTIVE, DashLink.NAME_NEEDED)))
    }

    @Test
    fun `the warnings show while their trouble lasts, in their set order`() {
        val fine = BatteryUi(saverOn = false, exempt = true)
        assertEquals(emptyList<Warning>(), MainLook.warnings(running(AaLinkState.ACTIVE, DashLink.READY), fine))
        assertEquals(listOf(Warning.SERVER_OFF), MainLook.warnings(running(aa = AaLinkState.SERVER_OFF), fine))
        assertEquals(listOf(Warning.UNRESPONSIVE), MainLook.warnings(running(aa = AaLinkState.UNRESPONSIVE), fine))
        assertEquals(listOf(Warning.CLOSING_PREVIOUS), MainLook.warnings(running(aa = AaLinkState.CLOSING_PREVIOUS), fine))
        assertEquals(listOf(Warning.DASH_TAKEN), MainLook.warnings(running(dash = DashLink.TAKEN), fine))
        assertEquals(listOf(Warning.NAME_NEEDED), MainLook.warnings(running(dash = DashLink.NAME_NEEDED), fine))
        assertEquals(
            listOf(Warning.SERVER_OFF, Warning.BATTERY_EXEMPTION, Warning.BATTERY_SAVER, Warning.DASH_TAKEN),
            MainLook.warnings(running(AaLinkState.SERVER_OFF, DashLink.TAKEN), BatteryUi(saverOn = true, exempt = false)),
        )
        assertEquals(listOf(Warning.BATTERY_SAVER), MainLook.warnings(Projection(), BatteryUi(saverOn = true, exempt = true)))
    }

    @Test
    fun `the Android Auto screen opens with the projection on, outside the card mode`() {
        // Also without the dash, to fit the picture at home.
        assertNull(MainLook.screenUnavailable(running()))
        assertNull(MainLook.screenUnavailable(running(AaLinkState.ACTIVE, DashLink.READY)))
        assertEquals(R.string.reason_stopped, MainLook.screenUnavailable(Projection()))
        assertEquals(R.string.reason_waiting, MainLook.screenUnavailable(Projection(phase = Phase.PREPARING)))
        assertEquals(R.string.reason_card, MainLook.screenUnavailable(running(AaLinkState.ACTIVE, DashLink.READY, card = true)))
    }

    /**
     * Observed on a device: a VPN held REau, and Android refused it the bike's Wi-Fi (EPERM) with
     * nothing on the screen but the dash "lost". With REau's traffic in a VPN, the main screen says so, last.
     */
    @Test
    fun `Location switched off with the permission given is said, last`() {
        val fine = BatteryUi(saverOn = false, exempt = true)
        assertEquals(listOf(Warning.LOCATION_OFF), MainLook.warnings(Projection(), fine, locationOff = true))
        assertEquals(listOf(Warning.VPN, Warning.LOCATION_OFF), MainLook.warnings(Projection(), fine, vpn = true, locationOff = true))
        assertEquals(emptyList<Warning>(), MainLook.warnings(Projection(), fine, locationOff = false))
    }

    @Test
    fun `a VPN holding REau is said, after the other warnings`() {
        val fine = BatteryUi(saverOn = false, exempt = true)
        assertEquals(listOf(Warning.VPN), MainLook.warnings(Projection(), fine, vpn = true))
        assertEquals(listOf(Warning.BATTERY_SAVER, Warning.VPN), MainLook.warnings(Projection(), BatteryUi(saverOn = true, exempt = true), vpn = true))
        assertEquals(emptyList<Warning>(), MainLook.warnings(Projection(), fine, vpn = false))
    }

    @Test
    fun `the line under a mute server's headline says the menu by hand, and no other state changes with it`() {
        assertEquals(R.string.sub_unresponsive, MainLook.sub(running(aa = AaLinkState.UNRESPONSIVE)))
        assertEquals(R.string.sub_closing_previous, MainLook.sub(running(aa = AaLinkState.CLOSING_PREVIOUS)))
        assertEquals(R.string.sub_server_off, MainLook.sub(running(aa = AaLinkState.SERVER_OFF)))
    }

    // The banca's phone: 1080 by 2400 at 400 dpi is 432 dp wide, the column 392 dp, so each tile's words have (392 - 12) / 2 - 70 = 120 dp.
    private val column = 432f - 2 * MainLook.SCREEN_MARGIN_DP

    @Test
    fun `the shortcuts go two to a line at the normal text size on a 432 dp phone`() {
        assertFalse(MainLook.tilesInOneColumn(column, 1.0f))
    }

    @Test
    fun `the shortcuts go one to a line when the longest word no longer fits in half the width`() {
        // 120 dp of room: the 112 dp word fits up to the scale of 120 / 112 and no further.
        assertFalse("the word fills the room exactly", MainLook.tilesInOneColumn(column, 120f / MainLook.LONGEST_WORD_DP))
        assertTrue(MainLook.tilesInOneColumn(column, 1.1f))
        assertTrue("the banca's font scale", MainLook.tilesInOneColumn(column, 2.0f))
        assertTrue("the owner's 1.5", MainLook.tilesInOneColumn(column, 1.5f))
    }

    @Test
    fun `a narrower phone goes one to a line sooner`() {
        assertTrue("360 dp wide, text at the normal size", MainLook.tilesInOneColumn(360f - 2 * MainLook.SCREEN_MARGIN_DP, 1.0f))
        assertFalse("600 dp wide, text a little larger", MainLook.tilesInOneColumn(600f - 2 * MainLook.SCREEN_MARGIN_DP, 1.3f))
        assertTrue("600 dp wide, the text at 2.0", MainLook.tilesInOneColumn(600f - 2 * MainLook.SCREEN_MARGIN_DP, 2.0f))
    }

    @Test
    fun `the main screen's shortcuts ask the rule with the width of the column and the font scale`() {
        val parts = java.io.File("src/main/java/com/reau/app/ui/MainParts.kt").readText()
        assertTrue(parts.contains("MainLook.tilesInOneColumn(LocalWindowInfo.current.containerSize.width / density.density - 2 * MainLook.SCREEN_MARGIN_DP, density.fontScale)"))
        assertEquals("every row asks it", 4, Regex("""TileRow\(single, \{""").findAll(parts).count())
        assertTrue("one to a line, each at the full width", parts.contains("left(Modifier.fillMaxWidth())") && parts.contains("right?.invoke(Modifier.fillMaxWidth())"))
        val screen = java.io.File("src/main/java/com/reau/app/ui/MainScreen.kt").readText()
        assertTrue("the column's margin is the rule's", screen.contains("start = 20.dp, end = 20.dp") && MainLook.SCREEN_MARGIN_DP == 20f)
    }
}
