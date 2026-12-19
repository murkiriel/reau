package com.reau.app.stream

import com.reau.app.data.KeystoreBackedPrefsTest
import com.reau.app.settings.REauSettings
import com.reau.app.settings.SettingsStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * "Reagir à saída de vídeo parada" (15/12/2026), where it is hooked in, read from the sources (the real wiring needs Android): the switch is the debug build's (on there, off in a release, whatever is stored), the loop gives the watch a
 * reaction only with it on, the reaction ends the session the loop was built for and no other, and the restart of the stream (which takes the monitor the stuck thread holds) is not what is asked.
 */
class OutputStallReactionIsWiredTest {
    private val main = File("src/main/java/com/reau/app")
    private fun code(text: String): String = text.replace(Regex("/\\*.*?\\*/", RegexOption.DOT_MATCHES_ALL), "").replace(Regex("(?m)(^|\\s)//.*$"), "")
    private val loop = code(File(main, "stream/VideoLoop.kt").readText())
    private val live = code(File(main, "service/LiveSides.kt").readText())
    private val session = code(File(main, "dash/DashSession.kt").readText())

    @Test
    fun `the switch is on by default in the test build, a release never uses it whatever is stored, and it is kept`() {
        assertTrue("the tests run on the debug variant", com.reau.app.BuildConfig.DEBUG)
        assertTrue(REauSettings().reactToStalledOutput)
        assertTrue(REauSettings().stalledOutputReactionInUse(debugBuild = true))
        assertFalse("a release never uses it, default or not", REauSettings().stalledOutputReactionInUse(debugBuild = false))
        assertFalse(REauSettings(reactToStalledOutput = true).stalledOutputReactionInUse(debugBuild = false))
        assertFalse(REauSettings(reactToStalledOutput = false).stalledOutputReactionInUse(debugBuild = true))
        assertTrue("the default is the group Avançado's: the build's", File(main, "settings/REauSettings.kt").readText().contains("val reactToStalledOutput: Boolean = Advanced.onByDefault(),"))
        val prefs = KeystoreBackedPrefsTest.FakePrefs()
        assertTrue("a Dev that never stored it reads it on", SettingsStore(prefs, debugBuild = true).load().reactToStalledOutput)
        assertFalse("a release that never stored it reads it off", SettingsStore(prefs, debugBuild = false).load().reactToStalledOutput)
        SettingsStore(prefs).save(REauSettings(reactToStalledOutput = false))
        assertEquals(false, prefs.map["react_stalled_output"])
        assertFalse(SettingsStore(prefs).load().reactToStalledOutput)
    }

    @Test
    fun `the loop's settings carry the debug build's reading, and a plain Settings has no reaction`() {
        assertFalse(VideoLoop.Settings().reactToStall)
        assertTrue(VideoLoop.Settings().withRider(REauSettings(reactToStalledOutput = true)).reactToStall)
        assertFalse(VideoLoop.Settings().withRider(REauSettings(reactToStalledOutput = false)).reactToStall)
        assertTrue(loop, "reactToStall = rider.stalledOutputReactionInUse()," in loop)
    }

    @Test
    fun `the watch gets a reaction only with the switch on, and it ends the session, not the stream`() {
        assertTrue(loop, "reaction = if (settings.reactToStall) OutputWatch.StallReaction(act = dash::outputStuck, stuckInRecording = ::outputThreadInRecording) else null," in loop)
        val newWatch = loop.substringAfter("private fun newWatch()").substringBefore("private fun startThreads")
        assertFalse("the restart of the stream waits for the monitor of the stuck thread", "restartStream" in newWatch || "holdUntilKeyframe" in newWatch)
        assertTrue(loop, "frames.any { it.className.endsWith(\"H264Recorder\") }" in loop && "thread.name == \"DashEncoderOut\"" in loop)
    }

    @Test
    fun `the reaction is for the session the loop was built for, and ends it as a lost link`() {
        assertTrue(live, "val built = session.generation" in live)
        assertTrue(live, "override fun outputStuck(stalledMs: Long) = session.videoOutputStuck(stalledMs, built)" in live)
        val reaction = session.substringAfter("fun videoOutputStuck(").substringBefore("private fun rtpStallFails")
        assertTrue(reaction, "if (built != sessionGeneration || disconnecting) return" in reaction)
        assertTrue(reaction, "fail(com.reau.app.stream.OutputStall.FAILURE, built)" in reaction)
    }

    @Test
    fun `the row is in the group Avançado, for the dash, and its texts are in the four languages`() {
        val section = File(main, "ui/AdvancedSection.kt").readText()
        assertTrue(section, "ModeRow(Advanced.REACT_STALLED_OUTPUT, Serves.DASH) { ReactToStalledOutput(s, change, mode(Serves.DASH)) }," in section)
        for (folder in listOf("values", "values-pt", "values-es", "values-hi", "values-it", "values-th", "values-de", "values-fr", "values-in", "values-ko")) {
            val xml = File("src/main/res/$folder/strings.xml").readText()
            for (name in listOf("react_stalled_output_title", "react_stalled_output_sub", "react_stalled_output")) assertTrue("$folder $name", "<string name=\"$name\">" in xml)
        }
    }
}
