package com.reau.app.stream

import com.reau.app.data.KeystoreBackedPrefsTest
import com.reau.app.settings.Advanced
import com.reau.app.settings.REauSettings
import com.reau.app.settings.SettingsInUse
import com.reau.app.settings.SettingsStore
import com.reau.app.ui.advancedRows
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A stalled video output is only noted, in every build (the owner's request of 26/12/2026: the switch "Reagir à saída de vídeo parada" of 15/12/2026 is gone, and the reaction with it). That a real session stays up through such a
 * stall is [com.reau.app.dash.DashSessionStaleLinkTest]'s; what the watch writes is [OutputWatchTest]'s.
 */
class OutputStallIsOnlyNotedTest {
    private val main = File("src/main/java/com/reau/app")
    private fun code(text: String): String = text.replace(Regex("/\\*.*?\\*/", RegexOption.DOT_MATCHES_ALL), "").replace(Regex("(?m)(^|\\s)//.*$"), "")

    @Test
    fun `a long stall with the dash alive is one line however long it lasts, and one more when the output comes back`() {
        var now = 10_000L
        val lines = mutableListOf<String>()
        val ended = mutableListOf<Long>()
        val watch = OutputWatch(clockMs = { now }, panelHeardAgoMs = { 100L }, stacks = { "stacks" }, write = { lines += it }, stalledEnded = { ended += it })
        watch.drawn()
        watch.emitStarted()
        watch.emitEnded()
        watch.emitStarted()
        // Two minutes inside one send, the compositor drawing and the dash alive.
        while (now < 130_000L) {
            now += 500
            watch.drawn()
            watch.tick()
        }
        assertEquals(lines.toString(), 1, lines.size)
        assertTrue(lines.single(), lines.single().startsWith("W: output stalled"))
        watch.emitEnded()
        watch.tick()
        assertEquals(lines.toString(), 2, lines.size)
        assertEquals("output resumed after 120.0 s", lines.last())
        assertEquals(listOf(120_000L), ended)
    }

    @Test
    fun `the loop gives the watch nothing to act with, and the dash it talks to has no way to be told of a stall`() {
        val loop = code(File(main, "stream/VideoLoop.kt").readText())
        val newWatch = loop.substringAfter("private fun newWatch() = OutputWatch(").substringBefore("private fun startThreads")
        assertEquals(
            "clockMs = MonotonicClock::nowMs, panelHeardAgoMs = ::panelHeardAgoMs, write = log, stalledEnded = { com.reau.app.data.ProjectionSummary.current.outputStalled(it) }, )",
            newWatch.substringBefore("/**").trim().replace(Regex("\\s+"), " "),
        )
        assertFalse(VideoLoop.Dash::class.java.declaredMethods.any { "stuck" in it.name.lowercase() })
        assertFalse(com.reau.app.dash.DashSession::class.java.declaredMethods.any { "outputstuck" in it.name.lowercase() })
        assertFalse(VideoLoop.Settings::class.java.declaredFields.any { "stall" in it.name.lowercase() })
    }

    @Test
    fun `the old key is never read, and the next save removes it`() {
        for (debug in listOf(false, true)) {
            for (value in listOf(false, true)) {
                val stored = KeystoreBackedPrefsTest.FakePrefs()
                stored.edit().putBoolean("react_stalled_output", value).putInt("density", 200).apply()
                val store = SettingsStore(stored, debugBuild = debug)
                val loaded = store.load()
                val without = KeystoreBackedPrefsTest.FakePrefs().also { it.edit().putInt("density", 200).apply() }
                assertEquals("what was stored for the switch says nothing", SettingsStore(without, debugBuild = debug).load(), loaded)
                store.save(loaded)
                assertFalse("still stored", stored.map.containsKey("react_stalled_output"))
                store.save(REauSettings())
                assertFalse("written again", stored.map.containsKey("react_stalled_output"))
            }
        }
    }

    @Test
    fun `there is no row, no field, no in-use answer and no text of the switch, in the release or in the Dev build`() {
        for (debug in listOf(false, true)) {
            for (pod in listOf(false, true)) {
                assertFalse("react_stalled_output" in advancedRows(REauSettings(), {}, debugBuild = debug, pod = pod).map { it.tag })
            }
            assertFalse("react_stalled_output" in Advanced.shown(debug))
        }
        assertFalse("react_stalled_output" in Advanced.ALL)
        assertFalse(REauSettings::class.java.declaredFields.any { "stall" in it.name.lowercase() })
        assertFalse(REauSettings::class.java.declaredMethods.any { "stall" in it.name.lowercase() })
        assertFalse("stall" in SettingsInUse.line(REauSettings()).lowercase())
        for (folder in listOf("values", "values-pt", "values-es", "values-hi", "values-it", "values-th", "values-de", "values-fr", "values-in", "values-ko")) {
            assertFalse("$folder still has a text of the switch", "name=\"react_stalled_output" in File("src/main/res/$folder/strings.xml").readText())
        }
    }
}
