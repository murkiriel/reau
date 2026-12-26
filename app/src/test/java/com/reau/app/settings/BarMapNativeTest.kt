package com.reau.app.settings

import com.reau.app.data.KeystoreBackedPrefsTest
import com.reau.app.ui.advancedRows
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The map recognised by Android Auto's side bar is the app's own behaviour in every build (the owner's decision of 26/12/2026: the switch
 * "Reconhecer o mapa pela barra do Android Auto" is gone). Whatever was stored for it is never read, and the next save removes it. It still acts only
 * with Android Auto 18.3 or newer ([com.reau.app.video.BarChoiceTest]).
 */
class BarMapNativeTest {
    private val keys = listOf("barMapOn", "bar_map")

    @Test
    fun `whoever had it off has it on, and the next save removes both names`() {
        for (debug in listOf(false, true)) {
            val prefs = KeystoreBackedPrefsTest.FakePrefs()
            keys.forEach { prefs.edit().putBoolean(it, false).apply() }
            val store = SettingsStore(prefs, debugBuild = debug)
            val loaded = store.load()
            assertEquals("what was stored for it says nothing", SettingsStore(KeystoreBackedPrefsTest.FakePrefs(), debugBuild = debug).load(), loaded)
            store.save(loaded)
            for (key in keys) assertFalse(key, prefs.map.containsKey(key))
        }
    }

    @Test
    fun `there is no row, no field, no step and no text of it`() {
        for (debug in listOf(false, true)) {
            assertFalse("bar_map" in advancedRows(REauSettings(), {}, debugBuild = debug).map { it.tag })
            assertFalse("bar_map" in Advanced.shown(debug))
        }
        assertFalse(REauSettings::class.java.declaredFields.any { "barmap" in it.name.lowercase() })
        assertFalse(com.reau.app.service.LiveTuning.Step.entries.any { it.name == "BAR_MAP" })
        assertFalse("barMap" in SettingsInUse.line(REauSettings()))
        for (folder in listOf("values", "values-pt", "values-es", "values-hi", "values-it", "values-th", "values-de", "values-fr", "values-in", "values-ko")) {
            assertFalse(folder, "name=\"bar_map" in File("src/main/res/$folder/strings.xml").readText())
        }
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
        for (net in listOf("screen = { $watch.screen.value }", "clearsFocusOn($watch.screen.value)", "LightScreen.wanted($watch.lastKnown)")) {
            assertTrue(net, net in sides)
        }
    }

    // The two tests below read the source: they are the net of the CI, which runs no emulator. The behaviour of the wiring is proven by BarWiringTest (instrumented);
    // what the calls do is BarChoiceTest's.
    @Test
    fun `the service switches the judge, at the start and on a change of the automatic crop`() {
        val sides = File("src/main/java/com/reau/app/service/LiveSides.kt").readText()
        assertTrue("judge = { compositor.barJudge.on = it }," in sides)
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
