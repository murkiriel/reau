package com.reau.app.settings

import com.reau.app.data.KeystoreBackedPrefsTest
import com.reau.app.service.LiveTuning
import com.reau.app.ui.analogStopsVideoRow
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The switch of the video that stops with the dash's analog screen ([REauSettings.analogStopsVideo], the owner's decision of 29/11/2026): a debug build's tool, on by default there; a release has
 * no row, does not act on whatever is stored, and stores false. Kept on its own key, in the ride log's settings line, counted at once (no stream to restart).
 */
class AnalogStopsVideoSettingTest {
    private val on = REauSettings(analogStopsVideo = true)
    private val off = REauSettings(analogStopsVideo = false)

    @Test
    fun `it is on in the build the tests run, a debug one, and off where the build is a release`() {
        assertEquals(com.reau.app.BuildConfig.DEBUG, REauSettings().analogStopsVideo)
        assertTrue("the field's default follows the build", File("src/main/java/com/reau/app/settings/REauSettings.kt").readText().contains("val analogStopsVideo: Boolean = com.reau.app.BuildConfig.DEBUG"))
    }

    @Test
    fun `in force only in a debug build, whatever is stored`() {
        assertTrue(on.analogStopsVideoInUse(debugBuild = true))
        assertFalse(off.analogStopsVideoInUse(debugBuild = true))
        assertFalse("a release does not act on it", on.analogStopsVideoInUse(debugBuild = false))
        assertFalse(off.analogStopsVideoInUse(debugBuild = false))
    }

    @Test
    fun `a release sanitizes it to false, a debug build keeps the choice`() {
        assertFalse(on.sanitized(debugBuild = false).analogStopsVideo)
        assertTrue(on.sanitized(debugBuild = true).analogStopsVideo)
        assertFalse(off.sanitized(debugBuild = true).analogStopsVideo)
    }

    @Test
    fun `it is stored under its own key and read back, both ways, and a phone that never stored it reads the build's default`() {
        val prefs = KeystoreBackedPrefsTest.FakePrefs()
        SettingsStore(prefs).save(off)
        assertEquals(false, prefs.map["analog_stops_video"])
        assertFalse(SettingsStore(prefs).load().analogStopsVideo)
        SettingsStore(prefs).save(on)
        assertEquals(true, prefs.map["analog_stops_video"])
        assertTrue(SettingsStore(prefs).load().analogStopsVideo)
        val older = KeystoreBackedPrefsTest.FakePrefs().also { it.edit().putInt("density", 200).apply() }
        assertEquals(REauSettings().analogStopsVideo, SettingsStore(older).load().analogStopsVideo)
    }

    @Test
    fun `the ride log's settings line says it, and a change of it is told and restarts nothing`() {
        assertTrue("analogStopsVideo=true" in SettingsInUse.line(on))
        assertTrue("analogStopsVideo=false" in SettingsInUse.line(off))
        assertEquals(listOf("analogStopsVideo: true -> false"), on.changesTo(off))
        assertEquals(emptySet<LiveTuning.Step>(), LiveTuning.steps(on, off))
    }

    @Test
    fun `the row is in the settings of a debug build and not in a release`() {
        assertNotNull(analogStopsVideoRow(on, {}, debugBuild = true))
        assertNull(analogStopsVideoRow(on, {}, debugBuild = false))
        val screen = File("src/main/java/com/reau/app/ui/SettingsScreen.kt").readText()
        assertTrue("the list asks the row, which asks the build", "        analogStopsVideoRow(s, change),\n" in screen)
        assertFalse("and puts no row of its own", "AnalogStopsVideoSwitch(s, change) }" in screen)
    }

    @Test
    fun `the strings are in the four languages`() {
        for (dir in listOf("values", "values-pt", "values-es", "values-hi")) {
            val xml = File("src/main/res/$dir/strings.xml").readText()
            for (key in listOf("analog_stops_video_title", "analog_stops_video_sub", "analog_stops_video")) {
                assertTrue("$dir lacks $key", "<string name=\"$key\">" in xml)
            }
        }
        assertTrue("the Hindi file is marked as without review of a native speaker", File("src/main/res/values-hi/strings.xml").readText().contains("sem revisão de falante nativo"))
    }
}
