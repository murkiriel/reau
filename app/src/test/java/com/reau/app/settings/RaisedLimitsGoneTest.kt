package com.reau.app.settings

import com.reau.app.data.KeystoreBackedPrefsTest
import com.reau.app.stream.VideoLoop
import com.reau.app.ui.advancedRows
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * "Aumentar os limites do painel" is gone in every build (the owner's decision of 26/12/2026: it was a mistake). Whatever an older build stored for it is never read, and the next save removes it, so
 * whoever had it on gets the normal profiles of the video pace. The raised limits stay for a moving wallpaper alone (MovingWallpaperIsWiredTest).
 */
class RaisedLimitsGoneTest {
    private val key = "raised_dash_limits"

    @Test
    fun `whoever had it on gets the normal profiles of each pace, and the next save removes the key`() {
        for (debug in listOf(false, true)) {
            for (pace in VideoPace.entries) {
                val prefs = KeystoreBackedPrefsTest.FakePrefs()
                prefs.edit().putBoolean(key, true).putString("video_pace_mode", pace.name).apply()
                val store = SettingsStore(prefs, debugBuild = debug)
                val loaded = store.load()
                val without = KeystoreBackedPrefsTest.FakePrefs().also { it.edit().putString("video_pace_mode", pace.name).apply() }
                assertEquals("what was stored for it says nothing", SettingsStore(without, debugBuild = debug).load(), loaded)
                val s = VideoLoop.Settings().withRider(loaded)
                assertEquals(listOf(pace.fullFps, pace.reducedFps), listOf(s.ceilingFps, s.profileBFps))
                assertEquals(listOf(512_000, 256_000), listOf(s.bitrateBps, s.profileBBps))
                assertFalse(s.movingWallpaper)
                assertEquals("the big frames follow their own switch", loaded.containBigFrames, s.containBigFrames)
                store.save(loaded)
                assertFalse(prefs.map.containsKey(key))
                store.save(REauSettings())
                assertFalse("written again", prefs.map.containsKey(key))
            }
        }
    }

    @Test
    fun `there is no row, no field and no text of it, in the release or in the Dev build`() {
        for (debug in listOf(false, true)) {
            assertFalse(key in advancedRows(REauSettings(), {}, debugBuild = debug).map { it.tag })
            assertFalse(key in Advanced.shown(debug))
        }
        assertFalse(REauSettings::class.java.declaredFields.any { "raised" in it.name.lowercase() })
        assertFalse(REauSettings::class.java.declaredMethods.any { "raised" in it.name.lowercase() })
        assertFalse(VideoLoop.Settings::class.java.declaredFields.any { "raised" in it.name.lowercase() })
        assertFalse("raised" in SettingsInUse.line(REauSettings()).lowercase())
        for (folder in listOf("values", "values-pt", "values-es", "values-hi", "values-it", "values-th", "values-de", "values-fr", "values-in", "values-ko")) {
            assertFalse(folder, "name=\"raised_limits" in File("src/main/res/$folder/strings.xml").readText())
        }
    }

    @Test
    fun `the video pace and Contain big frames are free rows`() {
        fun ui(name: String) = File("src/main/java/com/reau/app/ui/$name").readText()
        assertFalse("enabled = " in ui("SettingsVideoPace.kt"))
        assertFalse("locked" in ui("SettingsNoDashStop.kt"))
        assertTrue("enabled = mode != ExperimentalMode.DASH_ONLY,\n" in ui("SettingsDebug.kt"))
    }
}
