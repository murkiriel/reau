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

/** "Gravar os trajetos": on from the factory, but nothing is recorded before the rider answers the notice of the trips, and nothing that the projection has to be told. */
class TripHistorySettingTest {
    private val on = REauSettings(tripHistoryAnswered = true)

    private fun prefs(vararg stored: Pair<String, Any>) = KeystoreBackedPrefsTest.FakePrefs().apply { map.putAll(stored) }

    /** An install that has run before, with [stored] besides. */
    private fun used(vararg stored: Pair<String, Any>) = prefs("joystick_profile" to "OFF", *stored)

    @Test
    fun `on from the factory, in both builds, and recording only once answered`() {
        assertTrue(REauSettings().tripHistory)
        assertFalse(REauSettings().tripHistoryAnswered)
        assertFalse(REauSettings().recordsTrips)
        for (debug in listOf(true, false)) {
            assertTrue(REauSettings.defaultsOf(debug).tripHistory)
            val loaded = SettingsStore(KeystoreBackedPrefsTest.FakePrefs(), debugBuild = debug).load()
            assertTrue(loaded.tripHistory)
            assertFalse(loaded.recordsTrips)
        }
        assertTrue(on.recordsTrips)
        assertFalse(on.copy(tripHistory = false).recordsTrips)
        assertFalse(REauSettings(tripHistory = false).recordsTrips)
    }

    @Test
    fun `the rider's choice counts in every build, as it is stored`() {
        for (debug in listOf(true, false)) {
            for (wanted in listOf(true, false)) {
                val prefs = KeystoreBackedPrefsTest.FakePrefs()
                SettingsStore(prefs, debugBuild = debug).save(on.copy(tripHistory = wanted))
                assertEquals(wanted, prefs.map["trip_history"])
                assertEquals(true, prefs.map["trip_history_answered"])
                val loaded = SettingsStore(prefs, debugBuild = debug).load()
                assertEquals(wanted to true, loaded.tripHistory to loaded.tripHistoryAnswered)
            }
        }
    }

    @Test
    fun `where the bike was left has a switch of its own, on from the factory, which counts only with the trips recorded`() {
        for (debug in listOf(true, false)) {
            assertTrue(REauSettings.defaultsOf(debug).parkedPlace)
            assertTrue("whoever updates has it on", SettingsStore(used("trip_history" to true), debugBuild = debug).load().keepsParked)
            for (wanted in listOf(true, false)) {
                val prefs = KeystoreBackedPrefsTest.FakePrefs()
                SettingsStore(prefs, debugBuild = debug).save(on.copy(parkedPlace = wanted))
                assertEquals(wanted, prefs.map["parked_place"])
                val loaded = SettingsStore(prefs, debugBuild = debug).load()
                assertEquals(wanted, loaded.parkedPlace)
                assertEquals(wanted, loaded.keepsParked)
                assertTrue("the trips are recorded all the same", loaded.recordsTrips)
            }
        }
        assertFalse("not before the answer", REauSettings().keepsParked)
        assertFalse(on.copy(tripHistory = false).keepsParked)
    }

    @Test
    fun `whoever turned it on before the notice has answered it`() {
        val loaded = SettingsStore(used("trip_history" to true)).load()
        assertTrue(loaded.recordsTrips)
    }

    @Test
    fun `whoever turned it off, with trips on the phone, stays off and is not asked`() {
        val loaded = SettingsStore(used("trip_history" to false), tripsKept = { true }).load()
        assertEquals(false to true, loaded.tripHistory to loaded.tripHistoryAnswered)
    }

    @Test
    fun `trips brought back from a file before the answer are no answer`() {
        val loaded = SettingsStore(used(), tripsKept = { true }).load()
        assertEquals(true to false, loaded.tripHistory to loaded.tripHistoryAnswered)
        assertFalse(loaded.recordsTrips)
    }

    @Test
    fun `whoever never touched it is asked, with it on and nothing recorded`() {
        // The public 0.5.0 never wrote it; a later build wrote false with every save, which with no trip says nothing.
        for (stored in listOf(used(), used("trip_history" to false))) {
            val loaded = SettingsStore(stored).load()
            assertEquals(true to false, loaded.tripHistory to loaded.tripHistoryAnswered)
            assertFalse(loaded.recordsTrips)
        }
    }

    @Test
    fun `not answering keeps the question for the next time, and the answer is looked at once`() {
        val prefs = used()
        val store = SettingsStore(prefs)
        store.save(store.load())
        assertFalse("saving something else is no answer", SettingsStore(prefs, tripsKept = { true }).load().tripHistoryAnswered)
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
        assertEquals(listOf("tripHistory: true -> false"), REauSettings().changesTo(REauSettings(tripHistory = false)))
        assertTrue(" tripHistory=true tripHistoryAnswered=true " in SettingsInUse.line(on))
    }

    @Test
    fun `it is followed from the app's start and at every change of the settings`() {
        val app = File("src/main/java/com/reau/app/REauApp.kt").readText()
        assertTrue("only with the switch on and the notice answered", "if (settings.recordsTrips) com.reau.app.trips.TripWatch.follow(this, settings)" in app)
        val saved = File("src/main/java/com/reau/app/MainActivity.kt").readText().substringAfter("private fun saved(").substringBefore("private fun ")
        assertTrue(saved, "com.reau.app.trips.TripWatch.follow(this, it)" in saved)
    }
}
