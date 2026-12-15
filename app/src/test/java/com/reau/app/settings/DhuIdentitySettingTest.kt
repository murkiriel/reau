package com.reau.app.settings

import com.reau.app.data.KeystoreBackedPrefsTest
import com.reau.app.ui.experimentalRows
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * "Aparecer como o emulador do Google" (the owner's request of 10/12/2026): an experiment of the test build only, on by default there since 15/12/2026 (a release has it off). On, the head unit announces itself to Android Auto as Google's
 * "Desktop Head Unit" ([com.reau.app.aa.AaConfig.dhuIdentity]); a release never does, and never has the row. It reaches Android Auto in the configuration of a session, so it counts from the next connection
 * (no "now" chip). The bytes of the announcement are held by DhuIdentityAnnouncementTest.
 */
class DhuIdentitySettingTest {
    private val on = REauSettings(dhuIdentity = true)
    private val off = REauSettings(dhuIdentity = false)

    @Test
    fun `on by default in the test build, in the class, in the store and after sanitizing, and a release never uses it`() {
        // The unit tests run on the debug variant: the default is the build's.
        assertTrue("the tests run on the debug variant", com.reau.app.BuildConfig.DEBUG)
        assertTrue(REauSettings().dhuIdentity)
        assertTrue(SettingsStore(KeystoreBackedPrefsTest.FakePrefs()).load().dhuIdentity)
        assertTrue(REauSettings().dhuIdentityInUse(debugBuild = true))
        assertTrue(REauSettings().aaConfigOf(debugBuild = true).dhuIdentity)
        assertTrue(REauSettings().aaConfig.dhuIdentity)
        assertFalse("a release never uses it, default or not", REauSettings().dhuIdentityInUse(debugBuild = false))
        assertFalse(REauSettings().aaConfigOf(debugBuild = false).dhuIdentity)
        assertFalse(REauSettings().sanitized(debugBuild = false).dhuIdentity)
        assertTrue(
            "the default is the build's, as the video recording's and the detailed log's",
            File("src/main/java/com/reau/app/settings/REauSettings.kt").readText().contains("val dhuIdentity: Boolean = com.reau.app.BuildConfig.DEBUG,"),
        )
    }

    @Test
    fun `a new install of the test build reads it on until its first save, which keeps it, and a release reads it off`() {
        val fresh = KeystoreBackedPrefsTest.FakePrefs()
        assertTrue(SettingsStore(fresh, debugBuild = true).load().dhuIdentity)
        assertTrue("nothing is written by a load of nothing", fresh.map.isEmpty())
        SettingsStore(fresh, debugBuild = true).save(SettingsStore(fresh, debugBuild = true).load())
        assertEquals(true, fresh.map["dhu_identity"])
        assertEquals("the first save writes the mark: the stored value is the rider's from then on", true, fresh.map["dhu_identity_on_0_5_0"])
        val release = KeystoreBackedPrefsTest.FakePrefs()
        assertFalse(SettingsStore(release, debugBuild = false).load().dhuIdentityInUse(debugBuild = false))
    }

    @Test
    fun `a test build with the old stored off gets the on once, and what the rider chooses after that is kept`() {
        val old = KeystoreBackedPrefsTest.FakePrefs()
        SettingsStore(old, debugBuild = true).save(REauSettings(dhuIdentity = false))
        old.map.remove("dhu_identity_on_0_5_0") // what an older test build left: every key stored, the identity off, no mark
        assertEquals(false, old.map["dhu_identity"])
        assertTrue("the first read of the new build turns it on", SettingsStore(old, debugBuild = true).load().dhuIdentity)
        assertEquals(true, old.map["dhu_identity"])
        assertEquals(true, old.map["dhu_identity_on_0_5_0"])
        val store = SettingsStore(old, debugBuild = true)
        store.save(store.load().copy(dhuIdentity = false))
        assertFalse("turned off by the rider, it stays off", SettingsStore(old, debugBuild = true).load().dhuIdentity)
        assertFalse("and on again, and again", SettingsStore(old, debugBuild = true).load().dhuIdentity)
        store.save(store.load().copy(dhuIdentity = true))
        assertTrue(SettingsStore(old, debugBuild = true).load().dhuIdentity)
        store.save(store.load().copy(dhuIdentity = false))
        assertFalse(SettingsStore(old, debugBuild = true).load().dhuIdentity)
    }

    @Test
    fun `the mark alone decides, with it the stored off is the rider's, and a save that changes something else keeps it`() {
        val marked = KeystoreBackedPrefsTest.FakePrefs()
        marked.map["dhu_identity"] = false
        marked.map["dhu_identity_on_0_5_0"] = true
        assertFalse(SettingsStore(marked, debugBuild = true).load().dhuIdentity)
        val store = SettingsStore(marked, debugBuild = true)
        store.save(store.load().copy(density = 200))
        assertFalse(SettingsStore(marked, debugBuild = true).load().dhuIdentity)
        assertEquals(false, marked.map["dhu_identity"])
    }

    @Test
    fun `a release does not migrate and writes no mark`() {
        val release = KeystoreBackedPrefsTest.FakePrefs()
        release.map["dhu_identity"] = false
        release.map["density"] = 200
        val store = SettingsStore(release, debugBuild = false)
        assertFalse(store.load().dhuIdentity)
        assertEquals("the stored value is not touched", false, release.map["dhu_identity"])
        assertFalse("no mark", release.map.containsKey("dhu_identity_on_0_5_0"))
        store.save(store.load())
        assertEquals(false, release.map["dhu_identity"])
        assertFalse("a release's save writes no mark", release.map.containsKey("dhu_identity_on_0_5_0"))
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
        assertTrue("a file with no key reads the default, on in the test build", SettingsStore(older, debugBuild = true).load().dhuIdentity)
        assertFalse("and a release does not use it", SettingsStore(older, debugBuild = false).load().dhuIdentityInUse(debugBuild = false))
    }

    @Test
    fun `the ride log says it, in the settings line and in a change`() {
        assertTrue("dhuIdentity=false" in SettingsInUse.line(off))
        assertTrue("dhuIdentity=true" in SettingsInUse.line(REauSettings()))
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
        for (folder in listOf("values", "values-pt", "values-es", "values-hi", "values-it", "values-th")) {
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
            "values" to listOf("outside the Play Store", "next connection", "unknown sources", "on by default in this test version"),
            "values-pt" to listOf("fora da Play Store", "próxima conexão", "fontes desconhecidas", "já vem ligado"),
            "values-es" to listOf("fuera de Play Store", "próxima conexión", "fuentes desconocidas", "ya viene activada"),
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
