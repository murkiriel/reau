package com.reau.app.settings

import com.reau.app.data.KeystoreBackedPrefsTest
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The keys of the group "Avançado" (the owner's decision of 18/12/2026) and how a build starts them: the Dev build ON, all five; a release OFF (but the stronger video, on in every build since 25/12/2026), and only
 * three of them shown ([Advanced.RELEASE_SHOWN], with the automatic crop's, which is on everywhere); the three that a release hides are off whatever a file
 * stored, and the three it shows follow the rider's choice. What the stored value of someone who already chose is kept, and the identity's key is a new one.
 */
class AdvancedDefaultsTest {
    private fun five(s: REauSettings) = listOf(s.googleHeadUnit, s.containBigFrames, s.resumeAfterKill, s.quietReaction, s.reactToStalledOutput)

    private val names = listOf("googleHeadUnit", "containBigFrames", "resumeAfterKill", "quietReaction", "reactToStalledOutput")

    private fun prefs(vararg stored: Pair<String, Boolean>) = KeystoreBackedPrefsTest.FakePrefs().also { p -> stored.forEach { (k, v) -> p.edit().putBoolean(k, v).apply() } }

    @Test
    fun `the Dev build starts all five on and a release starts all five off - the stronger video is on in both`() {
        assertEquals(List(5) { true }, five(REauSettings.defaultsOf(debugBuild = true)))
        assertEquals(List(5) { false }, five(REauSettings.defaultsOf(debugBuild = false)))
        assertTrue(Advanced.onByDefault(debugBuild = true))
        assertFalse(Advanced.onByDefault(debugBuild = false))
        assertEquals("the tests run on the debug variant, whose own start is the Dev build's", List(5) { com.reau.app.BuildConfig.DEBUG }, five(REauSettings()))
        // and a file with no key reads the build's start
        assertEquals(List(5) { true }, five(SettingsStore(prefs(), debugBuild = true).load()))
        assertEquals(List(5) { false }, five(SettingsStore(prefs(), debugBuild = false).load()))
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
        val dev = prefs("stronger_video_default_on" to false, "contain_big_frames" to false, "present_as_google_head_unit" to false, "resume_after_kill" to false)
        val devLoaded = SettingsStore(dev, debugBuild = true).load()
        assertEquals(listOf(false, false, false, false), listOf(devLoaded.strongerVideo, devLoaded.containBigFrames, devLoaded.googleHeadUnit, devLoaded.resumeAfterKill))
        assertTrue("a key never stored starts on", devLoaded.quietReaction && devLoaded.reactToStalledOutput)
        val release = prefs("stronger_video_default_on" to true, "contain_big_frames" to true, "present_as_google_head_unit" to true)
        val loaded = SettingsStore(release, debugBuild = false).load()
        assertEquals("a release follows the three shown", listOf(true, true, true), listOf(loaded.strongerVideo, loaded.containBigFrames, loaded.googleHeadUnit))
        assertTrue(loaded.strongerVideoInUse() && loaded.containBigFramesInUse() && loaded.aaConfig.googleHeadUnit)
        SettingsStore(release, debugBuild = false).save(loaded)
        assertEquals(listOf(true, true, true), listOf("stronger_video_default_on", "contain_big_frames", "present_as_google_head_unit").map { release.map[it] })
    }

    @Test
    fun `the three a release hides are always off there, whatever a file stored, and it reads, logs and stores them off`() {
        val stored = prefs("resume_after_kill" to true, "quiet_reaction" to true, "react_stalled_output" to true)
        val loaded = SettingsStore(stored, debugBuild = false).load()
        assertEquals(listOf(false, false, false), listOf(loaded.resumeAfterKill, loaded.quietReaction, loaded.reactToStalledOutput))
        val on = REauSettings.defaultsOf(debugBuild = true)
        assertEquals(listOf(false, false, false), listOf(on.resumeAfterKillInUse(debugBuild = false), on.quietReactionInUse(debugBuild = false), on.stalledOutputReactionInUse(debugBuild = false)))
        assertEquals(listOf(true, true, true), listOf(on.resumeAfterKillInUse(debugBuild = true), on.quietReactionInUse(debugBuild = true), on.stalledOutputReactionInUse(debugBuild = true)))
        val clean = on.sanitized(debugBuild = false)
        assertEquals(listOf(false, false, false), listOf(clean.resumeAfterKill, clean.quietReaction, clean.reactToStalledOutput))
        val saved = prefs()
        SettingsStore(saved, debugBuild = false).save(on)
        assertEquals(listOf(false, false, false), listOf("resume_after_kill", "quiet_reaction", "react_stalled_output").map { saved.map[it] })
        // the three it shows are the rider's, also through sanitized
        assertEquals(listOf(true, true, true), on.sanitized(debugBuild = false).let { listOf(it.googleHeadUnit, it.strongerVideo, it.containBigFrames) })
        assertEquals(listOf(false, false, false), REauSettings(googleHeadUnit = false, strongerVideo = false, containBigFrames = false).sanitized(debugBuild = false).let { listOf(it.googleHeadUnit, it.strongerVideo, it.containBigFrames) })
    }

    @Test
    fun `a release shows six keys and the Dev build those, four more and the trials, and the six the release shows are the first six`() {
        assertEquals(listOf("present_as_google_head_unit", "android_auto_vehicle", "auto_crop", "bar_map", "stronger_video", "contain_big_frames"), Advanced.shown(debugBuild = false))
        assertEquals(10 + Advanced.TRIALS.size, Advanced.shown(debugBuild = true).size)
        assertEquals(9, Advanced.TRIALS.size)
        assertEquals(Advanced.shown(debugBuild = false), Advanced.shown(debugBuild = true).take(6))
        assertEquals(setOf("raised_dash_limits", "resume_after_kill", "quiet_reaction", "react_stalled_output") + Advanced.TRIALS, Advanced.ALL.toSet() - Advanced.RELEASE_SHOWN.toSet())
    }

    @Test
    fun `the field defaults and the in-use answers are written from the group's one rule`() {
        val source = File("src/main/java/com/reau/app/settings/REauSettings.kt").readText()
        for (name in names) assertTrue(name, Regex("""val $name: Boolean = Advanced\.onByDefault\(\),""").containsMatchIn(source))
        assertTrue(source, "fun resumeAfterKillInUse(debugBuild: Boolean = com.reau.app.BuildConfig.DEBUG): Boolean = debugBuild && resumeAfterKill" in source)
        assertTrue(source, "fun quietReactionInUse(debugBuild: Boolean = com.reau.app.BuildConfig.DEBUG): Boolean = debugBuild && quietReaction" in source)
        assertTrue(source, "fun stalledOutputReactionInUse(debugBuild: Boolean = com.reau.app.BuildConfig.DEBUG): Boolean = debugBuild && reactToStalledOutput" in source)
        assertTrue(source, "googleHeadUnit = googleHeadUnit," in source.substringAfter("val aaConfig: AaConfig get()"))
    }

    @Test
    fun `the two video keys are the rider's choice in every build, with no debug build asked for`() {
        // The tests run on the debug variant, where a gate on the build would still answer as the choice: so the gate is held in the source and in the signature.
        val source = File("src/main/java/com/reau/app/settings/REauSettings.kt").readText()
        assertTrue(source, "fun strongerVideoInUse(): Boolean = strongerVideo\n" in source)
        assertTrue(source, "fun containBigFramesInUse(): Boolean = containBigFrames\n" in source)
        for (name in listOf("strongerVideoInUse", "containBigFramesInUse")) {
            val methods = REauSettings::class.java.declaredMethods.filter { it.name == name }
            assertEquals("$name takes no parameter", listOf(0), methods.map { it.parameterCount })
        }
    }
}
