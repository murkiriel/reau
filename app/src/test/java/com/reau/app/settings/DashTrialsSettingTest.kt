package com.reau.app.settings

import com.reau.app.dash.DashTrial
import com.reau.app.dash.DashTrials
import com.reau.app.dash.NoTimeTrial
import com.reau.app.data.KeystoreBackedPrefsTest
import com.reau.app.ui.advancedRows
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The dash's trials in the settings: stored one by one, off as they come in every build and none in a release but for the standard one, and what is in force follows each save. */
class DashTrialsSettingTest {
    // The trials in force are the process's: none is left on for the next test.
    @After
    fun off() = DashTrials.apply(emptySet(), NoTimeTrial.AS_NOW, debugBuild = true)

    private fun prefs() = KeystoreBackedPrefsTest.FakePrefs()

    private fun inForce() = DashTrial.entries.filter { DashTrials.on(it) }

    @Test
    fun `every trial starts off but the standard one, in every build, and a file with no key reads the same`() {
        for (debug in listOf(true, false)) {
            for (s in listOf(REauSettings.defaultsOf(debug), SettingsStore(prefs(), debugBuild = debug).load())) {
                assertEquals(TrialSet(setOf(DashTrial.PICTURE_SOONER)), s.dashTrials)
                assertEquals(NoTimeTrial.AS_NOW, s.noTimeTrial)
            }
        }
    }

    @Test
    fun `each choice is stored under its own key, read back, and in force at the save, one at a time`() {
        val stored = prefs()
        val store = SettingsStore(stored, debugBuild = true)
        for (trial in DashTrial.entries) {
            store.save(REauSettings(dashTrials = TrialSet().with(trial, true)))
            for (other in DashTrial.entries) assertEquals("${trial.key}/${other.key}", other == trial, stored.map[other.stored])
            assertEquals(TrialSet(setOf(trial)), store.load().dashTrials)
            assertEquals(listOf(trial), inForce())
        }
        for (choice in NoTimeTrial.entries) {
            store.save(REauSettings(dashTrials = TrialSet(), noTimeTrial = choice))
            assertEquals(choice.key, stored.map["trial_no_time"])
            assertEquals(choice, store.load().noTimeTrial)
            assertEquals(choice, DashTrials.noTime)
            assertEquals(emptyList<DashTrial>(), inForce())
        }
        assertEquals(TrialSet(), TrialSet().with(DashTrial.PICTURE_SOONER, true).with(DashTrial.PICTURE_SOONER, false))
    }

    @Test
    fun `the off that every save of before wrote for the standard one says nothing of a choice`() {
        for (debug in listOf(true, false)) {
            val stored = prefs().also { it.edit().putBoolean("trial_picture_sooner", false).apply() }
            assertEquals(TrialSet(setOf(DashTrial.PICTURE_SOONER)), SettingsStore(stored, debugBuild = debug).load().dashTrials)
        }
    }

    @Test
    fun `whoever turns the standard one off keeps it off after a restart and an update, in every build`() {
        for (debug in listOf(true, false)) {
            val stored = prefs()
            val store = SettingsStore(stored, debugBuild = debug)
            store.save(store.load().let { it.copy(dashTrials = it.dashTrials.with(DashTrial.PICTURE_SOONER, false)) })
            assertEquals(false, stored.map["trial_picture_sooner_choice"])
            assertEquals(emptyList<DashTrial>(), inForce())
            val again = SettingsStore(stored, debugBuild = debug)
            assertEquals(TrialSet(), again.load().dashTrials)
            again.save(again.load())
            assertEquals(TrialSet(), again.load().dashTrials)
            again.save(again.load().let { it.copy(dashTrials = it.dashTrials.with(DashTrial.PICTURE_SOONER, true)) })
            assertEquals(listOf(DashTrial.PICTURE_SOONER), inForce())
        }
    }

    @Test
    fun `an unknown stored arrival is as now`() {
        val stored = prefs().also { it.edit().putString("trial_no_time", "whatever").apply() }
        assertEquals(NoTimeTrial.AS_NOW, SettingsStore(stored, debugBuild = true).load().noTimeTrial)
    }

    @Test
    fun `a release reads, stores and puts in force only the standard one, whatever a file stored`() {
        val stored = prefs()
        for (trial in DashTrial.entries) stored.edit().putBoolean(trial.stored, true).apply()
        stored.edit().putString("trial_no_time", "dashes").apply()
        val dev = SettingsStore(stored, debugBuild = true).load()
        assertEquals(TrialSet(DashTrial.entries.toSet()), dev.dashTrials)
        DashTrials.apply(dev.dashTrials.on, dev.noTimeTrial, debugBuild = true)
        val release = SettingsStore(stored, debugBuild = false)
        val loaded = release.load()
        val standard = TrialSet(setOf(DashTrial.PICTURE_SOONER))
        assertEquals(standard, loaded.dashTrials)
        assertEquals(NoTimeTrial.AS_NOW, loaded.noTimeTrial)
        release.save(dev)
        assertEquals(listOf(DashTrial.PICTURE_SOONER), inForce())
        assertEquals(NoTimeTrial.AS_NOW, DashTrials.noTime)
        for (trial in DashTrial.entries) assertEquals(trial.key, trial == DashTrial.PICTURE_SOONER, stored.map[trial.stored])
        assertEquals("now", stored.map["trial_no_time"])
    }

    @Test
    fun `the ride log says which are on, in one plain word each, and a change says from what to what`() {
        val on = REauSettings(dashTrials = TrialSet(setOf(DashTrial.PICTURE_SOONER, DashTrial.VIDEO_NUMBERS)), noTimeTrial = NoTimeTrial.SPACES)
        assertTrue(SettingsInUse.line(on), SettingsInUse.line(on).endsWith(" dashTrials=VIDEO_NUMBERS.PICTURE_SOONER noTimeTrial=SPACES"))
        assertEquals(listOf("dashTrials: none -> VIDEO_NUMBERS.PICTURE_SOONER", "noTimeTrial: AS_NOW -> SPACES"), REauSettings(dashTrials = TrialSet()).changesTo(on))
    }

    @Test
    fun `the process puts them in force at its start`() {
        val app = File("src/main/java/com/reau/app/REauApp.kt").readText()
        assertTrue(app, "com.reau.app.dash.DashTrials.apply(settings.dashTrials.on, settings.noTimeTrial)\n" in app)
        assertTrue("after the log opens, so it says what is on", app.indexOf("RideDiagnostics.startProcess") < app.indexOf("DashTrials.apply"))
    }

    @Test
    fun `their rows are the Dev build's, but for the standard one, write their own choice and have no chip`() {
        assertEquals(listOf("trial_picture_sooner"), advancedRows(REauSettings(), {}, debugBuild = false).map { it.tag }.filter { it.startsWith("trial_") })
        val rows = File("src/main/java/com/reau/app/ui/DashTrialRows.kt").readText()
        assertTrue(rows, "change(s.copy(dashTrials = s.dashTrials.with(trial, it)))" in rows)
        assertTrue(rows, "change(s.copy(noTimeTrial = NoTimeTrial.entries[it]))" in rows)
        assertTrue(rows, "trial in s.dashTrials.on, trial.key, mode = mode)" in rows)
        assertFalse(rows, "now = true" in rows)
        for (trial in DashTrial.entries) assertTrue(trial.name, "DashTrial.${trial.name} -> R.string.${trial.key}_title to R.string.${trial.key}_sub" in rows)
    }
}
