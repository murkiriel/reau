package com.reau.app.ui

import com.reau.app.bikes.Bike
import com.reau.app.bikes.BikeBook
import com.reau.app.bikes.BikeKey
import com.reau.app.bikes.BikeShown
import com.reau.app.bikes.BikesShown
import com.reau.app.bikes.snapshot
import com.reau.app.data.KeystoreBackedPrefsTest.FakePrefs
import com.reau.app.settings.PanelType
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** The motorcycle is changed in one place, "Minhas motos" (the owner's decision of 01/01/2027): what the settings say in the place of the choice of the panel, and the first one of the other panel. */
class BikePanelLineTest {
    private val dash = BikeShown(1, PanelType.DASH)
    private val pod = BikeShown(2, PanelType.POD)
    private fun source(name: String) = File("src/main/java/com/reau/app/$name").readText()

    private fun offered(bikes: BikesShown?, stopped: Boolean = true) = bikeConnect(bikes, stopped) {}

    @Test
    fun `with a motorcycle known and current the settings say it, and with none the choice stays`() {
        val open = {}
        assertNull("not read yet", panelBikeOf(null, open))
        assertNull("the first time", panelBikeOf(BikesShown(), open))
        assertNull("motorcycles, and none current", panelBikeOf(BikesShown(listOf(dash)), open))
        val moto = panelBikeOf(BikesShown(listOf(dash, pod), current = 2), open)!!
        assertSame(pod, moto.bike)
        assertSame(open, moto.onOpen)
    }

    @Test
    fun `with the panel of no motorcycle in use there is none current, so the choice comes back and it can be given up`() {
        val book = BikeBook(FakePrefs())
        book.add(Bike(0, PanelType.DASH, BikeKey("RE_ZZ99_000111")))
        book.panel = { PanelType.DASH }
        assertTrue(panelBikeOf(book.snapshot(null)) {} != null)
        book.panel = { PanelType.POD }
        assertNull(panelBikeOf(book.snapshot(null)) {})
    }

    @Test
    fun `motorcycles of one panel alone offer the first of the other, without the switch`() {
        assertEquals(PanelType.POD, offered(BikesShown(listOf(dash), current = 1))?.type)
        assertEquals(PanelType.POD, offered(BikesShown(listOf(dash, dash.copy(number = 3)), current = 3))?.type)
        assertEquals(PanelType.DASH, offered(BikesShown(listOf(pod), current = 2))?.type)
        assertEquals("also with none current", PanelType.DASH, offered(BikesShown(listOf(pod)))?.type)
        assertEquals("one that only a copy brought is of its panel", PanelType.POD, offered(BikesShown(listOf(dash.copy(here = false))))?.type)
    }

    @Test
    fun `nothing is offered with both panels, with no motorcycle, or with the switch, which has its own line`() {
        assertNull(offered(null))
        assertNull(offered(BikesShown()))
        assertNull(offered(BikesShown(listOf(dash, pod), current = 1)))
        assertNull(offered(BikesShown(listOf(dash), current = 1, linked = true)))
        assertNull(offered(BikesShown(listOf(pod), current = 2, linked = true)))
    }

    @Test
    fun `with the projection on it waits for REau to be turned off, and a tap connects the panel offered`() {
        val bikes = BikesShown(listOf(dash), current = 1)
        assertFalse(offered(bikes, stopped = false)!!.enabled)
        assertTrue(offered(bikes, stopped = true)!!.enabled)
        val chosen = ArrayList<PanelType>()
        bikeConnect(bikes, true) { chosen += it }!!.onClick()
        assertEquals(listOf(PanelType.POD), chosen)
    }

    @Test
    fun `the line of Minhas motos makes the choice as the tile of the settings does, and the line of the settings opens the list`() {
        val data = source("ui/BikeDataScreen.kt")
        assertTrue(data, "val connect = bikeConnect(bikes, stopped) {\n        choosePanel(context, settings, it, save)\n        toData()\n    }" in data)
        assertTrue("add = add, connect = connect," in data)
        assertTrue("actions.connect?.let { BikeConnectRow(it) }" in source("ui/BikesPage.kt"))
        assertTrue("choosePanel(context, s, type, change)" in source("ui/PanelTypeUi.kt"))
        assertTrue("moto = com.reau.app.ui.panelBike { nav.page = SettingsPage.BIKES }," in source("MainScreens.kt"))
        assertTrue("if (page == SettingsPage.WIFI || page == SettingsPage.BIKES) {" in source("MainScreens.kt"))
    }

    @Test
    fun `opened from the settings the page is the list, back from it leaves, and after a choice it is the page as always`() {
        val data = source("ui/BikeDataScreen.kt")
        assertTrue("mutableStateOf(if (leaveList == null) BikePage.DATA else BikePage.LIST)" in data)
        assertTrue("var direct by rememberSaveable { mutableStateOf(leaveList != null) }" in data)
        assertTrue("fun toData() {\n        page = BikePage.DATA\n        direct = false\n    }" in data)
        assertTrue("val back = leaveList.takeIf { direct } ?: ::toData" in data)
        assertTrue("BackHandler(onBack = back)" in data && "onBack = back, onChoose" in data)
        assertTrue("leaveList = { nav.page = SettingsPage.NONE }.takeIf { nav.page == SettingsPage.BIKES }," in source("MainScreens.kt"))
    }

    @Test
    fun `the line has the drawing of the panel, the name of the motorcycle, the panel unless it is the name, and where a tap goes`() {
        val line = source("ui/BikePanelLine.kt").substringAfter("internal fun BikePanelLine(")
        for (part in listOf(
            "clickable(role = Role.Button, onClick = moto.onOpen)", "PanelArt.drawable(bike.type, LocalREauDark.current)", "Text(bikeTitle(bike),",
            "if (!bike.unnamed) Text(stringResource(PanelArt.name(bike.type))", "R.string.moto_tap_to_change", "R.drawable.ic_ms_chevron_right",
        )) assertTrue(part, part in line)
        val group = source("ui/PanelTypeUi.kt")
        assertTrue("if (moto == null) R.string.group_panel_type else R.string.group_bike_panel" in group)
        assertTrue("with the motorcycle there are no tiles", "if (moto == null) {\n                Row(Modifier.fillMaxWidth()" in group)
        assertTrue("nor the row of the choice", "if (moto == null) {\n        SettingRow(" in group && "BikePanelLine(moto)" in group)
    }

    @Test
    fun `with one motorcycle alone the card leads to the list when the list connects the other panel, and with two it changes`() {
        assertTrue(offered(BikesShown(listOf(dash), current = 1)) != null)
        assertNull("with the switch the card adds, as before", offered(BikesShown(listOf(dash), current = 1, linked = true)))
        assertTrue("{ page = BikePage.LIST }, add, connect != null) }," in source("ui/BikeDataScreen.kt"))
        assertTrue("motos.add, alone, motos.toList)" in source("ui/WifiScreen.kt"))
        val card = source("ui/BikeCard.kt")
        val change = card.indexOf("if (several) {")
        val list = card.indexOf("} else if (toList) {\n                CardButton(stringResource(R.string.moto_list), \"moto_change\", onChange)")
        assertTrue(card, change in 0 until list && list < card.indexOf("} else if (add?.enabled == true) {"))
    }

    @Test
    fun `the new texts are in the ten languages`() {
        val folders = listOf("", "-pt", "-es", "-it", "-fr", "-de", "-in", "-hi", "-th", "-ko")
        for (folder in folders) {
            val xml = File("src/main/res/values$folder/strings.xml").readText()
            for (name in listOf("group_bike_panel", "moto_tap_to_change", "moto_connect_with")) {
                assertTrue("$folder/$name", Regex("""<string name="$name">[^<]+</string>""").containsMatchIn(xml))
            }
            assertTrue(folder, Regex("""<string name="moto_connect_with">[^<]*%1\${'$'}s[^<]*</string>""").containsMatchIn(xml))
        }
        val pt = File("src/main/res/values-pt/strings.xml").readText()
        assertTrue("<string name=\"group_bike_panel\">Moto e painel</string>" in pt)
        assertTrue("<string name=\"moto_tap_to_change\">Toque para trocar de moto</string>" in pt)
    }
}
