package com.reau.app.settings

import com.reau.app.data.KeystoreBackedPrefsTest
import com.reau.app.ui.experimentalRows
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * "Aparecer como o emulador do Google" (the owner's request of 10/12/2026): an experiment of the test build only, off by default. On, the head unit announces itself to Android Auto as Google's
 * "Desktop Head Unit" ([com.reau.app.aa.AaConfig.dhuIdentity]); a release never does, and never has the row. It reaches Android Auto in the configuration of a session, so it counts from the next connection
 * (no "now" chip). The bytes of the announcement are held by DhuIdentityAnnouncementTest.
 */
class DhuIdentitySettingTest {
    private val on = REauSettings(dhuIdentity = true)
    private val off = REauSettings(dhuIdentity = false)

    @Test
    fun `off by default, in the class, in the store and after sanitizing`() {
        assertFalse(REauSettings().dhuIdentity)
        assertFalse(SettingsStore(KeystoreBackedPrefsTest.FakePrefs()).load().dhuIdentity)
        assertFalse(REauSettings().dhuIdentityInUse(debugBuild = true))
        assertFalse(REauSettings().aaConfigOf(debugBuild = true).dhuIdentity)
        assertFalse(REauSettings().aaConfig.dhuIdentity)
    }

    @Test
    fun `a debug build uses the rider's choice and a release never does`() {
        assertTrue(on.dhuIdentityInUse(debugBuild = true))
        assertFalse(off.dhuIdentityInUse(debugBuild = true))
        assertFalse(on.dhuIdentityInUse(debugBuild = false))
        assertTrue(on.sanitized(debugBuild = true).dhuIdentity)
        assertFalse("a release reads it off", on.sanitized(debugBuild = false).dhuIdentity)
        val stored = KeystoreBackedPrefsTest.FakePrefs()
        SettingsStore(stored).save(on)
        assertTrue("a file a test build wrote says on", SettingsStore(stored).load().dhuIdentity)
        assertFalse("and a release does not use it", SettingsStore(stored).load().dhuIdentityInUse(debugBuild = false))
        val release = KeystoreBackedPrefsTest.FakePrefs()
        SettingsStore(release).save(on.sanitized(debugBuild = false))
        assertEquals("a release stores it off", false, release.map["dhu_identity"])
        assertTrue(
            "the only source of the in-use answer is the build and the switch",
            File("src/main/java/com/reau/app/settings/REauSettings.kt").readText()
                .contains("fun dhuIdentityInUse(debugBuild: Boolean = com.reau.app.BuildConfig.DEBUG): Boolean = debugBuild && dhuIdentity"),
        )
    }

    @Test
    fun `the switch reaches the configuration Android Auto is told, in a debug build only`() {
        assertTrue(on.aaConfigOf(debugBuild = true).dhuIdentity)
        assertFalse(off.aaConfigOf(debugBuild = true).dhuIdentity)
        assertFalse("a release's configuration never carries it", on.aaConfigOf(debugBuild = false).dhuIdentity)
        assertEquals("the rest of the configuration is the same", off.aaConfigOf(debugBuild = true), on.aaConfigOf(debugBuild = false))
        assertTrue(on.copy(announceMotorcycle = false).aaConfigOf(debugBuild = true).let { it.dhuIdentity && !it.motorcycle })
        assertTrue(on.copy(announceMotorcycle = true).aaConfigOf(debugBuild = true).let { it.dhuIdentity && it.motorcycle })
        assertTrue(
            "the property is the one of the build",
            File("src/main/java/com/reau/app/settings/REauSettings.kt").readText().contains("val aaConfig: AaConfig get() = aaConfigOf()"),
        )
    }

    @Test
    fun `the choice is stored under its own key, read back, and kept by a later save`() {
        val prefs = KeystoreBackedPrefsTest.FakePrefs()
        SettingsStore(prefs).save(on)
        assertEquals(true, prefs.map["dhu_identity"])
        assertTrue(SettingsStore(prefs).load().dhuIdentity)
        SettingsStore(prefs).save(SettingsStore(prefs).load().copy(density = 200))
        assertTrue("a later save keeps the on", SettingsStore(prefs).load().dhuIdentity)
        SettingsStore(prefs).save(off)
        assertEquals(false, prefs.map["dhu_identity"])
        assertFalse(SettingsStore(prefs).load().dhuIdentity)
        val older = KeystoreBackedPrefsTest.FakePrefs()
        SettingsStore(older).save(REauSettings())
        older.map.remove("dhu_identity")
        assertFalse("a file with no key reads the default, off", SettingsStore(older).load().dhuIdentity)
    }

    @Test
    fun `the ride log says it, in the settings line and in a change`() {
        assertTrue("dhuIdentity=false" in SettingsInUse.line(off))
        assertTrue("dhuIdentity=true" in SettingsInUse.line(on))
        assertEquals(listOf("dhuIdentity: false -> true"), off.changesTo(on))
        assertTrue("dhuIdentity" in SettingsInUse.LOGGED)
    }

    @Test
    fun `a change of the switch asks for no live step, it counts from the next connection`() {
        assertTrue(com.reau.app.service.LiveTuning.steps(off, on).isEmpty())
    }

    @Test
    fun `the row is in the section of the test build and not in a release's, with no chip, in four languages`() {
        assertTrue(experimentalRows(REauSettings(), {}, debugBuild = true).size >= 5)
        assertEquals(0, experimentalRows(REauSettings(), {}, debugBuild = false).size)
        val sources = File("src/main/java/com/reau/app/ui/ExperimentalSection.kt").readText()
        assertTrue(sources, "ModeRow(\"dhu_identity\", Serves.BOTH) { DhuIdentity(s, change, mode(Serves.BOTH)) }" in sources)
        val row = File("src/main/java/com/reau/app/ui/SettingsNoDashStop.kt").readText().substringAfter("internal fun DhuIdentity(").substringBefore("\n}\n")
        assertTrue(row, "R.string.dhu_identity_title, R.string.dhu_identity_sub, R.string.dhu_identity, s.dhuIdentity, \"dhu_identity\"" in row)
        assertFalse("it counts from the next connection: no chip", "now = true" in row)
        assertTrue(row, "change(s.copy(dhuIdentity = it))" in row)
        val titles = mapOf(
            "values" to "Appear as Google’s emulator (experimental)", "values-pt" to "Aparecer como o emulador do Google (experimental)", "values-es" to "Aparecer como el emulador de Google (experimental)",
        )
        for (folder in listOf("values", "values-pt", "values-es", "values-hi")) {
            val xml = File("src/main/res/$folder/strings.xml").readText()
            for (name in listOf("dhu_identity_title", "dhu_identity_sub", "dhu_identity")) {
                assertTrue("$folder/$name", Regex("""<string name="$name">[^<]+</string>""").containsMatchIn(xml))
            }
            titles[folder]?.let { assertTrue(folder, "<string name=\"dhu_identity_title\">$it</string>" in xml) }
        }
    }

    @Test
    fun `the (i) says it is a test of the Play Store, that it counts from the next connection and that unknown sources may be needed, with no maker's name`() {
        val said = mapOf(
            "values" to listOf("outside the Play Store", "next connection", "unknown sources"),
            "values-pt" to listOf("fora da Play Store", "próxima conexão", "fontes desconhecidas"),
            "values-es" to listOf("fuera de Play Store", "próxima conexión", "fuentes desconocidas"),
        )
        for ((folder, phrases) in said) {
            val xml = File("src/main/res/$folder/strings.xml").readText()
            val long = Regex("""<string name="dhu_identity">(.*?)</string>""").find(xml)!!.groupValues[1]
            for (phrase in phrases) assertTrue("$folder: $phrase in $long", phrase in long)
            assertTrue(folder, "Desktop Head Unit" in long)
            assertFalse(folder, long.contains("official", ignoreCase = true) || long.contains("oficial", ignoreCase = true))
        }
    }
}
