package com.reau.app.settings

import com.reau.app.data.KeystoreBackedPrefsTest
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A new install records its trips from the accepting of the terms; an update waits for an answer, and neither turns into the other. */
class InstallStoreTest {
    private fun prefs() = KeystoreBackedPrefsTest.FakePrefs()

    @Test
    fun `the first look is kept, whatever the install has a moment later`() {
        for (used in listOf(true, false)) {
            val store = InstallStore(prefs())
            assertFalse("not looked yet", store.bornNew())
            store.look { used }
            store.look { !used }
            assertEquals(!used, store.bornNew())
        }
    }

    @Test
    fun `a new install records once the terms are accepted, not before, and stays so for good`() {
        val settings = prefs()
        var accepted = false
        fun store() = SettingsStore(settings, answeredByBirth = { accepted })
        assertFalse(store().load().recordsTrips)
        store().save(store().load())
        assertFalse("saved before the accept, it is no answer", store().load().recordsTrips)
        accepted = true
        assertTrue(store().load().recordsTrips)
        store().save(store().load())
        accepted = false
        assertTrue("kept, for any later version", store().load().recordsTrips)
        store().save(store().load().copy(tripHistory = false))
        accepted = true
        assertFalse("turned off, it stays off", store().load().recordsTrips)
    }

    @Test
    fun `an update is asked, and until then records nothing, and one that had chosen keeps the choice`() {
        val from050 = prefs().apply { map["joystick_profile"] = "OFF" }
        val loaded = SettingsStore(from050, answeredByBirth = { false }).load()
        assertEquals(true to false, loaded.tripHistory to loaded.tripHistoryAnswered)
        assertFalse(loaded.recordsTrips)
        val chose = prefs().apply { map.putAll(mapOf("joystick_profile" to "OFF", "trip_history" to true)) }
        assertTrue(SettingsStore(chose).load().recordsTrips)
    }

    @Test
    fun `the look is at the start of the app, before it writes anything, and by the files of a used install`() {
        val app = File("src/main/java/com/reau/app/REauApp.kt").readText()
        assertTrue(app.indexOf("InstallStore.lookAtStart(this)") in 1 until app.indexOf("RideDiagnostics.init(this)"))
        assertTrue(app.indexOf("InstallStore.lookAtStart(this)") < app.indexOf("SettingsStore.open(this).load()"))
        val store = File("src/main/java/com/reau/app/settings/InstallStore.kt").readText()
        assertTrue("open(context).look { PanelQuestionStore.installOf(context).used }" in store)
        assertTrue("open(context).bornNew() && !Terms.needsAcceptance(TermsStore.open(context).accepted())" in store)
        assertTrue("answeredByBirth = born)" in File("src/main/java/com/reau/app/settings/SettingsStore.kt").readText())
    }
}
