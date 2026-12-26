package com.reau.app.ui

import com.reau.app.data.KeystoreBackedPrefsTest
import com.reau.app.service.LiveTuning
import com.reau.app.settings.Advanced
import com.reau.app.settings.REauSettings
import com.reau.app.settings.SettingsInUse
import com.reau.app.settings.SettingsStore
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The owner's decision of 18/12/2026: the debug build's section "Experimental" is gone, and everything that was experimental is in a group "Avançado", folded until tapped, right under the wallpaper's group, in every build.
 * The Dev build shows its keys and starts them ON (the dash's trials, 25/12/2026, OFF); a release shows three (the Google head unit identity, "Vídeo mais forte" and "Conter quadros grandes", the last two still marked experimental) and starts them OFF; the
 * other three ("Retomar sozinho", "Reação ao painel mudo", "Reagir à saída de vídeo parada") are not there and are off whatever a file stored. "Compatibilidade do celular" keeps the lock mode and, under it, the encoder.
 */
class AdvancedGroupTest {
    private fun main(path: String) = File("src/main/java/com/reau/app/$path").readText()
    private fun string(folder: String, name: String) =
        Regex("""<string name="$name">(.*?)</string>""", RegexOption.DOT_MATCHES_ALL).find(File("src/main/res/$folder/strings.xml").readText())!!.groupValues[1]
    private val folders = listOf("values", "values-pt", "values-es", "values-hi", "values-it", "values-th", "values-de", "values-fr", "values-in", "values-ko")
    private val trials = listOf(
        "trial_video_numbers", "trial_picture_sooner", "trial_direct_commands", "trial_cover_twice", "trial_second_keyframe", "trial_signal_steps", "trial_route_place", "trial_aa_high_res",
        "trial_no_time",
    )
    private val hidden = listOf("raised_dash_limits", "resume_after_kill", "quiet_reaction", "react_stalled_output") + trials

    @Test
    fun `the Dev build shows the ten keys in the owner's order and then the trials of the dash, and a release shows only six`() {
        val s = REauSettings()
        assertEquals(
            listOf(
                "present_as_google_head_unit", "android_auto_vehicle", "auto_crop", "bar_map", "stronger_video", "contain_big_frames", "raised_dash_limits",
                "resume_after_kill", "quiet_reaction", "react_stalled_output",
            ) + trials,
            advancedRows(s, {}, debugBuild = true).map { it.tag },
        )
        val release = listOf("present_as_google_head_unit", "android_auto_vehicle", "auto_crop", "bar_map", "stronger_video", "contain_big_frames")
        assertEquals(release, advancedRows(s, {}, debugBuild = false).map { it.tag })
        assertEquals(Advanced.ALL, advancedRows(s, {}, debugBuild = true).map { it.tag })
        assertEquals(Advanced.RELEASE_SHOWN, advancedRows(s, {}, debugBuild = false).map { it.tag })
        for (tag in hidden) assertFalse("a release hides $tag", tag in advancedRows(s, {}, debugBuild = false).map { it.tag })
    }

    @Test
    fun `the group is folded by default, in every build, with the title, a line and a chevron, and draws its rows only open`() {
        val group = main("ui/AdvancedSection.kt").substringAfter("internal fun AdvancedGroup(")
        assertTrue(group, "var open by rememberSaveable { mutableStateOf(false) }" in group)
        assertTrue(group, "testTag(\"group_advanced\")" in group && "testTag(\"advanced_toggle\")" in group)
        assertTrue(group, "clickable(role = Role.Button) { open = !open }" in group)
        assertTrue(group, "stringResource(R.string.group_advanced)" in group && "stringResource(R.string.advanced_sub)" in group)
        assertTrue(group, "ic_ms_expand_less else R.drawable.ic_ms_expand_more" in group)
        assertTrue("the rows are drawn only when open", group.indexOf("if (open) {") in 0 until group.indexOf("advancedRows(s, change, debugBuild, pod)"))
        assertFalse("no build is exempt: nothing hides the group", "if (rows.isEmpty()) return" in group || "if (!debugBuild)" in group)
        assertTrue("the icon is one the app has", File("src/main/res/drawable/ic_ms_tune.xml").exists())
    }

    @Test
    fun `the group is the last before Depuração, in the dash mode and in the pod mode, and the experimental section is gone`() {
        assertEquals(SettingsSection.VIDEO_PROFILES.ordinal + 1, SettingsSection.ADVANCED.ordinal)
        assertEquals(SettingsSection.DEBUG.ordinal, SettingsSection.ADVANCED.ordinal + 1)
        assertEquals(Serves.BOTH, SettingsSection.ADVANCED.serves)
        for (pod in listOf(false, true)) assertTrue(SettingsSection.ADVANCED in SettingsSection.of(pod))
        assertEquals(SettingsSection.VIDEO_PROFILES, SettingsSection.of(false)[SettingsSection.of(false).indexOf(SettingsSection.ADVANCED) - 1])
        assertEquals(SettingsSection.DEBUG, SettingsSection.of(false)[SettingsSection.of(false).indexOf(SettingsSection.ADVANCED) + 1])
        assertEquals("no section is called Experimental any more", emptyList<String>(), SettingsSection.entries.map { it.name }.filter { "EXPERIMENTAL" in it })
        val screen = main("ui/SettingsScreen.kt")
        val order = listOf("VideoProfilesGroup(settings, change)", "AdvancedGroup(settings, change, pod = pod)", "DebugGroup(")
        val at = order.map { screen.indexOf("-> $it") }
        assertTrue("$at", at.all { it >= 0 } && at == at.sorted())
        assertFalse(screen, "ExperimentalGroup" in screen)
        assertFalse(File("src/main/java/com/reau/app/ui/ExperimentalSection.kt").exists())
    }

    @Test
    fun `in the release only big frames keeps the experimental mark, the stronger video and the identity have none, and the Dev build's keep theirs`() {
        // The titles say "(experimental)" in red ([ExperimentalMark]): the four video and reaction keys and the dash's trials, never the identity's.
        for (folder in folders) {
            val xml = File("src/main/res/$folder/strings.xml").readText()
            val red = Regex("""<string name="([a-z_0-9]+)_title">(.*?)</string>""").findAll(xml).filter { ExperimentalMark.marks(it.groupValues[2]) }.map { it.groupValues[1] }.toSet()
            assertEquals(folder, setOf("resume_after_kill", "quiet_reaction", "contain_big_frames", "raised_limits", "react_stalled_output") + trials, red)
            assertFalse(folder, "google_head_unit" in red)
            assertFalse(folder, ExperimentalMark.marks(string(folder, "google_head_unit_title"), string(folder, "google_head_unit_sub")))
        }
    }

    @Test
    fun `Compatibilidade do celular has the lock mode and, under it, the encoder, and the group on the dash has neither the encoder nor the resume row`() {
        val keep = main("ui/SettingsScreenKeep.kt")
        assertTrue(keep, keep.indexOf("\"lock_mode\"") in 0 until keep.indexOf("{ VideoEncoderChoice(s, change) }"))
        assertTrue(keep, "tag = \"group_screen_keep\"" in keep)
        val onDash = main("ui/SettingsScreen.kt").substringAfter("private fun OnDashGroup").substringBefore("/** The joystick:")
        assertFalse(onDash, "VideoEncoderChoice" in onDash || "ResumeAfterKill" in onDash || "videoEncoderRow" in onDash)
    }

    @Test
    fun `the group's name and line are in the nine languages, and the old name of the section is gone`() {
        assertEquals("Advanced", string("values", "group_advanced"))
        assertEquals("Avançado", string("values-pt", "group_advanced"))
        assertEquals("Avanzado", string("values-es", "group_advanced"))
        assertEquals("उन्नत", string("values-hi", "group_advanced"))
        for (folder in folders) {
            val xml = File("src/main/res/$folder/strings.xml").readText()
            assertFalse("$folder still has the old group's title", "name=\"group_experimental\"" in xml)
            for (name in listOf("group_advanced", "advanced_sub", "google_head_unit_title", "google_head_unit_sub", "google_head_unit")) {
                val text = string(folder, name)
                assertTrue("$folder/$name", text.isNotBlank())
                if (folder != "values") assertNotEquals("$folder/$name is the English text", string("values", name), text)
            }
            for (old in listOf("Celular bloqueado", "Locked phone", "Teléfono bloqueado", "लॉक किया हुआ फ़ोन")) assertFalse("$folder says $old", old in xml)
        }
    }

    @Test
    fun `the identity's row is a plain switch with its own texts and key, no chip, and writes the identity's field`() {
        val row = main("ui/SettingsNoDashStop.kt").substringAfter("internal fun GoogleHeadUnit(").substringBefore("\n}\n")
        assertTrue(row, "R.string.google_head_unit_title, R.string.google_head_unit_sub, R.string.google_head_unit, s.googleHeadUnit, Advanced.GOOGLE_HEAD_UNIT," in row)
        assertTrue(row, "change(s.copy(googleHeadUnit = it))" in row)
        assertFalse("it counts from the next time the rider turns on: no chip", "now = true" in row)
        assertFalse("and no experimental mode: the line is never replaced", "mode" in row)
        val source = main("ui/AdvancedSection.kt")
        assertTrue(source, "ModeRow(Advanced.GOOGLE_HEAD_UNIT, Serves.BOTH) { GoogleHeadUnit(s, change) }," in source)
        assertTrue(source, "val shown = Advanced.shown(debugBuild)" in source && "return rows.filter { it.tag in shown }" in source)
    }

    @Test
    fun `the automatic crop's row is in every build, on, for the dash alone, with no red mark, applies at once and writes its field`() {
        for (debug in listOf(true, false)) {
            val rows = advancedRows(REauSettings(), {}, debugBuild = debug)
            assertEquals("right after the identity and the vehicle", "auto_crop", rows[2].tag)
            assertEquals(Serves.DASH, rows[2].serves)
        }
        for (debug in listOf(true, false)) assertTrue("on in every build", REauSettings.defaultsOf(debugBuild = debug).autoCrop)
        val source = main("ui/AdvancedSection.kt")
        assertTrue(source, "ModeRow(Advanced.AUTO_CROP, Serves.DASH) { AutoCropSwitch(s, change, mode(Serves.DASH)) }," in source)
        val row = main("ui/SettingsNoDashStop.kt").substringAfter("internal fun AutoCropSwitch(").substringBefore("\n}\n")
        assertTrue(row, "val sub = if (s.autoCrop) R.string.auto_crop_on_sub else R.string.auto_crop_off_sub" in row)
        assertTrue(row, "SettingSwitch(R.string.auto_crop_title, sub, R.string.auto_crop_info, s.autoCrop, Advanced.AUTO_CROP, now = true, mode = mode)" in row)
        assertTrue(row, "change(s.copy(autoCrop = it))" in row)
        for (folder in folders) assertFalse(folder, ExperimentalMark.marks(string(folder, "auto_crop_title")))
    }

    @Test
    fun `a change in the settings reaches the running projection the same way as one on the Android Auto screen`() {
        val activity = main("MainActivity.kt")
        assertTrue("onSettings = saveSettings," in activity)
        val told = activity.substringAfter("private fun settingsChanged(").substringBefore("\n    }\n")
        assertTrue(told, "val refit = LiveTuning.reachesProjection(before, after)\n" in told && "ProjectionService.refit(this)" in told)
        val off = REauSettings(autoCrop = false)
        assertTrue(LiveTuning.Step.AUTO_CROP in LiveTuning.steps(REauSettings(), off.sanitized()))
    }

    @Test
    fun `the ride log says the identity switch, a save keeps it under its new key, and the group's tags are the keys' names (the crop's key keeps its own)`() {
        assertTrue("googleHeadUnit=${com.reau.app.BuildConfig.DEBUG}" in SettingsInUse.line(REauSettings()))
        assertTrue("googleHeadUnit=true" in SettingsInUse.line(REauSettings(googleHeadUnit = true)))
        val prefs = KeystoreBackedPrefsTest.FakePrefs()
        SettingsStore(prefs).save(REauSettings(googleHeadUnit = true))
        assertEquals(true, prefs.map["present_as_google_head_unit"])
        SettingsStore(prefs).save(REauSettings(googleHeadUnit = false))
        assertEquals(false, prefs.map["present_as_google_head_unit"])
        val keys = setOf(
            "present_as_google_head_unit", "android_auto_vehicle", "auto_crop", "bar_map", "stronger_video", "contain_big_frames", "raised_dash_limits",
            "resume_after_kill", "quiet_reaction", "react_stalled_output",
        ) + trials
        assertEquals(keys, Advanced.ALL.toSet())
    }
}
