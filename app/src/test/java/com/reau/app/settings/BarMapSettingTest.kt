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

    // The two tests below read the source: they are the net of the CI, which runs no emulator. The behaviour of the wiring is proven by BarWiringTest (instrumented);
    // what the calls do is BarChoiceTest's.
    @Test
    fun `the service switches the judge with both keys, at the start and on a change`() {
        val sides = File("src/main/java/com/reau/app/service/LiveSides.kt").readText()
        assertTrue("judge = { compositor.barJudge.on = it }," in sides)
        assertTrue("if (LiveTuning.Step.BAR_MAP in steps) followBarMap(say = true)" in sides)
        assertTrue(sides.substringAfter("private fun followAutoCrop(").substringBefore("\n    }\n").contains("followBarMap()"))
        val compositor = File("src/main/java/com/reau/app/video/DashCompositor.kt").readText()
        assertTrue("barJudge.look(it, sourceW, sourceH, lookResult)" in compositor)
        assertFalse("no look goes around the judge", "PictureLook.of(" in compositor)
        assertTrue("listener(kind ?: return)" in compositor)
        assertTrue("compositor.barJudge.tell(com.reau.app.aa.AaScreens.watch, " in sides)
        assertTrue("barOff = { com.reau.app.aa.AaScreens.watch.barOff() }," in sides)
    }

    @Test
    fun `the version is read before a projection's first look and at each Android Auto session, never at a look`() {
        val sides = File("src/main/java/com/reau/app/service/LiveSides.kt").readText()
        val start = sides.substringAfter("override fun startAndroidAuto() {").substringBefore("\n    }\n")
        val read = start.indexOf("barChoice.read()\n        followBarMap()")
        assertTrue(start, read >= 0 && read < start.indexOf("compositor.awaitNewPicture()"))
        assertTrue(Regex("""if \(state == AaLinkState\.ACTIVE\) \{\s+live\.applyPendingFit\(\)\s+barSession\(\)""").containsMatchIn(sides))
        val session = sides.substringAfter("private fun barSession() {").substringBefore("\n    }\n")
        assertTrue(session, Regex("""barChoice\.read\(\)\s+followBarMap\(say = true\)""").containsMatchIn(session))
        assertTrue("the settings are read by the follower, in its turn", "settings = { tuned }," in sides)
        assertEquals("read at those two places only", 2, sides.split("barChoice.read()").size - 1)
        assertTrue("say = { line: String -> RideDiagnostics.log(\"aa-screen\", line) }.takeIf { say }," in sides)
        assertFalse("installedVersion" in File("src/main/java/com/reau/app/video/DashCompositor.kt").readText())
    }
}
