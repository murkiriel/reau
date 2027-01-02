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
    @Test
    fun `a motorcycle's nickname of one very long word does not put the shortcuts one to a line`() {
        val nickname = "Aaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
        val words = ShortcutWords.WordWidths { it.length * 10 }
        val widest = words.widest(ShortcutWords.measured(listOf("Dados da moto", nickname, "Telas"), nickname))
        assertFalse(MainLook.tilesInOneColumn(widest, 120))
    }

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

    /** A user with the Wi-Fi off saw nothing on the main screen: with the projection stopped, the radio off is said too (the projection on keeps its own alarm). */
    @Test
    fun `the phone's Wi-Fi off is said with the projection stopped, once, and not when it is on`() {
        val fine = BatteryUi(saverOn = false, exempt = true)
        assertEquals(listOf(Warning.WIFI_OFF), MainLook.warnings(Projection(), fine, wifiRadioOff = true))
        assertEquals(emptyList<Warning>(), MainLook.warnings(Projection(), fine, wifiRadioOff = false))
        assertEquals(listOf(Warning.WIFI_OFF, Warning.VPN), MainLook.warnings(Projection(), fine, vpn = true, wifiRadioOff = true))
        assertFalse("the radio is not an alarm of the projection", Projection().wifiOffAlarm)
    }

    @Test
    fun `with the projection on, the Wi-Fi off card is the projection's own and never twice`() {
        val fine = BatteryUi(saverOn = false, exempt = true)
        val alarm = running(AaLinkState.ACTIVE, DashLink.DROPPED).copy(wifiOff = true, wifiOffLasted = true)
        assertTrue(alarm.wifiOffAlarm)
        assertEquals(listOf(Warning.WIFI_OFF), MainLook.warnings(alarm, fine, wifiRadioOff = true))
        assertEquals(listOf(Warning.WIFI_OFF), MainLook.warnings(alarm, fine, wifiRadioOff = false))
        assertEquals("the dash ready, the radio is on whatever was read", emptyList<Warning>(), MainLook.warnings(running(AaLinkState.ACTIVE, DashLink.READY), fine, wifiRadioOff = true))
    }

    /** At the tap on Turn on the card must not go away until the projection's alarm lights (when it does is not guaranteed). */
    @Test
    fun `the Wi-Fi off card stays while the projection prepares and in its first moments, and goes with the network server`() {
        val fine = BatteryUi(saverOn = false, exempt = true)
        assertEquals(listOf(Warning.WIFI_OFF), MainLook.warnings(Projection(phase = Phase.PREPARING), fine, wifiRadioOff = true))
        assertEquals("running, the alarm not lit yet", listOf(Warning.WIFI_OFF), MainLook.warnings(running(), fine, wifiRadioOff = true))
        assertEquals(emptyList<Warning>(), MainLook.warnings(Projection(phase = Phase.PREPARING), fine, wifiRadioOff = false))
        val server = running().copy(networkServer = true)
        assertEquals("the network server has no use for the dash's Wi-Fi", emptyList<Warning>(), MainLook.warnings(server, fine, wifiRadioOff = true))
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

    // The owner's phone: 1080 by 2400 at 400 dpi is 432 dp wide, the column 392 dp, so each tile's words have (392 - 12) / 2 - 70 = 120 dp (300 px at density 2.5).
    @Test
    fun `a tile's words have half the column less the gap and what the tile takes besides them`() {
        assertEquals(120f, MainLook.twoColumnTextDp(432f - 2 * 20f), 0.001f)
        assertEquals(80f, MainLook.twoColumnTextDp(312f), 0.001f)
    }

    @Test
    fun `the shortcuts go two to a line when the longest word fits in a tile, as measured on the phone of 01-12`() {
        // The captures of 01/12 at font scale 1.15: "configurações" took about 229 px of the 300 px a tile has.
        assertFalse(MainLook.tilesInOneColumn(longestWordPx = 229, textWidthPx = 300))
    }

    @Test
    fun `the shortcuts go one to a line only when the longest word is wider than a tile's room`() {
        assertFalse("the word fills the room exactly", MainLook.tilesInOneColumn(300, 300))
        assertTrue("one pixel over", MainLook.tilesInOneColumn(301, 300))
        assertTrue("font scale 2.0: the word of 458 px", MainLook.tilesInOneColumn(458, 300))
        assertFalse("no words at all", MainLook.tilesInOneColumn(0, 300))
    }

    @Test
    fun `the words are cut at the spaces, with the dot between them kept as a word`() {
        assertEquals(listOf("Not", "installed", "·", "get", "it"), ShortcutWords.words("Not installed · get it"))
        assertEquals(listOf("Configurações"), ShortcutWords.words("  Configurações "))
        assertEquals(emptyList<String>(), ShortcutWords.words(""))
    }

    @Test
    fun `the main screen's shortcuts measure the words as the tiles draw them and ask the rule with the width of the column`() {
        val parts = java.io.File("src/main/java/com/reau/app/ui/MainParts.kt").readText()
        val words = java.io.File("src/main/java/com/reau/app/ui/ShortcutWords.kt").readText()
        val rows = java.io.File("src/main/java/com/reau/app/ui/MainShortcutRows.kt").readText()
        assertTrue("the column's own width", parts.contains("BoxWithConstraints {") && parts.contains("MainLook.twoColumnTextDp(maxWidth.value) * density.density"))
        assertTrue("the words measured, not estimated", parts.contains("MainLook.tilesInOneColumn(\n            ShortcutWords.longestPx(titles, ShortcutWords.measured(subtitles, nickname)),"))
        assertTrue("with the tiles' text styles", words.contains("MaterialTheme.typography.titleMedium") && words.contains("MaterialTheme.typography.bodySmall"))
        assertTrue("unwrapped, the real width of the word", words.contains("measurer.measure(it, titleStyle, softWrap = false, maxLines = 1).size.width"))
        assertTrue("the subtitles too", words.contains("measurer.measure(it, subtitleStyle, softWrap = false, maxLines = 1).size.width"))
        assertEquals("one place makes the rows", 1, Regex("""\n +TileRow\(""").findAll(rows).count())
        assertTrue("and it asks it", "TileRow(single, { tile(pair[0], it) }, right)" in rows)
        assertTrue("two by two, the odd one too", "shortcuts(pod, trips != null).chunked(2).forEach { pair ->" in rows)
        assertTrue("one to a line, each at the full width", rows.contains("left(Modifier.fillMaxWidth())") && rows.contains("right?.invoke(Modifier.fillMaxWidth())"))
    }

    @Test
    fun `a word is measured once for as long as its widths object lives, and the widest word wins whatever the list`() {
        val asked = ArrayList<String>()
        val widths = ShortcutWords.WordWidths { asked += it; it.length * 10 }
        assertEquals(0, widths.widest(emptyList()))
        assertEquals(0, widths.widest(listOf("", "  ")))
        assertEquals(asked, emptyList<String>())
        assertEquals(130, widths.widest(listOf("Tela do Android Auto", "Configurações")))
        assertEquals("every distinct word once", listOf("Tela", "do", "Android", "Auto", "Configurações"), asked.toList())
        // The same texts again (a recomposition): nothing is measured.
        assertEquals(130, widths.widest(listOf("Tela do Android Auto", "Configurações")))
        assertEquals(5, asked.size)
        // A new word costs only itself, and can become the widest.
        assertEquals(150, widths.widest(listOf("Configurações", "Autorizações-ok ok 23")))
        assertEquals(listOf("Tela", "do", "Android", "Auto", "Configurações", "Autorizações-ok", "ok", "23"), asked.toList())
        assertEquals("a word shorter than the widest one does not lower it", 130, widths.widest(listOf("Auto", "Configurações")))
    }

    @Test
    fun `the widths are kept per style, density and locale by a remember keyed on all of them, and the memory of words is bounded`() {
        val words = java.io.File("src/main/java/com/reau/app/ui/ShortcutWords.kt").readText()
        assertTrue(words.contains("remember(measurer, titleStyle, density, locales)") && words.contains("remember(measurer, subtitleStyle, density, locales)"))
        assertTrue("the density with the font scale, and the locale, are read", words.contains("LocalDensity.current") && words.contains("LocalConfiguration.current.locales.toLanguageTags()"))
        val measured = ArrayList<String>()
        val widths = ShortcutWords.WordWidths { measured += it; 1 }
        for (n in 0 until 300) widths.widest(listOf("word$n"))
        measured.clear()
        widths.widest(listOf("word299"))
        assertTrue("a word still in memory is not measured again", measured.isEmpty())
        widths.widest(listOf("word0"))
        assertEquals("a word the bounded memory let go is measured again, and the answer is the same", listOf("word0"), measured.toList())
    }
}
