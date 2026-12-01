package com.reau.app.settings

import com.reau.app.data.KeystoreBackedPrefsTest
import com.reau.app.stream.VideoLoop
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The three experiments the owner validated on 01/12/2026, after the rides of 28 to 30/11: the keyframe's cap, profile B's own 200 kbps and the video stopped on the dash's analog
 * screen (with the quick keyframe when the focus comes back). They are the app's fixed behaviour in every build: no setting, no row on the settings screen, no text, nothing in the ride
 * log's settings line. What an older version stored for them is not read and does not break the load.
 */
class ValidatedBehaviourTest {
    private val gone = listOf("keyframeCap", "lighterProfileB", "analogStopsVideo")
    private val goneKeys = listOf("keyframe_cap", "lighter_profile_b", "analog_stops_video")

    private fun main(path: String) = File("src/main/java/com/reau/app/$path").readText()

    @Test
    fun `the settings have none of the three, and the ride log's settings line does not say them`() {
        val settings = main("settings/REauSettings.kt")
        for (name in gone) {
            assertFalse("$name is no setting", Regex("""\bval $name\b""").containsMatchIn(settings))
            assertFalse("$name=" in SettingsInUse.line(REauSettings()))
            assertFalse(name in SettingsInUse.LOGGED || name in SettingsInUse.NOT_LOGGED)
        }
    }

    @Test
    fun `the settings screen has no row and the four languages no text for them`() {
        val screen = main("ui/SettingsScreen.kt") + main("ui/SettingsNoDashStop.kt")
        for (row in listOf("KeyframeCapSwitch", "LighterProfileBSwitch", "analogStopsVideoRow", "AnalogStopsVideoSwitch")) assertFalse(row, row in screen)
        assertFalse(File("src/main/java/com/reau/app/ui/SettingsAnalog.kt").exists())
        for (folder in listOf("values", "values-pt", "values-es", "values-hi")) {
            val xml = File("src/main/res/$folder/strings.xml").readText()
            for (key in goneKeys) assertFalse("$folder: $key", "<string name=\"$key" in xml)
        }
    }

    @Test
    fun `every stream is built with the keyframe's cap and with B at 200 kbps, whatever the rider's settings`() {
        for (rider in listOf(REauSettings(), REauSettings(streamBitrateBps = 300_000, fpsCeiling = 4), REauSettings().sanitized(debugBuild = false))) {
            val stream = VideoLoop.Settings().withRider(rider)
            assertTrue(stream.keyframeCap)
            assertEquals(200_000, stream.profileBBps)
        }
    }

    @Test
    fun `what an older version stored for them, off or of another type, is ignored and the load does not break`() {
        val off = KeystoreBackedPrefsTest.FakePrefs().also {
            it.edit().putInt("density", 200).putBoolean("keyframe_cap", false).putBoolean("lighter_profile_b", false).putBoolean("analog_stops_video", false).apply()
        }
        val read = SettingsStore(off).load()
        assertEquals("the other settings are read as ever", 200, read.density)
        assertTrue(VideoLoop.Settings().withRider(read).keyframeCap)
        assertEquals(200_000, VideoLoop.Settings().withRider(read).profileBBps)
        val odd = KeystoreBackedPrefsTest.FakePrefs().also {
            it.edit().putString("keyframe_cap", "no").putInt("lighter_profile_b", 7).putString("analog_stops_video", "x").apply()
        }
        assertEquals(REauSettings().sanitized().density, SettingsStore(odd).load().density)
    }

    @Test
    fun `the next save clears what was stored for them`() {
        val prefs = KeystoreBackedPrefsTest.FakePrefs().also {
            it.edit().putBoolean("keyframe_cap", false).putBoolean("lighter_profile_b", false).putBoolean("analog_stops_video", true).apply()
        }
        val store = SettingsStore(prefs)
        store.save(store.load())
        for (key in goneKeys) assertFalse(key, key in prefs.map)
    }

    @Test
    fun `the analog screen's hold and the quick keyframe ask nothing of the kind of build`() {
        for (path in listOf("service/AnalogHold.kt", "stream/FocusReturnKeyframe.kt")) {
            val source = main(path)
            assertFalse(path, "BuildConfig" in source || "debugBuild" in source)
        }
        val live = main("service/LiveSides.kt")
        assertTrue("private val focusReturn = com.reau.app.stream.FocusReturnKeyframe(\n" in live)
        assertFalse("analogStopsVideo" in live)
    }
}
