package com.reau.app.settings

import com.reau.app.data.KeystoreBackedPrefsTest
import com.reau.app.ui.advancedRows
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The switch of the reaction to a dash that goes quiet with its Wi-Fi joined (the owner's decision of 04/12/2026): an experiment of the test build only, in the section "Experimental" in
 * red, off by default there since 30/12/2026, to compare it with the old reaction on the rides; a release never has the row and never has the reaction (the session redone after 4 s, the video going on),
 * whatever a phone has stored. What the reaction does is [com.reau.app.dash.SilenceHoldTest]'s.
 */
class QuietReactionSettingTest {
    private val off = REauSettings(quietReaction = false)
    private val on = REauSettings(quietReaction = true)

    @Test
    fun `it is off by default in the test build, with nothing stored, and the rider's on is kept`() {
        assertFalse(REauSettings().quietReaction)
        assertFalse(REauSettings.defaultsOf(debugBuild = true).quietReaction)
        assertFalse(SettingsStore(KeystoreBackedPrefsTest.FakePrefs(), debugBuild = true).load().quietReaction)
        assertTrue(on.sanitized(debugBuild = true).quietReaction)
        assertFalse(off.sanitized(debugBuild = true).quietReaction)
        assertTrue(on.quietReactionInUse(debugBuild = true))
        assertFalse(off.quietReactionInUse(debugBuild = true))
    }

    @Test
    fun `a release never has the reaction, whatever is stored, and reads, logs and stores it off`() {
        assertFalse(REauSettings().quietReactionInUse(debugBuild = false))
        assertFalse(on.quietReactionInUse(debugBuild = false))
        assertFalse(on.sanitized(debugBuild = false).quietReaction)
        assertFalse(off.sanitized(debugBuild = false).quietReactionInUse(debugBuild = false))
        val stored = KeystoreBackedPrefsTest.FakePrefs().also { it.edit().putBoolean("quiet_reaction_chosen", true).apply() }
        assertTrue("a file a test build wrote says on", SettingsStore(stored).load().quietReaction)
        assertFalse("and a release does not use it", SettingsStore(stored).load().quietReactionInUse(debugBuild = false))
        assertTrue("the only source of the in-use answer is the build and the switch", File("src/main/java/com/reau/app/settings/REauSettings.kt").readText()
            .contains("fun quietReactionInUse(debugBuild: Boolean = com.reau.app.BuildConfig.DEBUG): Boolean = debugBuild && quietReaction"))
    }

    @Test
    fun `the choice is stored under its own key, read back, and what the old key said counts no more`() {
        val prefs = KeystoreBackedPrefsTest.FakePrefs()
        SettingsStore(prefs).save(on)
        assertEquals(true, prefs.map["quiet_reaction_chosen"])
        assertTrue(SettingsStore(prefs).load().quietReaction)
        SettingsStore(prefs).save(off)
        assertEquals(false, prefs.map["quiet_reaction_chosen"])
        assertFalse(SettingsStore(prefs).load().quietReaction)
        val older = KeystoreBackedPrefsTest.FakePrefs().also { it.edit().putInt("density", 200).putBoolean("quiet_reaction", true).apply() }
        assertFalse("the old key was written on with every save", SettingsStore(older).load().quietReaction)
        SettingsStore(older).save(SettingsStore(older).load())
        assertFalse(older.map.containsKey("quiet_reaction"))
    }

    @Test
    fun `the ride log's settings line says it, and a change of it is told`() {
        assertTrue("quietReaction=true" in SettingsInUse.line(on))
        assertTrue("quietReaction=false" in SettingsInUse.line(off))
        assertEquals(listOf("quietReaction: false -> true"), REauSettings().changesTo(on))
        assertTrue("quietReaction" in SettingsInUse.LOGGED)
    }

    @Test
    fun `the row is in the group Avançado of the Dev build and not in a release's, in red, in the four languages`() {
        assertTrue(advancedRows(REauSettings(), {}, debugBuild = true).size >= 2)
        assertFalse("quiet_reaction" in advancedRows(REauSettings(), {}, debugBuild = false).map { it.tag })
        val row = File("src/main/java/com/reau/app/ui/SettingsNoDashStop.kt").readText().substringAfter("internal fun QuietReaction(").substringBefore("\n}\n")
        assertTrue(row, "R.string.quiet_reaction_title, R.string.quiet_reaction_sub, R.string.quiet_reaction, s.quietReaction, \"quiet_reaction\", now = true" in row)
        assertTrue(row, "change(s.copy(quietReaction = it))" in row)
        for (folder in listOf("values", "values-pt", "values-es", "values-hi", "values-it", "values-th", "values-de", "values-fr", "values-in", "values-ko")) {
            val xml = File("src/main/res/$folder/strings.xml").readText()
            for (name in listOf("quiet_reaction_title", "quiet_reaction_sub", "quiet_reaction")) assertTrue("$folder/$name", Regex("""<string name="$name">[^<]+</string>""").containsMatchIn(xml))
        }
    }

    @Test
    fun `the live session reads the switch through the build, at each beat`() {
        val live = File("src/main/java/com/reau/app/service/LiveSides.kt").readText()
        assertTrue("session.quietReaction = { tuned?.quietReactionInUse() == true }" in live)
        val session = File("src/main/java/com/reau/app/dash/DashSession.kt").readText()
        assertTrue("a session with nothing set keeps the old reaction", "@Volatile var quietReaction: () -> Boolean = { false }" in session)
        assertTrue("private fun rxLimitMs(): Long = if (quietNow()) timing.quietWatchdogMs else timing.rxWatchdogMs" in session)
    }
}
