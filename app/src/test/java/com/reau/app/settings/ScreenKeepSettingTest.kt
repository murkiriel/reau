package com.reau.app.settings

import com.reau.app.data.KeystoreBackedPrefsTest
import com.reau.app.ui.ExperimentalMark
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The one switch "Modo de bloqueio do REau" (a test of the 0.3.96 build, official since 0.4.1): its default depends on the phone's maker since 0.4.1 (on for the makers
 * of the list, as these tests' phone is; LockModeDefaultTest has the other makers), kept under a key of its own (what the 0.3.9x builds saved of the three earlier
 * choices is never read), logged, and in the settings screen in the three languages.
 */
class ScreenKeepSettingTest {
    /** The store of a phone of the makers' list (a Xiaomi, a realme...), where the mode comes on from the factory. */
    @Suppress("TestFunctionName") // reads as the constructor it stands for
    private fun SettingsStore(prefs: android.content.SharedPreferences) = SettingsStore(prefs, lockListed = { true })

    private fun string(folder: String, name: String) =
        Regex("""<string name="$name">(.*?)</string>""", RegexOption.DOT_MATCHES_ALL).find(File("src/main/res/$folder/strings.xml").readText())!!.groupValues[1]

    @Test
    fun `the switch comes on on a new install and with nothing stored`() {
        assertTrue(SettingsStore(KeystoreBackedPrefsTest.FakePrefs()).load().lockMode)
        assertTrue("sanitizing does not take it away either", REauSettings(lockMode = true).sanitized().lockMode)
        assertFalse("sanitizing does not take the rider's choice away", REauSettings(lockMode = false).sanitized().lockMode)
    }

    @Test
    fun `a phone that stored the other settings reads it on, and one that stored it off from before 0_3_100 gets it on once`() {
        val older = KeystoreBackedPrefsTest.FakePrefs().also { it.edit().putInt("density", 200).putInt("no_dash_stop_minutes", 5).apply() }
        assertTrue(SettingsStore(older).load().lockMode)
        // Every save before 0.3.100 wrote every key, so an off stored by the 0.3.96-0.3.99 builds cannot be told from a deliberate one: it is turned on, once.
        val stored = KeystoreBackedPrefsTest.FakePrefs()
        stored.edit().putInt("density", 200).putBoolean("lock_mode_on", false).apply()
        assertTrue(SettingsStore(stored).load().lockMode)
        assertEquals("written, not only read", true, stored.map["lock_mode_on"])
        assertEquals(true, stored.map["lock_mode_on_0_3_100"])
    }

    @Test
    fun `after the one turning on the rider's off is kept, on every load and every save`() {
        val prefs = KeystoreBackedPrefsTest.FakePrefs()
        prefs.edit().putInt("density", 200).putBoolean("lock_mode_on", false).apply()
        assertTrue(SettingsStore(prefs).load().lockMode)
        SettingsStore(prefs).save(REauSettings(lockMode = false))
        repeat(3) { assertFalse(SettingsStore(prefs).load().lockMode) }
        SettingsStore(prefs).save(REauSettings(lockMode = true))
        assertTrue(SettingsStore(prefs).load().lockMode)
    }

    @Test
    fun `a new install is not touched, and its first save carries the mark so its off is kept`() {
        val prefs = KeystoreBackedPrefsTest.FakePrefs()
        assertTrue(SettingsStore(prefs).load().lockMode)
        assertTrue("nothing written by a load of nothing", prefs.map.isEmpty())
        SettingsStore(prefs).save(REauSettings(lockMode = false))
        assertEquals(true, prefs.map["lock_mode_on_0_3_100"])
        assertFalse(SettingsStore(prefs).load().lockMode)
    }

    @Test
    fun `the comment says the default follows the maker, and the info texts say what it is for, the aim first`() {
        val source = File("src/main/java/com/reau/app/settings/REauSettings.kt").readText()
        val doc = source.substringBefore("val lockMode: Boolean = false,").substringAfterLast("/**")
        assertTrue(doc, "on for the makers of the list, off for the others; 0.3.100 had it on for all" in doc)
        assertTrue(string("values", "lock_mode_info").startsWith("Some phone brands close REau when the screen goes off, and the projection drops"))
        assertTrue(string("values-pt", "lock_mode_info").startsWith("Algumas marcas de celular fecham o REau quando a tela apaga, e a projeção cai"))
        assertTrue(string("values-es", "lock_mode_info").startsWith("Algunas marcas de teléfono cierran REau cuando la pantalla se apaga, y la proyección se cae"))
        assertTrue(string("values-hi", "lock_mode_info").startsWith("कुछ फ़ोन ब्रांड स्क्रीन बंद होने पर REau को बंद कर देते हैं और प्रोजेक्शन टूट जाता है"))
    }

    @Test
    fun `the rider's choice is kept`() {
        val prefs = KeystoreBackedPrefsTest.FakePrefs()
        SettingsStore(prefs).save(REauSettings(lockMode = true))
        assertTrue(SettingsStore(prefs).load().lockMode)
        SettingsStore(prefs).save(REauSettings(lockMode = false))
        assertFalse(SettingsStore(prefs).load().lockMode)
    }

    @Test
    fun `what the 0_3_9x builds saved of the earlier choices never turns it on, whatever it was`() {
        val prefs = KeystoreBackedPrefsTest.FakePrefs()
        for (key in listOf("screen_keep", "screen_keep_on", "screen_keep_lock_ui")) prefs.map[key] = true
        prefs.map["screen_keep_mode"] = "EVERY_60_S"
        prefs.map["lock_mode_on_0_3_100"] = true
        prefs.map["lock_mode_on"] = false
        assertFalse("the old trues do not hold it on over its own key", SettingsStore(prefs).load().lockMode)
        prefs.map["lock_mode_on"] = true
        assertTrue("only its own key does", SettingsStore(prefs).load().lockMode)
        val names = REauSettings::class.java.declaredFields.map { it.name }
        assertFalse("no field of the earlier choices is left", names.any { it.contains("screenKeep") })
    }

    @Test
    fun `the settings line of the ride log says the value and the change is said`() {
        assertTrue(" lockMode=true" in SettingsInUse.line(REauSettings(lockMode = true)))
        assertTrue("lockMode=false" in SettingsInUse.line(REauSettings(lockMode = false)))
        assertEquals(listOf("lockMode: true -> false"), REauSettings(lockMode = true).changesTo(REauSettings(lockMode = false)))
        assertTrue("lockMode" in SettingsInUse.LOGGED)
    }

    @Test
    fun `the group is in the settings screen with the one switch, and no selector or second switch`() {
        val group = File("src/main/java/com/reau/app/ui/SettingsScreenKeep.kt").readText()
        assertTrue("{ change(s.copy(lockMode = it)) }, \"lock_mode\"" in group)
        assertFalse("SegmentedRow" in group || "ScreenKeepMode" in group || "screenKeep" in group || "if (s.lockMode)" in group)
        assertEquals("one row", 1, Regex("""SwitchRow\(""").findAll(group).count())
        assertTrue("ScreenKeepGroup(settings, change)" in File("src/main/java/com/reau/app/ui/SettingsScreen.kt").readText())
        assertFalse(File("src/main/java/com/reau/app/settings/ScreenKeepMode.kt").exists())
    }

    @Test
    fun `the switch is no test any more, so its row is not red, and says what it does in a short line`() {
        assertEquals("Modo de bloqueio do REau", string("values-pt", "lock_mode_title"))
        assertFalse(ExperimentalMark.marks(string("values-pt", "lock_mode_title"), string("values-pt", "lock_mode_sub")))
        assertEquals(
            "Algumas marcas de celular fecham o REau com a tela apagada, e a projeção cai. Este modo mantém a tela ligada sem destravar o celular. Pode gastar mais bateria",
            string("values-pt", "lock_mode_sub"),
        )
        for ((folder, aim) in mapOf("values" to "the projection drops", "values-es" to "la proyección se cae", "values-hi" to "प्रोजेक्शन टूट जाता है", "values-it" to "la proiezione cade", "values-th" to "การฉายภาพหลุด", "values-de" to "die Projektion bricht ab", "values-fr" to "la projection se coupe", "values-in" to "proyeksi terputus", "values-ko" to "프로젝션이 끊깁니다")) {
            assertTrue("$folder says the aim in the short line", aim in string(folder, "lock_mode_sub"))
        }
    }

    @Test
    fun `every text of the function is in the three languages, and the texts of the old switches are gone`() {
        val names = listOf(
            "group_screen_keep", "lock_mode_title", "lock_mode_sub", "lock_mode_info", "screen_keep_lock_pause", "action_lock_screen",
        )
        for (folder in listOf("values", "values-pt", "values-es")) {
            for (name in names) assertTrue("$folder $name", string(folder, name).isNotBlank())
            val all = File("src/main/res/$folder/strings.xml").readText()
            // The two lines of the old screen over the lock screen (0.4.1: it is the lock screen now, with its own texts).
            for (gone in listOf("screen_keep_title", "screen_keep_sub", "screen_keep_info", "screen_keep_lock_ui", "screen_keep_mode", "screen_keep_lock_projecting", "screen_keep_lock_swipe")) {
                assertFalse("$folder $gone", gone in all)
            }
        }
        assertFalse("the Hindi file too", "screen_keep_lock_swipe" in File("src/main/res/values-hi/strings.xml").readText() || "screen_keep_lock_projecting" in File("src/main/res/values-hi/strings.xml").readText())
        assertTrue("the pause is in Hindi", string("values-hi", "screen_keep_lock_pause").isNotBlank())
        // 0.4.1: the seal of the lock screen follows the dash's state; the amber text exists in the four languages.
        assertEquals("Reconectando ao painel", string("values-pt", "lock_reconnecting"))
        for (folder in listOf("values", "values-pt", "values-es", "values-hi", "values-it", "values-th", "values-de", "values-fr", "values-in")) assertTrue("$folder lock_reconnecting", string(folder, "lock_reconnecting").isNotBlank())
        assertEquals("Apagar a tela nesta viagem", string("values-pt", "screen_keep_lock_pause"))
        assertEquals("Bloquear a tela", string("values-pt", "action_lock_screen"))
    }
}
