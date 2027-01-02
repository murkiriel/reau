package com.reau.app.settings

import com.reau.app.aa.AaApp
import com.reau.app.aa.AaScreen
import com.reau.app.aa.AaScreenWatch
import com.reau.app.aa.SwapMapMusic
import com.reau.app.data.KeystoreBackedPrefsTest
import com.reau.app.ui.advancedRows
import com.reau.app.video.PictureLook
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The crop switched by the picture is the app's own behaviour in every build (the owner's decision of 26/12/2026: the switch "Trocar o recorte
 * automaticamente" is gone, and with it the one crop of when it was off). Whatever was stored for them is never read, and the next save removes it.
 */
class CropIsNativeTest {
    private val own = REauSettings(navFit = FitParams(Fit.CROP, 70, 12, 40, 2, -3))

    @Test
    fun `whoever had it off has it on, whatever crop he had chosen, and the next save removes both keys`() {
        for (debug in listOf(false, true)) {
            val prefs = KeystoreBackedPrefsTest.FakePrefs()
            prefs.edit().putBoolean("autoCrop", false).putString("fixedCrop", "APPS").apply()
            val store = SettingsStore(prefs, debugBuild = debug)
            val loaded = store.load()
            assertEquals("what was stored for them says nothing", SettingsStore(KeystoreBackedPrefsTest.FakePrefs(), debugBuild = debug).load(), loaded)
            store.save(loaded)
            assertFalse(prefs.map.containsKey("autoCrop"))
            assertFalse(prefs.map.containsKey("fixedCrop"))
        }
    }

    @Test
    fun `there is no row, no field, no step and no text of it`() {
        for (debug in listOf(false, true)) {
            assertFalse("auto_crop" in advancedRows(REauSettings(), {}, debugBuild = debug).map { it.tag })
            assertFalse("auto_crop" in Advanced.shown(debug))
        }
        assertFalse(REauSettings::class.java.declaredFields.any { "autocrop" in it.name.lowercase() || "fixedcrop" in it.name.lowercase() })
        assertFalse(com.reau.app.service.LiveTuning.Step.entries.any { it.name == "AUTO_CROP" })
        val line = SettingsInUse.line(REauSettings())
        assertFalse(line, "autoCrop" in line || "fixedCrop" in line)
        for (folder in listOf("values", "values-pt", "values-es", "values-hi", "values-it", "values-th", "values-de", "values-fr", "values-in", "values-ko")) {
            val xml = File("src/main/res/$folder/strings.xml").readText()
            assertFalse(folder, "name=\"auto_crop" in xml || "name=\"fit_assistant_pick_nav\"" in xml)
        }
    }

    @Test
    fun `each screen has its own mapping`() {
        assertNotEquals(own.navMapping, own.mapping)
        assertEquals(own.navMapping, own.mappingFor(AaScreen.NAV))
        for (screen in listOf(AaScreen.MENU, AaScreen.APPS, AaScreen.UNKNOWN)) assertEquals(own.mapping, own.mappingFor(screen))
    }

    @Test
    fun `always cropping to the map uses the map's crop on every screen, at once, and is off as it comes`() {
        assertFalse(REauSettings().mapCropAlways)
        val always = own.copy(mapCropAlways = true)
        for (screen in AaScreen.entries) {
            assertEquals("$screen", own.navMapping, always.mappingFor(screen))
            assertEquals("$screen", AaScreen.NAV, always.cropScreen(screen))
            assertEquals("$screen", screen, own.cropScreen(screen))
        }
        assertEquals(listOf(com.reau.app.service.LiveTuning.Step.REFIT), com.reau.app.service.LiveTuning.steps(own, always).toList())
        // The same crop on both tabs: the picture is still placed again, since the joystick's zoom reaches every screen or leaves them.
        val equal = own.copy(navFit = FitParams(own.fit, own.cropPercent, own.cropX, own.cropY, own.moveX, own.moveY))
        for (screen in AaScreen.entries) assertEquals("$screen", equal.navMapping, equal.mappingFor(screen))
        assertTrue(equal.refitNeeded(equal.copy(mapCropAlways = true)))
        assertTrue(equal.copy(mapCropAlways = true).refitNeeded(equal))
        val prefs = com.reau.app.data.KeystoreBackedPrefsTest.FakePrefs()
        SettingsStore(prefs).save(always)
        assertEquals(true, prefs.map["map_crop_always"])
        assertTrue(SettingsStore(prefs).load().mapCropAlways)
    }

    @Test
    fun `the map and music swap goes by the screen recognised, tap after tap`() {
        val watch = AaScreenWatch {}
        val swap = SwapMapMusic({ watch.screen.value }, { watch.app.value }, {})
        fun see(kind: PictureLook.Kind, from: Long) = (0..6).forEach { watch.look(kind, from + it * 1_000L, AaApp.SPOTIFY) }
        see(PictureLook.Kind.MAP, 1_000)
        assertEquals(SwapMapMusic.Target.MUSIC.keycode, swap.resolve().keycode)
        assertEquals("the screen did not move: the same destination", SwapMapMusic.Target.MUSIC.keycode, swap.resolve().keycode)
        see(PictureLook.Kind.APPS, 20_000)
        assertEquals(SwapMapMusic.Target.MAP.keycode, swap.resolve().keycode)
    }

    @Test
    fun `the focus is taken away on the map only, and the rings are told the crop's screen`() {
        val sides = File("src/main/java/com/reau/app/service/LiveSides.kt").readText()
        assertTrue("val onNavigation = { com.reau.app.aa.AaScreens.watch.screen.value == com.reau.app.aa.AaScreen.NAV }" in sides)
        assertEquals("the start, each screen, the ring's switch and the crop's", 4, sides.split("session.ringFollowsScreen(cropNow())").size - 1)
        assertTrue("if (before.mapCropAlways != settings.mapCropAlways) session.ringFollowsScreen(cropNow())\n" in sides)
        assertEquals(4, sides.split("ringFollowsScreen(").size - 1)
        assertTrue(
            "a ring taken away by the rider does not come back over the menu, with the crop always the map's",
            "if (tuned?.mapCropAlways != true || it == com.reau.app.aa.AaScreen.NAV) session.ringFollowsScreen(cropNow())\n" in sides,
        )
        val unseen = sides.substringAfter("private fun zoomHere(").substringBefore("val screen = cropNow()")
        assertTrue("no zoom is moved unseen", "if (setup.card != null) {" in unseen && "            return false\n        }" in unseen)
    }
}
