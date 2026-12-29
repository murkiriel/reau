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
import org.junit.Test

/**
 * The trial "Enviar a capa do álbum duas vezes" is gone in every build (the owner's decision of 26/12/2026). What a build stored for it is never read, and the next save removes it; the picture
 * goes once (DashSessionCoverOnceTest).
 */
class CoverTwiceGoneTest {
    private val key = "trial_cover_twice"

    @After
    fun off() = DashTrials.apply(emptySet(), NoTimeTrial.AS_NOW, debugBuild = true)

    @Test
    fun `whoever had it on is not heard, and the next save removes the key`() {
        for (debug in listOf(false, true)) {
            val prefs = KeystoreBackedPrefsTest.FakePrefs()
            prefs.edit().putBoolean(key, true).apply()
            val store = SettingsStore(prefs, debugBuild = debug)
            val loaded = store.load()
            assertEquals("what was stored for it says nothing", SettingsStore(KeystoreBackedPrefsTest.FakePrefs(), debugBuild = debug).load(), loaded)
            assertEquals(TrialSet.AS_IT_COMES, loaded.dashTrials)
            store.save(loaded)
            assertFalse(prefs.map.containsKey(key))
            store.save(REauSettings())
            assertFalse("written again", prefs.map.containsKey(key))
        }
    }

    @Test
    fun `there is no trial, row or text of it, in the release or in the Dev build`() {
        assertFalse(key in DashTrial.entries.map { it.key })
        for (debug in listOf(false, true)) assertFalse(key in advancedRows(REauSettings(), {}, debugBuild = debug).map { it.tag })
        for (folder in listOf("values", "values-pt", "values-es", "values-hi", "values-it", "values-th", "values-de", "values-fr", "values-in", "values-ko")) {
            assertFalse(folder, "name=\"$key" in File("src/main/res/$folder/strings.xml").readText())
        }
    }
}
