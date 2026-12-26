package com.reau.app.settings

import com.reau.app.dash.DashConfig
import com.reau.app.dash.DashSession
import com.reau.app.data.KeystoreBackedPrefsTest
import com.reau.app.ui.SettingsSection
import com.reau.app.ui.advancedRows
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The three switches that became native on 16/12/2026 (the owner's decision), in every build and with no setting: "Entrada rápida no modo mapa" (the pauses of the nav mode's entry are 100 ms each),
 * "Aparecer como o emulador do Google" and "Anunciar como moto" (what the head unit tells Android Auto). On 18/12/2026 the identity became a choice again, with a NEW key and name ("Apresentar-se como Desktop Head Unit do Google",
 * [REauSettings.googleHeadUnit], key `present_as_google_head_unit`): REau's own by default (REauIdentityTest) or Google's (GoogleMotorcycleAnnouncementTest); the old names and keys stay gone, and a save still removes the old keys. No field of [REauSettings], no key read by the store (a save removes
 * the keys the older builds left), no line of the ride log's settings, no row and no group on the settings screen, no text in any language. And the video pace of 16/12/2026: REau 6/4, Original 4/2.
 */
class NativeSettingsTest {
    private fun main(path: String) = File("src/main/java/com/reau/app/$path").readText()

    private val folders = listOf("values", "values-pt", "values-es", "values-it", "values-hi", "values-th", "values-de", "values-fr", "values-in", "values-ko")

    private val goneNames = listOf("fastNavEntry", "dhuIdentity", "announceMotorcycle")

    private fun mainSources(): List<File> = File("src/main").walkTopDown().filter { it.isFile && (it.extension == "kt" || it.extension == "xml") }.toList()

    @Test
    fun `the settings have no field and no in-use answer for the three, and the ride log's line does not name them`() {
        val fields = REauSettings::class.java.declaredFields.map { it.name }
        val methods = REauSettings::class.java.declaredMethods.map { it.name }
        for (gone in goneNames) {
            assertFalse(gone, gone in fields)
            assertFalse(gone, methods.any { it.startsWith(gone) || it.startsWith("get${gone.replaceFirstChar(Char::uppercase)}") })
            assertFalse(gone, gone in SettingsInUse.LOGGED || gone in SettingsInUse.NOT_LOGGED)
            assertFalse(gone, "$gone=" in SettingsInUse.line(REauSettings()))
        }
        assertFalse("aaConfigOf (the build's answer for the identity) is gone", "aaConfigOf" in methods)
    }

    @Test
    fun `a save removes the keys the older builds stored for them, and nothing reads them`() {
        val old = mapOf("fast_nav_entry_on" to false, "fast_nav_entry" to false, "dhu_identity" to false, "dhu_identity_on_0_5_0" to true, "announce_motorcycle" to false)
        val prefs = KeystoreBackedPrefsTest.FakePrefs().also { p ->
            p.edit().putInt("density", 200).apply()
            old.forEach { (key, value) -> p.edit().putBoolean(key, value).apply() }
        }
        val clean = KeystoreBackedPrefsTest.FakePrefs().also { it.edit().putInt("density", 200).apply() }
        assertEquals("what an older phone stored for them says nothing to the settings", SettingsStore(clean).load(), SettingsStore(prefs).load())
        SettingsStore(prefs).save(SettingsStore(prefs).load())
        for (key in old.keys) assertFalse("$key is still stored", prefs.map.containsKey(key))
        // and a new save never writes them back
        SettingsStore(prefs).save(REauSettings())
        for (key in old.keys) assertFalse("$key written again", prefs.map.containsKey(key))
    }

    @Test
    fun `no source of the app names a field, a key, a tag or a text of the three, but the store's list of the keys it removes`() {
        val names = listOf("fastNavEntry", "FastNavEntry", "dhuIdentity", "DhuIdentity", "announceMotorcycle", "announce_motorcycle", "fast_nav_entry", "dhu_identity", "group_aa_head_unit", "AndroidAutoGroup")
        for (f in mainSources()) {
            val body = f.readText().let { if (f.name == "SettingsStore.kt") it.lines().filterNot { line -> "OLD_KEY_" in line }.joinToString("\n") else it }
            for (name in names) assertFalse("${f.path} names $name", name in body)
        }
        assertFalse(File("src/main/java/com/reau/app/ui/SettingsAndroidAuto.kt").exists())
    }

    @Test
    fun `the settings screen has no Android Auto group and the group Avançado has no row of the three, its identity row has a new name`() {
        assertEquals(emptyList<String>(), SettingsSection.entries.map { it.name }.filter { "ANDROID_AUTO" in it })
        val tags = advancedRows(REauSettings(), {}, debugBuild = true).map { it.tag }
        val ten = listOf(
            "present_as_google_head_unit", "android_auto_vehicle", "auto_crop", "bar_map", "stronger_video", "contain_big_frames", "raised_dash_limits",
            "resume_after_kill", "quiet_reaction", "react_stalled_output",
        )
        assertEquals(ten + Advanced.TRIALS, tags)
        assertTrue("the new switch has a name of its own, not the old ones", tags.none { it in listOf("dhu_identity", "dhu_identity_on_0_5_0", "announce_motorcycle", "fast_nav_entry") })
        assertFalse(main("ui/SettingsScreen.kt").contains("AndroidAuto"))
    }

    @Test
    fun `no text of them is left in any language, and the group's title either`() {
        val names = listOf(
            "fast_nav_entry_title", "fast_nav_entry_sub", "fast_nav_entry", "dhu_identity_title", "dhu_identity_sub", "dhu_identity",
            "announce_motorcycle_title", "announce_motorcycle_sub", "group_aa_head_unit",
        )
        for (folder in folders) {
            val xml = File("src/main/res/$folder/strings.xml").readText()
            for (name in names) assertFalse("$folder still has $name", xml.contains("name=\"$name\""))
        }
        for (xml in File("src/debug/res").walkTopDown().filter { it.isFile && it.extension == "xml" }.map { it.readText() }) {
            for (name in names) assertFalse(name, xml.contains("name=\"$name\""))
        }
    }

    @Test
    fun `the nav mode's entry always pauses 100 ms after each of its four cards, and says so in the ride log`() {
        assertEquals(listOf(100L, 100L, 100L, 100L), DashSession.navEntryPausesMs())
        assertEquals(400L, DashSession.navEntryPausesMs().sum())
        assertEquals("nav entry: fast (4×100 ms)", DashSession.NAV_ENTRY_LINE)
        val session = main("dash/DashSession.kt")
        assertTrue(session, "com.reau.app.data.RideDiagnostics.log(\"session\", if (pace == NavEntryPace.Pace.QUICK) NAV_ENTRY_LINE else NAV_ENTRY_OLD_LINE)" in session)
        assertTrue(session, "for (pause in navEntryPausesMs(pace)) {" in session)
        assertFalse("no switch is read", session.contains("fastNavEntry"))
        assertFalse(main("service/LiveSides.kt").contains("fastNavEntry"))
    }

    @Test
    fun `the video pace of 16-12-2026 - REau runs A at 6 and B at 4, the Original A at 4 and B at 2, and the log says it`() {
        assertEquals(listOf(6, 4), listOf(VideoPace.REAU.fullFps, VideoPace.REAU.reducedFps))
        assertEquals(listOf(4, 2), listOf(VideoPace.ORIGINAL.fullFps, VideoPace.ORIGINAL.reducedFps))
        assertEquals(listOf(6, 4), listOf(DashConfig.PROFILE_FULL_FPS, DashConfig.PROFILE_REDUCED_FPS))
        assertEquals("video pace: REAU (A 6 fps / B 4 fps)", VideoPace.REAU.logLine())
        assertEquals("video pace: ORIGINAL (A 4 fps / B 2 fps)", VideoPace.ORIGINAL.logLine())
        // the screens' light pace is A's, as it was
        assertEquals(6, VideoPace.REAU.lightScreenFps)
    }
}
