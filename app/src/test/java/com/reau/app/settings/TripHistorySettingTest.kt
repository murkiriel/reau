package com.reau.app.settings

import com.reau.app.data.KeystoreBackedPrefsTest
import com.reau.app.service.LiveTuning
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** "Gravar os trajetos": off until the rider turns it on, the Dev build's only, and nothing that the projection has to be told. */
class TripHistorySettingTest {
    private val on = REauSettings(tripHistory = true)

    @Test
    fun `off from the factory, in both builds`() {
        assertFalse(REauSettings().tripHistory)
        for (debug in listOf(true, false)) {
            assertFalse(REauSettings.defaultsOf(debug).tripHistory)
            assertFalse(SettingsStore(KeystoreBackedPrefsTest.FakePrefs(), debugBuild = debug).load().tripHistory)
        }
    }

    @Test
    fun `it counts in a debug build alone, whatever a file says`() {
        assertTrue(on.tripHistoryInUse(debugBuild = true))
        assertFalse(REauSettings().tripHistoryInUse(debugBuild = true))
        assertFalse(on.tripHistoryInUse(debugBuild = false))
        assertTrue(on.sanitized(debugBuild = true).tripHistory)
        assertFalse(on.sanitized(debugBuild = false).tripHistory)
        val prefs = KeystoreBackedPrefsTest.FakePrefs()
        SettingsStore(prefs, debugBuild = true).save(on)
        assertEquals(true, prefs.map["trip_history"])
        assertTrue(SettingsStore(prefs, debugBuild = true).load().tripHistory)
        assertFalse("a release reads it off", SettingsStore(prefs, debugBuild = false).load().tripHistory)
        SettingsStore(prefs, debugBuild = false).save(on)
        assertEquals("and stores it off", false, prefs.map["trip_history"])
    }

    @Test
    fun `a running projection is told nothing of it`() {
        assertTrue(LiveTuning.steps(REauSettings(), on).isEmpty())
        assertFalse(LiveTuning.reachesProjection(REauSettings(), on))
        for (name in listOf("ProjectionMachine", "ProjectionController", "LiveSides", "PodSides", "GpsWatch", "GpsWatcher", "InfoRingFeed")) {
            assertFalse(name, Regex("""app\.trips|\bTrip[A-Z]|tripHistory""").containsMatchIn(File("src/main/java/com/reau/app/service/$name.kt").readText()))
        }
    }

    @Test
    fun `the log says whether it is on, and no more than that`() {
        assertEquals(listOf("tripHistory: false -> true"), REauSettings().changesTo(on))
        assertTrue(" tripHistory=true" in SettingsInUse.line(on))
    }

    @Test
    fun `it is followed from the app's start and at every change of the settings`() {
        val app = File("src/main/java/com/reau/app/REauApp.kt").readText()
        assertTrue("only with the switch on", "if (settings.tripHistoryInUse()) com.reau.app.trips.TripWatch.follow(this, settings)" in app)
        val saved = File("src/main/java/com/reau/app/MainActivity.kt").readText().substringAfter("private fun saved(").substringBefore("private fun ")
        assertTrue(saved, "com.reau.app.trips.TripWatch.follow(this, it)" in saved)
    }
}
