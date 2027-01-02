package com.reau.app.ui

import com.reau.app.aa.AaScreen
import org.junit.Assert.assertEquals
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
    fun `a tap only changes the tab in sight, and both tabs have their subtitle`() {
        val panel = File("src/main/java/com/reau/app/ui/FitPanel.kt").readText()
        assertTrue("val cropped = s.cropScreen(screen)" in panel)
        assertTrue("var tab by remember(cropped) { mutableStateOf(FitTab.opening(cropped)) }" in panel)
        assertTrue("the assistant goes by the screen shown", "FitAssistantCard(s, change, screen)" in panel)
        assertTrue("the other tab says it is not in use", "if (s.mapCropAlways && tab == FitTab.APPS) {" in panel && "R.string.map_crop_always_note" in panel)
        assertTrue("val onTab = { to: FitTab -> tab = to }" in panel)
        assertTrue("FitBlocks(tab, onTab, s, change)" in panel)
        for (sub in listOf("tab_nav_sub", "tab_apps_sub")) assertTrue(sub, "stringResource(R.string.$sub), FitTab." in panel)
    }

    @Test
    fun `the Android Auto screen is given the crop's screen`() {
        val main = File("src/main/java/com/reau/app/MainActivity.kt").readText()
        assertTrue("val screen = com.reau.app.aa.AaScreens.watch.crop.collectAsStateWithLifecycle().value" in main)
    }
}
