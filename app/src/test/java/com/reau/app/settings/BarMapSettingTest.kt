package com.reau.app.settings

import com.reau.app.data.KeystoreBackedPrefsTest
import com.reau.app.service.LiveTuning
import com.reau.app.ui.advancedRows
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** "Reconhecer o mapa pela barra do Android Auto": the Dev build's, off until switched on; never in a release, whatever a file stored. */
class BarMapSettingTest {
    private fun prefs(stored: Boolean? = null) = KeystoreBackedPrefsTest.FakePrefs().also { p -> stored?.let { p.edit().putBoolean("bar_map", it).apply() } }

    @Test
    fun `starts off, the Dev build keeps the choice and a release keeps it off whatever was stored`() {
        assertFalse(SettingsStore(prefs(), debugBuild = true).load().barMap)
        assertFalse(REauSettings.defaultsOf(debugBuild = true).barMap)
        assertTrue(SettingsStore(prefs(true), debugBuild = true).load().barMap)
        assertFalse(SettingsStore(prefs(), debugBuild = false).load().barMap)
        assertFalse(SettingsStore(prefs(true), debugBuild = false).load().barMap)
        assertFalse(SettingsStore(prefs(false), debugBuild = true).load().barMap)
        assertFalse(REauSettings(barMap = true).barMapInUse(debugBuild = false))
        assertTrue(REauSettings(barMap = true).barMapInUse(debugBuild = true))
        assertFalse(REauSettings(barMap = false).barMapInUse(debugBuild = true))
        val saved = prefs()
        SettingsStore(saved, debugBuild = false).save(REauSettings(barMap = true))
        assertEquals(false, saved.map["bar_map"])
    }

    @Test
    fun `its row is the Dev build's, right under the crop's, and the ride log says it`() {
        assertEquals("bar_map", advancedRows(REauSettings(), {}, debugBuild = true)[2].tag)
        assertFalse("bar_map" in advancedRows(REauSettings(), {}, debugBuild = false).map { it.tag })
        assertTrue("barMap=true" in SettingsInUse.line(REauSettings(barMap = true)))
    }

    @Test
    fun `a running projection takes a change at once, with nothing else redone`() {
        assertEquals(setOf(LiveTuning.Step.BAR_MAP), LiveTuning.steps(REauSettings(barMap = true), REauSettings(barMap = false)))
    }

    @Test
    fun `the crop's readers take the crop, and the joystick's, the music's and the focus clearer's the screen`() {
        val sides = File("src/main/java/com/reau/app/service/LiveSides.kt").readText()
        val watch = "com.reau.app.aa.AaScreens.watch"
        for (crop in listOf("settings.mappingFor($watch.crop.value)", "ShownFit(liveZoom, { $watch.crop.value }", "$watch.crop.drop(1)")) {
            assertTrue(crop, crop in sides)
        }
        assertEquals(2, sides.split("session.ringFollowsScreen($watch.crop.value)").size - 1)
        assertTrue("val screen = $watch.crop.value\n        if (com.reau.app.video.LiveZoom" in sides)
        for (net in listOf("screen = { $watch.screen.value }", "clearsFocusOn($watch.screen.value)", "LightScreen.wanted($watch.screen.value)")) {
            assertTrue(net, net in sides)
        }
    }

    @Test
    fun `the service switches the judge with both keys, at the start and on a change`() {
        val sides = File("src/main/java/com/reau/app/service/LiveSides.kt").readText()
        assertTrue("compositor.barJudge.on = settings.autoCrop && settings.barMapInUse()" in sides)
        assertTrue("if (LiveTuning.Step.BAR_MAP in steps) followBarMap(settings)" in sides)
        assertTrue(sides.substringAfter("private fun followAutoCrop(").substringBefore("\n    }\n").contains("followBarMap(settings)"))
        val compositor = File("src/main/java/com/reau/app/video/DashCompositor.kt").readText()
        assertTrue("barJudge.judge(pixels, it, PictureLook.bestKind(lookResult), sourceW, sourceH)" in compositor)
        assertTrue("listener(kind ?: return)" in compositor)
        assertTrue("compositor.barJudge.tell(com.reau.app.aa.AaScreens.watch, " in sides)
        assertTrue("if (!compositor.barJudge.on) com.reau.app.aa.AaScreens.watch.barOff()" in sides)
    }
}
