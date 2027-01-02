package com.reau.app.settings

import com.reau.app.data.KeystoreBackedPrefsTest
import org.junit.Assert.assertFalse
import org.junit.Test

/** "Insistir quando o painel não responde ao ligar" stopped being a switch (01/01/2027): every build insists ([com.reau.app.dash.DashSession]), and what a Dev build stored is not read. */
class KeyInsistGoneTest {
    @Test
    fun `a stored off is not read, is cleared by the next save and the ride log says nothing of it`() {
        val prefs = KeystoreBackedPrefsTest.FakePrefs()
        prefs.map["key_insist"] = false
        val store = SettingsStore(prefs, debugBuild = true)
        val loaded = store.load()
        store.save(loaded)
        assertFalse("key_insist" in prefs.map)
        assertFalse("keyInsist" in SettingsInUse.line(loaded))
    }
}
