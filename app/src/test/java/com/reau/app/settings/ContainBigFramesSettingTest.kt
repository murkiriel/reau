package com.reau.app.settings

import com.reau.app.data.KeystoreBackedPrefsTest
import com.reau.app.service.LiveTuning
import com.reau.app.stream.VideoLoop
import com.reau.app.ui.experimentalRows
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * "Conter quadros grandes" (R01, the owner's decision of 11/12/2026): an experiment of the test build only, on by default. On, the opening of a stream starts small, a frame over the ceiling dips the bitrate and
 * leaves its packets further apart ([com.reau.app.dash.video.BigFrames]); a release never does, and never has the row. It is read when a stream starts, so it counts from the next stream (no "now" chip). What the
 * contained frames do is [com.reau.app.dash.video.BigFramesTest], [com.reau.app.dash.video.KeyframeCapOversizeTest] and [com.reau.app.stream.RtpOutputBigFramesTest]'s.
 */
class ContainBigFramesSettingTest {
    private val on = REauSettings(containBigFrames = true)
    private val off = REauSettings(containBigFrames = false)

    @Test
    fun `on by default, in the class, in the store and in a test build's answer`() {
        assertTrue(REauSettings().containBigFrames)
        assertTrue(SettingsStore(KeystoreBackedPrefsTest.FakePrefs()).load().containBigFrames)
        assertTrue(REauSettings().containBigFramesInUse(debugBuild = true))
        assertTrue("the plain stream of a test builds nothing of it", !VideoLoop.Settings().containBigFrames)
    }

    @Test
    fun `a debug build uses the rider's choice and a release never does`() {
        assertTrue(on.containBigFramesInUse(debugBuild = true))
        assertFalse(off.containBigFramesInUse(debugBuild = true))
        assertFalse("a release is as it was, whatever is stored", on.containBigFramesInUse(debugBuild = false))
        assertTrue(on.sanitized(debugBuild = true).containBigFrames)
        assertFalse(off.sanitized(debugBuild = true).containBigFrames)
        assertFalse("a release reads it off", on.sanitized(debugBuild = false).containBigFrames)
        val stored = KeystoreBackedPrefsTest.FakePrefs()
        SettingsStore(stored).save(on)
        assertFalse("and does not use what a test build stored", SettingsStore(stored).load().containBigFramesInUse(debugBuild = false))
        val release = KeystoreBackedPrefsTest.FakePrefs()
        SettingsStore(release).save(on.sanitized(debugBuild = false))
        assertEquals("a release stores it off", false, release.map["contain_big_frames"])
        assertTrue(
            "the only source of the in-use answer is the build and the switch",
            File("src/main/java/com/reau/app/settings/REauSettings.kt").readText()
                .contains("fun containBigFramesInUse(debugBuild: Boolean = com.reau.app.BuildConfig.DEBUG): Boolean = debugBuild && containBigFrames"),
        )
    }

    @Test
    fun `the switch reaches the stream's settings through the build's answer and nowhere else`() {
        assertTrue("withRider reads the answer of the build", "containBigFrames = rider.containBigFramesInUse()" in File("src/main/java/com/reau/app/stream/VideoLoop.kt").readText())
        assertEquals("a test build with the switch on", com.reau.app.BuildConfig.DEBUG, VideoLoop.Settings().withRider(on).containBigFrames)
        assertEquals("and off", false, VideoLoop.Settings().withRider(off).containBigFrames)
        assertEquals("nothing else of the stream changes with it", VideoLoop.Settings().withRider(off), VideoLoop.Settings().withRider(on).copy(containBigFrames = false))
    }

    @Test
    fun `the choice is stored under its own key, read back, and kept by a later save`() {
        val prefs = KeystoreBackedPrefsTest.FakePrefs()
        SettingsStore(prefs).save(off)
        assertEquals(false, prefs.map["contain_big_frames"])
        assertFalse(SettingsStore(prefs).load().containBigFrames)
        SettingsStore(prefs).save(SettingsStore(prefs).load().copy(density = 200))
        assertFalse("a later save keeps the off", SettingsStore(prefs).load().containBigFrames)
        SettingsStore(prefs).save(on)
        assertEquals(true, prefs.map["contain_big_frames"])
        assertTrue(SettingsStore(prefs).load().containBigFrames)
        val older = KeystoreBackedPrefsTest.FakePrefs()
        SettingsStore(older).save(REauSettings())
        older.map.remove("contain_big_frames")
        assertTrue("a file with no key (an install from before it) reads the default, on", SettingsStore(older).load().containBigFrames)
    }

    @Test
    fun `the ride log says it, in the settings line and in a change`() {
        assertTrue("containBigFrames=false" in SettingsInUse.line(off))
        assertEquals(listOf("containBigFrames: true -> false"), on.changesTo(off))
        assertTrue("containBigFrames" in SettingsInUse.LOGGED)
        assertTrue("containBigFrames=${com.reau.app.BuildConfig.DEBUG}" in SettingsInUse.line(on))
    }

    @Test
    fun `a change of the switch asks for no live step, it counts from the next stream`() {
        assertTrue(LiveTuning.steps(on, off).isEmpty())
        assertTrue(LiveTuning.steps(off, on).isEmpty())
    }

    @Test
    fun `the row is in the section of the test build and not in a release's, with no chip, in four languages`() {
        assertEquals(5, experimentalRows(REauSettings(), {}, debugBuild = true).size)
        assertEquals(0, experimentalRows(REauSettings(), {}, debugBuild = false).size)
        val sources = File("src/main/java/com/reau/app/ui/ExperimentalSection.kt").readText()
        assertTrue(sources, "ModeRow(\"contain_big_frames\", Serves.DASH) { ContainBigFrames(s, change, mode(Serves.DASH)) }" in sources)
        val row = File("src/main/java/com/reau/app/ui/SettingsNoDashStop.kt").readText().substringAfter("internal fun ContainBigFrames(").substringBefore("\n}\n")
        assertTrue(row, "R.string.contain_big_frames_title, R.string.contain_big_frames_sub, R.string.contain_big_frames, s.containBigFrames, \"contain_big_frames\"" in row)
        assertFalse("it counts from the next stream: no chip", "now = true" in row)
        assertTrue(row, "change(s.copy(containBigFrames = it))" in row)
        val titles = mapOf(
            "values" to "Contain big frames (experimental)", "values-pt" to "Conter quadros grandes (experimental)", "values-es" to "Contener cuadros grandes (experimental)",
        )
        for (folder in listOf("values", "values-pt", "values-es", "values-hi", "values-it", "values-th", "values-de", "values-fr", "values-in")) {
            val xml = File("src/main/res/$folder/strings.xml").readText()
            for (name in listOf("contain_big_frames_title", "contain_big_frames_sub", "contain_big_frames")) {
                assertTrue("$folder/$name", Regex("""<string name="$name">[^<]+</string>""").containsMatchIn(xml))
            }
            titles[folder]?.let { assertTrue(folder, "<string name=\"contain_big_frames_title\">$it</string>" in xml) }
        }
    }

    @Test
    fun `the (i) says what it does, that it counts from the next stream and that on is the default, with no maker's name`() {
        val said = mapOf(
            "values" to listOf("30 kB", "50 kB", "no frame is dropped", "next stream", "on is the default"),
            "values-pt" to listOf("30 kB", "50 kB", "nenhum quadro é descartado", "próximo fluxo", "ligado é o padrão"),
            "values-es" to listOf("30 kB", "50 kB", "ningún cuadro se descarta", "próximo flujo", "activada es lo predeterminado"),
        )
        for ((folder, phrases) in said) {
            val xml = File("src/main/res/$folder/strings.xml").readText()
            val long = Regex("""<string name="contain_big_frames">(.*?)</string>""").find(xml)!!.groupValues[1]
            for (phrase in phrases) assertTrue("$folder: $phrase in $long", phrase in long)
            assertFalse(folder, long.contains("official", ignoreCase = true) || long.contains("oficial", ignoreCase = true) || long.contains("firmware", ignoreCase = true))
        }
    }
}
