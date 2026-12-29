package com.reau.app.settings

import android.content.pm.ServiceInfo
import com.reau.app.data.KeystoreBackedPrefsTest
import com.reau.app.service.DashLink
import com.reau.app.service.LiveTuning
import com.reau.app.service.Phase
import com.reau.app.service.Projection
import com.reau.app.service.ProjectionResume
import com.reau.app.trips.TripFacts
import com.reau.app.trips.TripGpsRule
import com.reau.app.trips.TripHindrance
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** "Gravar os trajetos": off until the rider turns it on, in every build, and nothing that the projection has to be told. */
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
    fun `the rider's choice counts in every build, as it is stored`() {
        for (debug in listOf(true, false)) {
            assertTrue(on.sanitized(debugBuild = debug).tripHistory)
            assertFalse(REauSettings().sanitized(debugBuild = debug).tripHistory)
            val prefs = KeystoreBackedPrefsTest.FakePrefs()
            SettingsStore(prefs, debugBuild = debug).save(on)
            assertEquals(true, prefs.map["trip_history"])
            assertTrue(SettingsStore(prefs, debugBuild = debug).load().tripHistory)
        }
    }

    @Test
    fun `a REau that Android started again by itself has no location for its service, so it records nothing until Desligar and Ligar`() {
        for (types in ProjectionResume.typesFor(restart = true, microphone = true, location = true)) assertEquals(0, types and ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
        val facts = TripFacts(wanted = true, serviceLocates = false).with(Projection(Phase.RUNNING, dash = DashLink.READY))
        assertEquals(TripHindrance.TURN_ON_AGAIN, TripGpsRule.hindrance(facts))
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
        assertTrue("only with the switch on", "if (settings.tripHistory) com.reau.app.trips.TripWatch.follow(this, settings)" in app)
        val saved = File("src/main/java/com/reau/app/MainActivity.kt").readText().substringAfter("private fun saved(").substringBefore("private fun ")
        assertTrue(saved, "com.reau.app.trips.TripWatch.follow(this, it)" in saved)
    }
}
