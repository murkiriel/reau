package com.reau.app.settings

import com.reau.app.data.KeystoreBackedPrefsTest
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The keys of the group "Avançado" (the owner's decision of 18/12/2026) and how a build starts them: the Dev build ON, all three; a release OFF, and only
 * one of them shown ([Advanced.RELEASE_SHOWN], with the automatic crop's, which is on everywhere); the two that a release hides are off whatever a file
 * stored, and the one it shows follows the rider's choice. What the stored value of someone who already chose is kept, and the identity's key is a new one.
 */
class AdvancedDefaultsTest {
    private fun two(s: REauSettings) = listOf(s.googleHeadUnit, s.resumeAfterKill)

    private val names = listOf("googleHeadUnit", "resumeAfterKill")

    private fun prefs(vararg stored: Pair<String, Boolean>) = KeystoreBackedPrefsTest.FakePrefs().also { p -> stored.forEach { (k, v) -> p.edit().putBoolean(k, v).apply() } }

    @Test
    fun `the Dev build starts the two on and a release starts the two off`() {
        assertEquals(List(2) { true }, two(REauSettings.defaultsOf(debugBuild = true)))
        assertEquals(List(2) { false }, two(REauSettings.defaultsOf(debugBuild = false)))
        assertTrue(Advanced.onByDefault(debugBuild = true))
        assertFalse(Advanced.onByDefault(debugBuild = false))
        assertEquals("the tests run on the debug variant, whose own start is the Dev build's", List(2) { com.reau.app.BuildConfig.DEBUG }, two(REauSettings()))
        // and a file with no key reads the build's start
        assertEquals(List(2) { true }, two(SettingsStore(prefs(), debugBuild = true).load()))
        assertEquals(List(2) { false }, two(SettingsStore(prefs(), debugBuild = false).load()))
    }

    @Test
    fun `the identity's key is a new one, and nothing the old switch stored turns it on or off`() {
        val old = prefs("dhu_identity" to true, "dhu_identity_on_0_5_0" to true, "announce_motorcycle" to true)
        assertFalse("a release that had the old switch on starts with the new one off", SettingsStore(old, debugBuild = false).load().googleHeadUnit)
        val offOld = prefs("dhu_identity" to false, "dhu_identity_on_0_5_0" to false)
        assertTrue("the Dev build starts the new key on whatever the old one said", SettingsStore(offOld, debugBuild = true).load().googleHeadUnit)
        SettingsStore(old, debugBuild = false).save(SettingsStore(old, debugBuild = false).load())
        for (key in listOf("dhu_identity", "dhu_identity_on_0_5_0", "announce_motorcycle")) assertFalse("$key is still stored", old.map.containsKey(key))
        assertEquals(false, old.map["present_as_google_head_unit"])
        assertEquals("present_as_google_head_unit", Advanced.GOOGLE_HEAD_UNIT)
    }

    @Test
    fun `whoever already chose keeps the choice, in both builds`() {
        val dev = prefs("present_as_google_head_unit" to false, "resume_after_kill" to false)
        val devLoaded = SettingsStore(dev, debugBuild = true).load()
        assertEquals(listOf(false, false), listOf(devLoaded.googleHeadUnit, devLoaded.resumeAfterKill))
        assertTrue("a key never stored reads the build's start", SettingsStore(prefs("present_as_google_head_unit" to false), debugBuild = true).load().resumeAfterKill)
        val release = prefs("present_as_google_head_unit" to true)
        val loaded = SettingsStore(release, debugBuild = false).load()
        assertTrue("a release follows the one shown", loaded.googleHeadUnit)
        assertTrue(loaded.aaConfig.googleHeadUnit)
        SettingsStore(release, debugBuild = false).save(loaded)
        assertEquals(true, release.map["present_as_google_head_unit"])
    }

    @Test
    fun `the two a release hides are always off there, whatever a file stored, and it reads, logs and stores them off`() {
        val stored = prefs("resume_after_kill" to true, "quiet_reaction_chosen" to true)
        val loaded = SettingsStore(stored, debugBuild = false).load()
        assertEquals(listOf(false, false), listOf(loaded.resumeAfterKill, loaded.quietReaction))
        val on = REauSettings.defaultsOf(debugBuild = true).copy(quietReaction = true)
        assertEquals(listOf(false, false), listOf(on.resumeAfterKillInUse(debugBuild = false), on.quietReactionInUse(debugBuild = false)))
        assertEquals(listOf(true, true), listOf(on.resumeAfterKillInUse(debugBuild = true), on.quietReactionInUse(debugBuild = true)))
        val clean = on.sanitized(debugBuild = false)
        assertEquals(listOf(false, false), listOf(clean.resumeAfterKill, clean.quietReaction))
        val saved = prefs()
        SettingsStore(saved, debugBuild = false).save(on)
        assertEquals(listOf(false, false), listOf("resume_after_kill", "quiet_reaction_chosen").map { saved.map[it] })
        // the one it shows is the rider's, also through sanitized
        assertTrue(on.sanitized(debugBuild = false).googleHeadUnit)
        assertFalse(REauSettings(googleHeadUnit = false).sanitized(debugBuild = false).googleHeadUnit)
    }

    @Test
    fun `a release shows two keys and the standard trial, and the Dev build those, three more and the other trials`() {
        assertEquals(listOf("present_as_google_head_unit", "android_auto_vehicle", "trial_picture_sooner"), Advanced.shown(debugBuild = false))
        assertEquals(5 + Advanced.TRIALS.size, Advanced.shown(debugBuild = true).size)
        assertEquals(10, Advanced.TRIALS.size)
        assertEquals(Advanced.shown(debugBuild = false).take(2), Advanced.shown(debugBuild = true).take(2))
        assertEquals(setOf("resume_after_kill", "quiet_reaction", "key_insist") + Advanced.TRIALS - "trial_picture_sooner", Advanced.ALL.toSet() - Advanced.RELEASE_SHOWN.toSet())
    }

    @Test
    fun `the field defaults and the in-use answers are written from the group's one rule`() {
        val source = File("src/main/java/com/reau/app/settings/REauSettings.kt").readText()
        for (name in names) assertTrue(name, Regex("""val $name: Boolean = Advanced\.onByDefault\(\),""").containsMatchIn(source))
        assertTrue(source, "fun resumeAfterKillInUse(debugBuild: Boolean = com.reau.app.BuildConfig.DEBUG): Boolean = debugBuild && resumeAfterKill" in source)
        assertTrue(source, "fun quietReactionInUse(debugBuild: Boolean = com.reau.app.BuildConfig.DEBUG): Boolean = debugBuild && quietReaction" in source)
        assertTrue(source, "googleHeadUnit = googleHeadUnit," in source.substringAfter("val aaConfig: AaConfig get()"))
    }
}
