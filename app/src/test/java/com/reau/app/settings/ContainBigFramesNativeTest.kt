package com.reau.app.settings

import com.reau.app.data.KeystoreBackedPrefsTest
import com.reau.app.stream.VideoLoop
import com.reau.app.ui.advancedRows
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/**
 * The containment of big frames is the app's own behaviour in every build (the owner's decision of 26/12/2026: the switch "Conter quadros grandes" is gone). Whatever was stored for it is never
 * read, and the next save removes it. What the containment does is [com.reau.app.dash.video.BigFramesTest], [com.reau.app.dash.video.ContainBigFramesIsWiredTest] and
 * [com.reau.app.stream.RtpOutputBigFramesTest]'s.
 */
class ContainBigFramesNativeTest {
    @Test
    fun `whoever had it off has the containment, and the next save removes the key, in a release too`() {
        for (debug in listOf(false, true)) {
            for (stored in listOf(false, true)) {
                val prefs = KeystoreBackedPrefsTest.FakePrefs()
                prefs.edit().putBoolean("contain_big_frames", stored).apply()
                val store = SettingsStore(prefs, debugBuild = debug)
                val loaded = store.load()
                assertEquals("what was stored for it says nothing", SettingsStore(KeystoreBackedPrefsTest.FakePrefs(), debugBuild = debug).load(), loaded)
                store.save(loaded)
                assertFalse("the key is removed", prefs.map.containsKey("contain_big_frames"))
            }
        }
    }

    @Test
    fun `there is no row, no field, no text and no word of it in the ride log's settings line`() {
        for (debug in listOf(false, true)) {
            assertFalse("contain_big_frames" in advancedRows(REauSettings(), {}, debugBuild = debug).map { it.tag })
            assertFalse("contain_big_frames" in Advanced.shown(debug))
        }
        assertFalse(REauSettings::class.java.declaredFields.any { "containbig" in it.name.lowercase() })
        assertFalse(VideoLoop.Settings::class.java.declaredFields.any { "contain" in it.name.lowercase() })
        assertFalse(SettingsInUse.line(REauSettings()).contains("containBigFrames"))
        for (folder in listOf("values", "values-pt", "values-es", "values-hi", "values-it", "values-th", "values-de", "values-fr", "values-in", "values-ko")) {
            assertFalse(folder, "name=\"contain_big_frames" in File("src/main/res/$folder/strings.xml").readText())
        }
    }

    @Test
    fun `a release build's stream is the Dev build's in everything the containment touches`() {
        val release = VideoLoop.Settings().withRider(REauSettings.defaultsOf(debugBuild = false).sanitized(debugBuild = false))
        val dev = VideoLoop.Settings().withRider(REauSettings.defaultsOf(debugBuild = true).sanitized(debugBuild = true))
        assertEquals(dev.keyframeCap, release.keyframeCap)
        assertEquals(true, release.keyframeCap)
    }
}
