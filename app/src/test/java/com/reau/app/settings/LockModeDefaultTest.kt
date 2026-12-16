package com.reau.app.settings

import com.reau.app.data.KeystoreBackedPrefsTest.FakePrefs
import com.reau.app.ui.ExperimentalMark
import com.reau.app.ui.KeepAliveGuide
import com.reau.app.ui.KeepAliveGuide.Brand
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * REau's lock mode as an official feature (0.4.1): the list of makers, the default that depends on it, the choice a phone already made, and its place and name in
 * the settings (the first setting, no "(teste)", no red letters, in the four languages).
 */
class LockModeDefaultTest {
    @Test
    fun `the list is Xiaomi, Redmi, POCO, realme, OPPO, OnePlus, vivo, iQOO, Huawei and Honor, by the maker or the brand, whatever the case`() {
        val listed = listOf("Xiaomi", "Redmi", "POCO", "realme", "OPPO", "OnePlus", "vivo", "iQOO", "Huawei", "Honor")
        for (name in listed) {
            for (written in listOf(name, name.uppercase(), name.lowercase(), " $name ")) {
                assertTrue("maker $written", KeepAliveGuide.lockListed(KeepAliveGuide.brandOf(written, "generic")))
                assertTrue("brand $written", KeepAliveGuide.lockListed(KeepAliveGuide.brandOf("unknown", written)))
            }
        }
        for (name in listOf("samsung", "Samsung", "Google", "motorola", "Sony", "Nothing", "TCL", "", "Xiaomi Technology")) {
            assertFalse(name, KeepAliveGuide.lockListed(KeepAliveGuide.brandOf(name, name)))
        }
        assertFalse(KeepAliveGuide.lockListed(KeepAliveGuide.brandOf(null, null)))
        assertEquals("every family but the others", Brand.entries.toSet() - Brand.OTHER, Brand.entries.filter(KeepAliveGuide::lockListed).toSet())
    }

    @Test
    fun `a faked brand counts exactly as a real one, through the one place the brand is read`() {
        assertTrue(KeepAliveGuide.lockListed(KeepAliveGuide.brandFor("motorola", "motorola", "vivo")))
        assertFalse(KeepAliveGuide.lockListed(KeepAliveGuide.brandFor("motorola", "motorola", null)))
        val guide = File("src/main/java/com/reau/app/ui/KeepAliveGuide.kt").readText()
        assertTrue(guide, "fun lockListed(brand: Brand = current()): Boolean = brand != Brand.OTHER" in guide)
        val store = File("src/main/java/com/reau/app/settings/SettingsStore.kt").readText()
        assertTrue("the store asks the same question", "com.reau.app.ui.KeepAliveGuide.lockListed()" in store)
    }

    @Test
    fun `on a new install the mode comes on from the factory on the makers of the list, and off on the others`() {
        assertTrue(SettingsStore(FakePrefs(), lockListed = { true }).load().lockMode)
        assertFalse(SettingsStore(FakePrefs(), lockListed = { false }).load().lockMode)
        assertTrue(REauSettings.lockModeDefault(listed = true))
        assertFalse(REauSettings.lockModeDefault(listed = false))
        assertFalse("the value of the class itself is the one of a phone that is not of the list", REauSettings().lockMode)
    }

    @Test
    fun `a phone that already made its choice keeps it, on or off, whatever its maker`() {
        // Off on a Xiaomi: the rider turned it off.
        val off = FakePrefs()
        SettingsStore(off, lockListed = { true }).save(REauSettings(lockMode = false))
        assertFalse(SettingsStore(off, lockListed = { true }).load().lockMode)
        // On on a Motorola: the rider turned it on (or 0.3.100 did, when it was on for all).
        val on = FakePrefs()
        SettingsStore(on, lockListed = { false }).save(REauSettings(lockMode = true))
        assertTrue(SettingsStore(on, lockListed = { false }).load().lockMode)
        // The 0.3.100's own mark: wherever it is, the value is the rider's.
        val pilot = FakePrefs().also { it.edit().putInt("density", 200).putBoolean("lock_mode_on", false).putBoolean("lock_mode_on_0_3_100", true).apply() }
        assertFalse(SettingsStore(pilot, lockListed = { true }).load().lockMode)
    }

    @Test
    fun `a phone with settings of a build before the choice existed gets its maker's default once, and keeps what the rider does after`() {
        // 0.3.0: settings stored, no key of the lock mode at all.
        val old = FakePrefs().also { it.edit().putInt("density", 200).apply() }
        assertTrue(SettingsStore(old, lockListed = { true }).load().lockMode)
        assertEquals(true, old.map["lock_mode_on_0_3_100"])
        val other = FakePrefs().also { it.edit().putInt("density", 200).apply() }
        assertFalse(SettingsStore(other, lockListed = { false }).load().lockMode)
        // 0.3.96 to 0.3.99: `false` written by every save, never chosen.
        val never = FakePrefs().also { it.edit().putInt("density", 200).putBoolean("lock_mode_on", false).apply() }
        assertTrue(SettingsStore(never, lockListed = { true }).load().lockMode)
        // From then on the rider's own off stays off.
        SettingsStore(never, lockListed = { true }).save(SettingsStore(never, lockListed = { true }).load().copy(lockMode = false))
        assertFalse(SettingsStore(never, lockListed = { true }).load().lockMode)
    }

    private fun string(folder: String, name: String) =
        Regex("""<string name="$name">(.*?)</string>""", RegexOption.DOT_MATCHES_ALL).find(File("src/main/res/$folder/strings.xml").readText())!!.groupValues[1]

    @Test
    fun `it is the first setting of the screen, after the section Experimental of the debug build`() {
        val screen = File("src/main/java/com/reau/app/ui/SettingsScreen.kt").readText().substringAfter("NowStrip(pod)").substringBefore("SnackbarHost(")
        val groups = Regex("""->\s+(\w+Group)\(""").findAll(screen).map { it.groupValues[1] }.toList()
        // 03/12/2026: the section Experimental is above it, and it draws nothing in a release (ExperimentalSectionTest); in every build the lock mode is the first setting.
        // 11/12/2026: the selector of the panel's type (the Dev build's, nothing in a release) is above the section Experimental, so it is the first group.
        assertEquals("PanelTypeGroup", groups.first())
        assertEquals("ExperimentalGroup", groups[1])
        assertEquals("and it is there once", 1, groups.count { it == "ScreenKeepGroup" })
        assertEquals(listOf("PanelTypeGroup", "ExperimentalGroup", "ScreenKeepGroup", "LanguageGroup", "MapGroup", "OnDashGroup"), groups.take(6))
    }

    @Test
    fun `its name lost the test mark in the four languages and its row is not red any more`() {
        assertEquals("Modo de bloqueio do REau", string("values-pt", "lock_mode_title"))
        assertEquals("REau lock mode", string("values", "lock_mode_title"))
        assertEquals("Modo de bloqueo de REau", string("values-es", "lock_mode_title"))
        assertEquals("REau लॉक मोड", string("values-hi", "lock_mode_title"))
        for (folder in listOf("values", "values-pt", "values-es", "values-hi", "values-it", "values-th", "values-de", "values-fr", "values-in")) {
            val title = string(folder, "lock_mode_title")
            assertFalse("$folder: $title", "(" in title || "teste" in title.lowercase() || "test" in title.lowercase() || "prueba" in title || "परीक्षण" in title)
            assertFalse("$folder: not red", ExperimentalMark.marks(title, string(folder, "lock_mode_sub")))
            assertFalse("$folder: the long text does not call it a test either", listOf("É um teste", "It is a test", "Es una prueba", "यह एक परीक्षण है").any { it in string(folder, "lock_mode_info") })
        }
    }
}
