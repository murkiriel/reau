package com.reau.app.settings

import com.reau.app.data.KeystoreBackedPrefsTest
import com.reau.app.service.LiveTuning
import com.reau.app.stream.VideoLoop
import com.reau.app.ui.advancedRows
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * "Conter quadros grandes" (R01, the owner's decision of 11/12/2026): in the group "Avançado" of every build since 18/12/2026, the rider's choice, on by default in the Dev build and off in a release. On, the opening of a stream starts small, a frame over the ceiling dips the bitrate and
 * leaves its packets further apart ([com.reau.app.dash.video.BigFrames]); off, a stream is exactly as it was. It is read when a stream starts, so it counts from the next stream (no "now" chip). What the
 * contained frames do is [com.reau.app.dash.video.BigFramesTest], [com.reau.app.dash.video.KeyframeCapOversizeTest] and [com.reau.app.stream.RtpOutputBigFramesTest]'s.
 */
class ContainBigFramesSettingTest {
    private val on = REauSettings(containBigFrames = true)
    private val off = REauSettings(containBigFrames = false)

    @Test
    fun `it starts as the build says - on in the Dev build, off in a release - in the class and in the store, and the plain stream builds nothing of it`() {
        assertEquals(com.reau.app.BuildConfig.DEBUG, REauSettings().containBigFrames)
        assertEquals(com.reau.app.BuildConfig.DEBUG, SettingsStore(KeystoreBackedPrefsTest.FakePrefs()).load().containBigFrames)
        assertEquals(com.reau.app.BuildConfig.DEBUG, REauSettings().containBigFramesInUse())
        assertTrue(Advanced.onByDefault(debugBuild = true))
        assertFalse(Advanced.onByDefault(debugBuild = false))
        assertTrue(File("src/main/java/com/reau/app/settings/REauSettings.kt").readText().contains("val containBigFrames: Boolean = Advanced.onByDefault(),"))
        assertTrue("the plain stream builds nothing of it", !VideoLoop.Settings().containBigFrames)
    }

    @Test
    fun `every build uses the rider's choice, and off a release is as it was`() {
        assertTrue(on.containBigFramesInUse())
        assertFalse(off.containBigFramesInUse())
        for (debug in listOf(true, false)) {
            assertTrue("the rider's on is kept in a release too (build $debug)", on.sanitized(debugBuild = debug).containBigFrames)
            assertFalse(off.sanitized(debugBuild = debug).containBigFrames)
        }
        val stored = KeystoreBackedPrefsTest.FakePrefs()
        SettingsStore(stored).save(on.sanitized(debugBuild = false))
        assertEquals("a release stores the rider's choice", true, stored.map["contain_big_frames"])
        assertTrue(SettingsStore(stored).load().containBigFramesInUse())
        val release = KeystoreBackedPrefsTest.FakePrefs()
        SettingsStore(release).save(off.sanitized(debugBuild = false))
        assertEquals(false, release.map["contain_big_frames"])
        assertTrue(
            "the only source of the in-use answer is the switch",
            File("src/main/java/com/reau/app/settings/REauSettings.kt").readText().contains("fun containBigFramesInUse(): Boolean = containBigFrames"),
        )
    }

    @Test
    fun `the switch reaches the stream's settings through the build's answer and nowhere else`() {
        assertTrue("withRider reads the answer of the build", "containBigFrames = rider.containBigFramesInUse()" in File("src/main/java/com/reau/app/stream/VideoLoop.kt").readText())
        assertEquals("with the switch on, in every build", true, VideoLoop.Settings().withRider(on).containBigFrames)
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
        assertEquals("a file with no key (an install from before it) reads the build's default: on in the Dev build, off in a release", com.reau.app.BuildConfig.DEBUG, SettingsStore(older).load().containBigFrames)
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
        assertEquals(8 + Advanced.TRIALS.size, advancedRows(REauSettings(), {}, debugBuild = true).size)
        assertTrue("contain_big_frames" in advancedRows(REauSettings(), {}, debugBuild = false).map { it.tag })
        val sources = File("src/main/java/com/reau/app/ui/AdvancedSection.kt").readText()
        assertTrue(sources, "ModeRow(Advanced.CONTAIN_BIG_FRAMES, Serves.DASH) { ContainBigFrames(s, change, mode(Serves.DASH)) }" in sources)
        val row = File("src/main/java/com/reau/app/ui/SettingsNoDashStop.kt").readText().substringAfter("internal fun ContainBigFrames(").substringBefore("\n}\n")
        assertTrue(row, "R.string.contain_big_frames_title, R.string.contain_big_frames_sub, R.string.contain_big_frames, s.containBigFrames, \"contain_big_frames\"" in row)
        assertFalse("it counts from the next stream: no chip", "now = true" in row)
        assertTrue(row, "change(s.copy(containBigFrames = it))" in row)
        val titles = mapOf(
            "values" to "Contain big frames (experimental)", "values-pt" to "Conter quadros grandes (experimental)", "values-es" to "Contener cuadros grandes (experimental)",
        )
        for (folder in listOf("values", "values-pt", "values-es", "values-hi", "values-it", "values-th", "values-de", "values-fr", "values-in", "values-ko")) {
            val xml = File("src/main/res/$folder/strings.xml").readText()
            for (name in listOf("contain_big_frames_title", "contain_big_frames_sub", "contain_big_frames")) {
                assertTrue("$folder/$name", Regex("""<string name="$name">[^<]+</string>""").containsMatchIn(xml))
            }
            titles[folder]?.let { assertTrue(folder, "<string name=\"contain_big_frames_title\">$it</string>" in xml) }
        }
    }

    @Test
    fun `with the dash's limits in force the row is locked and says why, the choice kept - free without them, and never locked where they are not offered`() {
        val row = File("src/main/java/com/reau/app/ui/SettingsNoDashStop.kt").readText().substringAfter("internal fun ContainBigFrames(").substringBefore("\n}\n")
        assertTrue("locked by the limits in force, not by the stored switch", "mode = mode, locked = s.raisedLimitsInUse()," in row)
        assertTrue("the switch still shows and writes the rider's own choice", "s.containBigFrames, \"contain_big_frames\"" in row && "change(s.copy(containBigFrames = it))" in row)
        val switch = File("src/main/java/com/reau/app/ui/SettingsDebug.kt").readText().substringAfter("internal fun SettingSwitch(").substringBefore("\n}\n")
        assertTrue(switch, "ExperimentalMode.PLAIN -> stringResource(if (locked) R.string.raised_limits_locks else sub)" in switch)
        assertTrue(switch, "enabled = mode != ExperimentalMode.DASH_ONLY && !locked," in switch)
        assertTrue("the switch's position is the value handed in, locked or not", "stringResource(title), checked, onChange, tag," in switch)
        for (kept in listOf(false, true)) {
            val raised = REauSettings(containBigFrames = kept, raisedLimits = true)
            assertTrue("locked with the limits in force", raised.raisedLimitsInUse(debugBuild = true))
            assertEquals("the stored choice is not touched", kept, raised.sanitized(debugBuild = true).containBigFrames)
            assertTrue("and the stream is contained either way", VideoLoop.Settings().withRider(raised).containBigFrames)
            assertFalse("free without them", REauSettings(containBigFrames = kept).raisedLimitsInUse(debugBuild = true))
            assertFalse("never locked where they are not offered, whatever is stored", raised.raisedLimitsInUse(debugBuild = false))
            assertFalse(raised.sanitized(debugBuild = false).raisedLimitsInUse(debugBuild = false))
        }
    }

    @Test
    fun `the (i) says what it does, that it counts from the next stream and that off is as always (no default is named, it differs by build), with no maker's name`() {
        val said = mapOf(
            "values" to listOf("30 kB", "16 kB", "no frame is dropped", "next stream", "off is as always"),
            "values-pt" to listOf("30 kB", "16 kB", "nenhum quadro é descartado", "próximo fluxo", "desligado é como sempre"),
            "values-es" to listOf("30 kB", "16 kB", "ningún cuadro se descarta", "próximo flujo", "desactivada es como siempre"),
        )
        for ((folder, phrases) in said) {
            val xml = File("src/main/res/$folder/strings.xml").readText()
            val long = Regex("""<string name="contain_big_frames">(.*?)</string>""").find(xml)!!.groupValues[1]
            for (phrase in phrases) assertTrue("$folder: $phrase in $long", phrase in long)
            assertFalse(folder, long.contains("official", ignoreCase = true) || long.contains("oficial", ignoreCase = true) || long.contains("firmware", ignoreCase = true))
        }
    }
}
