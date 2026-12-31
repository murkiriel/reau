package com.reau.app.settings

import com.reau.app.data.KeystoreBackedPrefsTest
import com.reau.app.ui.advancedRows
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** "Insistir quando o painel não responde ao ligar": on as it comes, the rider's in the Dev build, with no row and always on in a release. */
class KeyInsistSettingTest {
    private val off = REauSettings(keyInsist = false)

    @Test
    fun `it comes on, in a new install too`() {
        assertTrue(REauSettings().keyInsist)
        assertTrue(REauSettings.defaultsOf(debugBuild = true).keyInsist)
        assertTrue(SettingsStore(KeystoreBackedPrefsTest.FakePrefs(), debugBuild = true).load().keyInsist)
    }

    @Test
    fun `the Dev build keeps the rider's off, and a release is on whatever is stored`() {
        assertFalse(off.sanitized(debugBuild = true).keyInsist)
        assertFalse(off.keyInsistInUse(debugBuild = true))
        assertTrue(off.sanitized(debugBuild = false).keyInsist)
        assertTrue(off.keyInsistInUse(debugBuild = false))
    }

    @Test
    fun `a save keeps the choice under its key and the ride log says it`() {
        val prefs = KeystoreBackedPrefsTest.FakePrefs()
        SettingsStore(prefs, debugBuild = true).save(off)
        assertEquals(false, prefs.map["key_insist"])
        assertFalse(SettingsStore(prefs, debugBuild = true).load().keyInsist)
        assertTrue("keyInsist=false" in SettingsInUse.line(off))
        assertTrue("keyInsist=true" in SettingsInUse.line(REauSettings()))
    }

    @Test
    fun `a release has no row for it`() {
        assertFalse(Advanced.KEY_INSIST in advancedRows(REauSettings(), {}, debugBuild = false).map { it.tag })
        assertTrue(Advanced.KEY_INSIST in advancedRows(REauSettings(), {}, debugBuild = true).map { it.tag })
    }

    @Test
    fun `the session is told the choice in force`() {
        val sides = File("src/main/java/com/reau/app/service/LiveSides.kt").readText()
        assertTrue("session.keyInsist = { tuned?.keyInsistInUse() != false }" in sides)
    }
}
