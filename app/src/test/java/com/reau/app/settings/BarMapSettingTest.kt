package com.reau.app.settings

import com.reau.app.data.KeystoreBackedPrefsTest
import com.reau.app.service.LiveTuning
import com.reau.app.ui.advancedRows
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** "Reconhecer o mapa pela barra do Android Auto": on by default and shown in every build. */
class BarMapSettingTest {
    private fun prefs(key: String = "barMapOn", stored: Boolean? = null) = KeystoreBackedPrefsTest.FakePrefs().also { p -> stored?.let { p.edit().putBoolean(key, it).apply() } }

    @Test
    fun `starts on in both builds, and both keep the rider's choice`() {
        for (debug in listOf(true, false)) {
            assertTrue(SettingsStore(prefs(), debugBuild = debug).load().barMap)
            assertTrue(REauSettings.defaultsOf(debugBuild = debug).barMap)
            assertFalse(SettingsStore(prefs(stored = false), debugBuild = debug).load().barMap)
            assertTrue(SettingsStore(prefs(stored = true), debugBuild = debug).load().barMap)
            val saved = prefs()
            SettingsStore(saved, debugBuild = debug).save(REauSettings(barMap = false))
            assertEquals(false, saved.map["barMapOn"])
        }
        assertTrue(REauSettings(barMap = true).barMapInUse())
        assertFalse(REauSettings(barMap = false).barMapInUse())
        StoredKey.assertKeptUnder("barMapOn", { REauSettings(barMap = it) }, { it.barMap })
    }

    @Test
    fun `what the old key stored, off by every save of a build where nobody chose, is not read`() {
        for (debug in listOf(true, false)) {
            val old = prefs("bar_map", false)
            val loaded = SettingsStore(old, debugBuild = debug).load()
            assertTrue(loaded.barMap)
            SettingsStore(old, debugBuild = debug).save(loaded)
            assertEquals(true, old.map["barMapOn"])
        }
    }

    @Test
    fun `its row is in every build, right under the crop's, and the ride log says it`() {
        for (debug in listOf(true, false)) assertEquals("bar_map", advancedRows(REauSettings(), {}, debugBuild = debug)[2].tag)
        assertTrue("barMap=true" in SettingsInUse.line(REauSettings()))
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

    // Read from the source: a look of a real picture with the bar is not made in these tests. When the service switches the judge and reads the version is BarWiringTest's (instrumented).
    @Test
    fun `no look of the picture goes around the judge`() {
        val compositor = File("src/main/java/com/reau/app/video/DashCompositor.kt").readText()
        assertTrue("barJudge.look(it, sourceW, sourceH, lookResult)" in compositor)
        assertFalse("no look goes around the judge", "PictureLook.of(" in compositor)
        assertTrue("listener(kind ?: return)" in compositor)
        assertTrue("compositor.barJudge.tell(com.reau.app.aa.AaScreens.watch, " in File("src/main/java/com/reau/app/service/LiveSides.kt").readText())
        assertFalse("the version is not read at a look", "installedVersion" in compositor)
    }
}
