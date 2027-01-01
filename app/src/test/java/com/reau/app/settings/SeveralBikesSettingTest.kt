package com.reau.app.settings

import com.reau.app.bikes.BikeAddition
import com.reau.app.data.KeystoreBackedPrefsTest
import com.reau.app.ui.advancedRows
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** "Parear mais de uma moto": off as it comes in every build, the rider's in the Dev build, and with no row and never on in a release. */
class SeveralBikesSettingTest {
    private val on = REauSettings(severalBikes = true)

    @Test
    fun `it comes off in every build, in a new install too`() {
        assertFalse(REauSettings().severalBikes)
        for (debug in listOf(true, false)) {
            assertFalse(REauSettings.defaultsOf(debugBuild = debug).severalBikes)
            assertFalse(SettingsStore(KeystoreBackedPrefsTest.FakePrefs(), debugBuild = debug).load().severalBikes)
            assertFalse(REauSettings().severalBikesInUse(debugBuild = debug))
        }
    }

    @Test
    fun `the Dev build keeps the rider's on, and a release is off whatever is stored`() {
        assertTrue(on.sanitized(debugBuild = true).severalBikes)
        assertTrue(on.severalBikesInUse(debugBuild = true))
        assertFalse(on.sanitized(debugBuild = false).severalBikes)
        assertFalse(on.severalBikesInUse(debugBuild = false))
        val stored = KeystoreBackedPrefsTest.FakePrefs()
        SettingsStore(stored, debugBuild = true).save(on)
        assertFalse(SettingsStore(stored, debugBuild = false).load().severalBikes)
        val saved = KeystoreBackedPrefsTest.FakePrefs()
        SettingsStore(saved, debugBuild = false).save(on)
        assertEquals(false, saved.map["several_bikes"])
    }

    @Test
    fun `a save keeps the choice under its key and the ride log says only whether it is on`() {
        val prefs = KeystoreBackedPrefsTest.FakePrefs()
        SettingsStore(prefs, debugBuild = true).save(on)
        assertEquals(true, prefs.map["several_bikes"])
        assertTrue(SettingsStore(prefs, debugBuild = true).load().severalBikes)
        assertTrue("severalBikes=true" in SettingsInUse.line(on))
        assertTrue("severalBikes=false" in SettingsInUse.line(REauSettings()))
        assertEquals(listOf("severalBikes: false -> true"), REauSettings().changesTo(on))
    }

    @Test
    fun `its texts say how long an addition waits, and that off the other pairings stay saved, in each language`() {
        val saved = mapOf(
            "values" to "the other pairings stay saved", "values-pt" to "os outros pareamentos continuam guardados", "values-es" to "los demás emparejamientos siguen guardados",
            "values-it" to "gli altri abbinamenti restano salvati", "values-fr" to "les autres associations restent enregistrées", "values-de" to "die anderen Kopplungen bleiben gespeichert",
            "values-in" to "pemasangan lainnya tetap tersimpan", "values-hi" to "बाकी पेयरिंग सहेजी रहती हैं", "values-th" to "ส่วนการจับคู่อื่นยังคงเก็บไว้", "values-ko" to "나머지 페어링은 그대로 보관합니다",
        )
        val minutes = Regex("""\b${BikeAddition.MOST_MS / 60_000}""")
        for ((folder, phrase) in saved) {
            val texts = File("src/main/res/$folder/strings.xml").readText()
            fun said(name: String) = Regex("""<string name="$name">(.*?)</string>""").find(texts)!!.groupValues[1]
            assertTrue(folder, phrase in said("several_bikes"))
            for (name in listOf("several_bikes", "moto_adding")) assertEquals("$folder/$name", 1, minutes.findAll(said(name)).count())
        }
    }

    @Test
    fun `its row is for both panels, in the Dev build alone, and writes its own field`() {
        assertFalse(Advanced.SEVERAL_BIKES in advancedRows(REauSettings(), {}, debugBuild = false).map { it.tag })
        for (pod in listOf(false, true)) assertTrue(Advanced.SEVERAL_BIKES in advancedRows(REauSettings(), {}, debugBuild = true, pod = pod).map { it.tag })
        val row = File("src/main/java/com/reau/app/ui/SeveralBikesRow.kt").readText()
        assertTrue(row, "s.severalBikes, Advanced.SEVERAL_BIKES, mode = mode) {\n        change(s.copy(severalBikes = it))" in row)
    }
}
