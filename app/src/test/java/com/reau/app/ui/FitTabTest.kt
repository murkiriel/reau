package com.reau.app.ui

import com.reau.app.aa.AaScreen
import com.reau.app.settings.FixedCrop
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** The fit opens on the tab of the screen Android Auto shows now. */
class FitTabTest {
    @Test
    fun `the fit opens on the tab of the screen shown`() {
        assertEquals(FitTab.NAV, FitTab.opening(AaScreen.NAV))
        assertEquals("the app menu has no tab: it shares the others'", FitTab.APPS, FitTab.opening(AaScreen.MENU))
        assertEquals(FitTab.APPS, FitTab.opening(AaScreen.APPS))
        assertEquals("not known yet: the apps'", FitTab.APPS, FitTab.opening(AaScreen.UNKNOWN))
    }

    @Test
    fun `the tabs are in the order of the rail`() {
        assertEquals(listOf("fit_tab_nav", "fit_tab_apps"), FitTab.entries.map { it.tag })
    }

    @Test
    fun `with the automatic crop off the tab is the crop chosen, and the other way round`() {
        assertEquals(FitTab.NAV, FitTab.of(FixedCrop.NAV))
        assertEquals(FitTab.APPS, FitTab.of(FixedCrop.APPS))
        assertEquals(listOf(FixedCrop.NAV, FixedCrop.APPS), FitTab.entries.map { it.crop })
    }

    @Test
    fun `the panel opens on the saved choice, saves a tap, and has no switch any more`() {
        val panel = File("src/main/java/com/reau/app/ui/FitPanel.kt").readText()
        assertTrue("val tab = if (s.autoCrop) looked else FitTab.of(s.fixedCrop)" in panel)
        assertTrue("if (s.autoCrop) looked = to else change(s.copy(fixedCrop = to.crop))" in panel)
        assertTrue("FitBlocks(tab, onTab, s, change)" in panel)
        // The switch is in the settings' group "Avançado" (22/12/2026): the screen neither draws it nor writes it.
        for (gone in listOf("R.string.auto_crop_title", "copy(autoCrop", "\"auto_crop\"")) assertFalse(gone, gone in panel)
    }

    @Test
    fun `only with the automatic crop off a line over the tabs says whose crop it is and where the switch is`() {
        val panel = File("src/main/java/com/reau/app/ui/FitPanel.kt").readText()
        val blocks = panel.substringAfter("private fun FitBlocks(").substringBefore("\n}\n")
        assertTrue(blocks, blocks.indexOf("if (!s.autoCrop) AutoCropOffNote()") in 0 until blocks.indexOf("TabRail("))
        assertEquals("drawn in one place only", 2, Regex("AutoCropOffNote\\(\\)").findAll(panel).count())
        val note = panel.substringAfter("private fun AutoCropOffNote()").substringBefore("\n}\n")
        assertTrue(note, "stringResource(R.string.auto_crop_off_note)" in note && "testTag(\"auto_crop_off_note\")" in note)
        // It names the place in the words of the settings and of the group.
        for (folder in listOf("values", "values-pt", "values-es", "values-it", "values-de", "values-fr", "values-hi", "values-th", "values-in", "values-ko")) {
            val xml = File("src/main/res/$folder/strings.xml").readText()
            fun text(name: String) = Regex("""<string name="$name">(.*?)</string>""").find(xml)!!.groupValues[1]
            val said = text("auto_crop_off_note")
            assertTrue("$folder: $said", text("settings_title") in said && text("group_advanced") in said)
        }
    }

    @Test
    fun `the Android Auto screen is given the screen in force`() {
        val main = File("src/main/java/com/reau/app/MainActivity.kt").readText()
        assertTrue("val seen = com.reau.app.aa.AaScreens.watch.screen.collectAsStateWithLifecycle().value" in main)
        assertTrue("val screen = settings.cropScreen(if (seen == com.reau.app.aa.AaScreen.UNKNOWN) held ?: seen else seen)" in main)
        val panel = File("src/main/java/com/reau/app/ui/FitPanel.kt").readText()
        for (sub in listOf("tab_nav_sub", "tab_apps_sub")) assertTrue("no subtitle with it off: $sub", "stringResource(R.string.$sub).takeIf { s.autoCrop }" in panel)
    }
}
