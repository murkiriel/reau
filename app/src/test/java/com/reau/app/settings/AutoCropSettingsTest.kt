package com.reau.app.settings

import com.reau.app.aa.AaScreen
import com.reau.app.aa.FocusClearer
import com.reau.app.data.KeystoreBackedPrefsTest
import com.reau.app.service.LiveTuning
import com.reau.app.video.LiveZoom
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * "Trocar o recorte automaticamente" ([REauSettings.autoCrop], 22/12/2026): on by default; off, the rider's one crop ([REauSettings.fixedCrop]) is
 * every screen's. Kept, logged, taken while running, and both crops stay as they were.
 */
class AutoCropSettingsTest {
    private val own = REauSettings(navFit = FitParams(Fit.CROP, 70, 12, 40, 2, -3))

    @Test
    fun `on by default, the navigation chosen for when it is off, and stored`() {
        assertTrue(REauSettings().autoCrop)
        assertEquals(FixedCrop.NAV, REauSettings().fixedCrop)
        val loaded = SettingsStore(KeystoreBackedPrefsTest.FakePrefs()).load()
        assertTrue(loaded.autoCrop)
        assertEquals(FixedCrop.NAV, loaded.fixedCrop)
        assertTrue(REauSettings().sanitized().autoCrop)
        StoredKey.assertKeptUnder("autoCrop", { REauSettings(autoCrop = it) }, { it.autoCrop })
        val prefs = KeystoreBackedPrefsTest.FakePrefs()
        SettingsStore(prefs).save(REauSettings(autoCrop = false, fixedCrop = FixedCrop.APPS))
        assertEquals("APPS", prefs.getString("fixedCrop", null))
        SettingsStore(prefs).load().let {
            assertFalse(it.autoCrop)
            assertEquals(FixedCrop.APPS, it.fixedCrop)
            assertEquals(FixedCrop.APPS, it.sanitized().fixedCrop)
        }
    }

    @Test
    fun `on, each screen has its own mapping as before`() {
        assertNull(own.pinnedScreen)
        for (screen in AaScreen.entries) assertEquals(screen, own.cropScreen(screen))
        assertNotEquals(own.navMapping, own.mapping)
        assertEquals(own.navMapping, own.mappingFor(AaScreen.NAV))
        for (screen in listOf(AaScreen.MENU, AaScreen.APPS, AaScreen.UNKNOWN)) assertEquals(own.mapping, own.mappingFor(screen))
        assertEquals("the choice says nothing with it on", own.mapping, own.copy(fixedCrop = FixedCrop.NAV).mappingFor(AaScreen.APPS))
    }

    @Test
    fun `off, the chosen crop is every screen's, the rest takes the map and both crops are kept`() {
        val nav = own.copy(autoCrop = false)
        val apps = nav.copy(fixedCrop = FixedCrop.APPS)
        for (screen in AaScreen.entries) {
            assertEquals("$screen", own.navMapping, nav.mappingFor(screen))
            assertEquals("$screen", own.mapping, apps.mappingFor(screen))
            assertEquals(AaScreen.NAV, nav.cropScreen(screen))
            assertEquals(AaScreen.APPS, apps.cropScreen(screen))
        }
        // The watch takes the map whatever the tab is: the joystick's zoom goes over the one crop.
        assertEquals(AaScreen.NAV, nav.pinnedScreen)
        assertEquals(AaScreen.NAV, apps.pinnedScreen)
        assertTrue(LiveZoom.appliesTo(apps.pinnedScreen!!))
        assertEquals(own.navFit, apps.navFit)
        assertEquals(own.appsFit, apps.appsFit)
        assertEquals(own, apps.copy(autoCrop = true, fixedCrop = FixedCrop.NAV))
    }

    @Test
    fun `the focus is taken away on the map only, and never with the automatic crop off`() {
        val focus = FocusClearer(idleMs = 1_000)
        focus.inputSent(0)
        val off = own.copy(autoCrop = false)
        for (settings in listOf(off, off.copy(fixedCrop = FixedCrop.APPS))) {
            for (screen in AaScreen.entries) assertFalse(focus.tapDue(10_000, settings.clearsFocusOn(screen)))
        }
        for (screen in AaScreen.entries - AaScreen.NAV) assertFalse("$screen", focus.tapDue(10_000, own.clearsFocusOn(screen)))
        assertTrue("on again, the map: as before", focus.tapDue(10_000, own.clearsFocusOn(AaScreen.NAV)))
        assertTrue(
            "the service asks the settings in use",
            "val onNavigation = { tuned?.clearsFocusOn(com.reau.app.aa.AaScreens.watch.screen.value) == true }" in
                File("src/main/java/com/reau/app/service/LiveSides.kt").readText(),
        )
    }

    @Test
    fun `a switch and another choice are taken by the running projection, and the picture placed again`() {
        val off = own.copy(autoCrop = false)
        val apps = off.copy(fixedCrop = FixedCrop.APPS)
        val both = setOf(LiveTuning.Step.REFIT, LiveTuning.Step.AUTO_CROP)
        assertEquals(both, LiveTuning.steps(own, off))
        assertEquals(both, LiveTuning.steps(off, own))
        assertEquals(both, LiveTuning.steps(off, apps))
        assertEquals("the choice alone, with it on, does nothing", emptySet<LiveTuning.Step>(), LiveTuning.steps(own, own.copy(fixedCrop = FixedCrop.APPS)))
        val same = REauSettings(navFit = REauSettings().appsFit)
        assertEquals("two equal crops: the watch is still told", setOf(LiveTuning.Step.AUTO_CROP), LiveTuning.steps(same, same.copy(autoCrop = false)))
    }

    @Test
    fun `the ride log says both, at the start and at each change`() {
        assertTrue(" autoCrop=true barMap=${com.reau.app.BuildConfig.DEBUG} fixedCrop=NAV " in SettingsInUse.line(REauSettings()) + " ")
        assertTrue(" autoCrop=false barMap=false fixedCrop=APPS " in SettingsInUse.line(REauSettings(autoCrop = false, barMap = false, fixedCrop = FixedCrop.APPS)) + " ")
        assertEquals(listOf("autoCrop: true -> false"), REauSettings().changesTo(REauSettings(autoCrop = false)))
    }

    @Test
    fun `the texts are in the ten languages, and the net is named only behind the (i)`() {
        val names = listOf("auto_crop_title", "auto_crop_on_sub", "auto_crop_off_sub", "auto_crop_off_note", "auto_crop_info", "fit_assistant_pick_nav")
        val folders = listOf("values", "values-pt", "values-es", "values-it", "values-de", "values-fr", "values-hi", "values-th", "values-in", "values-ko")
        for (folder in folders) {
            val xml = File("src/main/res/$folder/strings.xml").readText()
            val texts = names.associateWith { Regex("""<string name="$it">(.*?)</string>""").find(xml)?.groupValues?.get(1).orEmpty() }
            for ((name, text) in texts) assertTrue("$folder $name", text.isNotBlank())
            assertTrue("$folder: the (i) says Spotify is not noticed", "Spotify" in texts.getValue("auto_crop_info"))
            val neural = Regex("neural|neuronal|neurona|néural|neurones|neuronales|neuronal|न्यूरल|ประสาท|saraf|신경망", RegexOption.IGNORE_CASE)
            for (name in names - "auto_crop_info") assertFalse("$folder $name", neural.containsMatchIn(texts.getValue(name)))
        }
        val pt = File("src/main/res/values-pt/strings.xml").readText()
        assertTrue("<string name=\"auto_crop_title\">Trocar o recorte automaticamente</string>" in pt)
        assertTrue("rede neural" in pt.substringAfter("name=\"auto_crop_info\">").substringBefore("</string>"))
    }
}
