package com.reau.app.settings

import com.reau.app.dash.DashSession
import com.reau.app.data.KeystoreBackedPrefsTest
import com.reau.app.ui.experimentalRows
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * "Entrada rápida no modo mapa" (the owner's request of 09/12/2026): an experiment of the test build only, on by default since 10/12/2026 (the store keeps it under a new key, "fast_nav_entry_on", so the off every older save wrote under "fast_nav_entry" is not read as a choice). On, the four route cards of the nav mode's entry are
 * followed by 100 ms pauses each (4×100) instead of 100/500/500/500, about 1.2 s less per connection; off, the sequence is exactly the usual one. A release never has it. It counts from
 * the next connection (the entry reads it each time), so the row has no "now" chip, and the ride log says which sequence a connection used.
 */
class FastNavEntrySettingTest {
    private val on = REauSettings(fastNavEntry = true)
    private val off = REauSettings(fastNavEntry = false)

    @Test
    fun `it is on by default, in the settings and with nothing stored, and the rider's choice is kept in the test build`() {
        assertTrue(REauSettings().fastNavEntry)
        assertTrue(SettingsStore(KeystoreBackedPrefsTest.FakePrefs()).load().fastNavEntry)
        assertTrue(REauSettings().sanitized(debugBuild = true).fastNavEntry)
        assertFalse(off.sanitized(debugBuild = true).fastNavEntry)
        assertTrue(on.fastNavEntryInUse(debugBuild = true))
        assertTrue(REauSettings().fastNavEntryInUse(debugBuild = true))
        assertFalse(off.fastNavEntryInUse(debugBuild = true))
    }

    @Test
    fun `a release never has it, whatever is stored or the default is, and reads, logs and stores it off`() {
        assertFalse("the default is on, and still a release does not use it", REauSettings().fastNavEntryInUse(debugBuild = false))
        assertFalse(on.fastNavEntryInUse(debugBuild = false))
        assertFalse(off.fastNavEntryInUse(debugBuild = false))
        assertFalse(REauSettings().sanitized(debugBuild = false).fastNavEntry)
        assertFalse(on.sanitized(debugBuild = false).fastNavEntry)
        val stored = KeystoreBackedPrefsTest.FakePrefs().also { it.edit().putBoolean("fast_nav_entry_on", true).apply() }
        assertTrue("a file a test build wrote says on", SettingsStore(stored).load().fastNavEntry)
        assertFalse("and a release does not use it", SettingsStore(stored).load().fastNavEntryInUse(debugBuild = false))
        val empty = KeystoreBackedPrefsTest.FakePrefs()
        assertFalse("nor with nothing stored, where the default is on", SettingsStore(empty).load().fastNavEntryInUse(debugBuild = false))
        SettingsStore(empty).save(REauSettings().sanitized(debugBuild = false))
        assertEquals("a release stores it off", false, empty.map["fast_nav_entry_on"])
        assertTrue(
            "the only source of the in-use answer is the build and the switch",
            File("src/main/java/com/reau/app/settings/REauSettings.kt").readText()
                .contains("fun fastNavEntryInUse(debugBuild: Boolean = com.reau.app.BuildConfig.DEBUG): Boolean = debugBuild && fastNavEntry"),
        )
    }

    @Test
    fun `the choice is stored under its own key and read back, and an off of the old key is no choice`() {
        val prefs = KeystoreBackedPrefsTest.FakePrefs()
        SettingsStore(prefs).save(on)
        assertEquals(true, prefs.map["fast_nav_entry_on"])
        assertTrue(SettingsStore(prefs).load().fastNavEntry)
        SettingsStore(prefs).save(off)
        assertEquals(false, prefs.map["fast_nav_entry_on"])
        assertFalse(SettingsStore(prefs).load().fastNavEntry)
        val older = KeystoreBackedPrefsTest.FakePrefs().also { it.edit().putInt("density", 200).apply() }
        assertTrue("a file with no key reads the default, on", SettingsStore(older).load().fastNavEntry)
    }

    @Test
    fun `the move to on by default - an off stored under the old key reads as on once, and a later off stays off`() {
        // What an installed test build has: every save wrote the old key, off included.
        val prefs = KeystoreBackedPrefsTest.FakePrefs().also { it.edit().putBoolean("fast_nav_entry", false).putInt("density", 200).apply() }
        assertTrue("the old off is not read", SettingsStore(prefs).load().fastNavEntry)
        // The save that follows (any change of the settings) moves the file to the new key and takes the old one away.
        SettingsStore(prefs).save(SettingsStore(prefs).load())
        assertFalse("the old key is gone", prefs.map.containsKey("fast_nav_entry"))
        assertEquals(true, prefs.map["fast_nav_entry_on"])
        assertTrue(SettingsStore(prefs).load().fastNavEntry)
        // The rider turns it off: from then on it is his choice and stays.
        SettingsStore(prefs).save(SettingsStore(prefs).load().copy(fastNavEntry = false))
        assertEquals(false, prefs.map["fast_nav_entry_on"])
        assertFalse(SettingsStore(prefs).load().fastNavEntry)
        SettingsStore(prefs).save(SettingsStore(prefs).load().copy(density = 220))
        assertFalse("a later save keeps the off", SettingsStore(prefs).load().fastNavEntry)
        assertFalse(prefs.map.containsKey("fast_nav_entry"))
        // An old on is the same as the default.
        val onBefore = KeystoreBackedPrefsTest.FakePrefs().also { it.edit().putBoolean("fast_nav_entry", true).apply() }
        assertTrue(SettingsStore(onBefore).load().fastNavEntry)
        // The store's key is the new one and the old one is only ever removed.
        val store = File("src/main/java/com/reau/app/settings/SettingsStore.kt").readText()
        assertTrue(store, "private const val KEY_FAST_NAV_ENTRY = \"fast_nav_entry_on\"" in store)
        assertTrue(store, "remove(OLD_KEY_FAST_NAV_ENTRY)" in store)
    }

    @Test
    fun `the pauses - off, 100 500 500 500 as always, on, 100 each`() {
        assertEquals(listOf(100L, 500L, 500L, 500L), DashSession.navEntryPausesMs(fast = false))
        assertEquals(listOf(100L, 100L, 100L, 100L), DashSession.navEntryPausesMs(fast = true))
        assertEquals(1_600L, DashSession.navEntryPausesMs(fast = false).sum())
        assertEquals(400L, DashSession.navEntryPausesMs(fast = true).sum())
    }

    @Test
    fun `the ride log says which sequence the connection used, in the settings line, in a change and in the entry's own line`() {
        assertTrue("fastNavEntry=false" in SettingsInUse.line(off))
        assertTrue("fastNavEntry=true" in SettingsInUse.line(on))
        assertEquals(listOf("fastNavEntry: false -> true"), off.changesTo(on))
        assertTrue("fastNavEntry" in SettingsInUse.LOGGED)
        assertEquals("nav entry: fast (4×100 ms)", DashSession.navEntryLine(fast = true))
        assertEquals("nav entry: normal (100/500/500/500 ms)", DashSession.navEntryLine(fast = false))
        val session = File("src/main/java/com/reau/app/dash/DashSession.kt").readText().substringAfter("private suspend fun enterNavMode(").substringBefore("Log.i(TAG, \"Nav mode kick sent\")")
        assertTrue(session, "RideDiagnostics.log(\"session\", navEntryLine(fast))" in session)
        assertTrue(session, "val fast = runCatching { fastNavEntry() }.getOrDefault(false)" in session)
    }

    @Test
    fun `the session reads the switch from the live settings at each connection, a release's answer included`() {
        val sides = File("src/main/java/com/reau/app/service/LiveSides.kt").readText()
        assertTrue(sides, "session.fastNavEntry = { tuned?.fastNavEntryInUse() == true }" in sides)
        assertFalse("the session's default is off, until the live settings are wired in", DashSession(kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined)).fastNavEntry())
    }

    @Test
    fun `the row is in the section of the test build and not in a release's, with no chip, in four languages`() {
        assertEquals(7, experimentalRows(REauSettings(), {}, debugBuild = true).size)
        assertEquals(0, experimentalRows(REauSettings(), {}, debugBuild = false).size)
        val row = File("src/main/java/com/reau/app/ui/SettingsNoDashStop.kt").readText().substringAfter("internal fun FastNavEntry(").substringBefore("\n}\n")
        assertTrue(row, "R.string.fast_nav_entry_title, R.string.fast_nav_entry_sub, R.string.fast_nav_entry, s.fastNavEntry, \"fast_nav_entry\"" in row)
        assertFalse("it counts from the next connection: no chip", "now = true" in row)
        assertTrue(row, "change(s.copy(fastNavEntry = it))" in row)
        val titles = mapOf(
            "values" to "Faster map-mode entry (experimental)", "values-pt" to "Entrada rápida no modo mapa (experimental)", "values-es" to "Entrada rápida al modo mapa (experimental)",
        )
        for (folder in listOf("values", "values-pt", "values-es", "values-hi", "values-it", "values-th")) {
            val xml = File("src/main/res/$folder/strings.xml").readText()
            for (name in listOf("fast_nav_entry_title", "fast_nav_entry_sub", "fast_nav_entry")) {
                assertTrue("$folder/$name", Regex("""<string name="$name">[^<]+</string>""").containsMatchIn(xml))
            }
            titles[folder]?.let { assertTrue(folder, "<string name=\"fast_nav_entry_title\">$it</string>" in xml) }
        }
        val pt = File("src/main/res/values-pt/strings.xml").readText()
        assertTrue(pt, "Encurta as pausas da entrada no modo mapa a cada conexão (cerca de 1,2 s mais rápido). Se o painel não entrar no mapa, desligue</string>" in pt)
    }

    @Test
    fun `the (i) says the risk, a dash that does not process the cards in time, and no maker's name`() {
        val said = mapOf("values" to "no map or no route", "values-pt" to "sem o mapa ou sem a rota", "values-es" to "sin el mapa o sin la ruta")
        for ((folder, phrase) in said) {
            val xml = File("src/main/res/$folder/strings.xml").readText()
            val long = Regex("""<string name="fast_nav_entry">(.*?)</string>""").find(xml)!!.groupValues[1]
            assertTrue("$folder: $long", phrase in long)
            assertFalse(folder, long.contains("official", ignoreCase = true) || long.contains("oficial", ignoreCase = true) || long.contains("original", ignoreCase = true))
        }
    }
}
