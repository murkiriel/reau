package com.reau.app.ui

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The owner's decision of 03/12/2026: the settings that are experiments live in a section of their own, "Experimental", at the top of the list (above "Compatibilidade do celular"),
 * and only a debug build has it (a release has no experimental row, so no section, not even its title). "Compatibilidade do celular" (the section that was "Celular bloqueado") has
 * the lock mode and, right under it, the video's encoder, which stopped being experimental and is in every build.
 */
class ExperimentalSectionTest {
    private fun main(path: String) = File("src/main/java/com/reau/app/$path").readText()
    private fun string(folder: String, name: String) =
        Regex("""<string name="$name">(.*?)</string>""", RegexOption.DOT_MATCHES_ALL).find(File("src/main/res/$folder/strings.xml").readText())!!.groupValues[1]

    @Test
    fun `a debug build has the rows of the section and a release has none`() {
        val s = com.reau.app.settings.REauSettings()
        assertEquals(5, experimentalRows(s, {}, debugBuild = true).size)
        assertEquals("a release has no experimental row", 0, experimentalRows(s, {}, debugBuild = false).size)
    }

    @Test
    fun `the section draws nothing, not even its title, when it has no row`() {
        val source = main("ui/ExperimentalSection.kt")
        val group = source.substringAfter("internal fun ExperimentalGroup(")
        assertTrue(group, group.indexOf("if (rows.isEmpty()) return") in 0 until group.indexOf("SettingsGroup("))
        assertTrue(group, "R.drawable.ic_ms_construction, stringResource(R.string.group_experimental), group, tag = \"group_experimental\"" in group)
        assertTrue("the icon is one the app has", File("src/main/res/drawable/ic_ms_construction.xml").exists())
    }

    @Test
    fun `the section is the first of the list, above Compatibilidade do celular, then the language and the rest as they were`() {
        val screen = main("ui/SettingsScreen.kt")
        val order = listOf("ExperimentalGroup(settings, change, pod = pod)", "ScreenKeepGroup(settings, change)", "LanguageGroup(", "MapGroup(", "OnDashGroup(")
        val at = order.map { screen.indexOf(it) }
        assertTrue("$at", at.all { it >= 0 } && at == at.sorted())
        assertTrue("the top of the list is the section", screen.indexOf("NowStrip(pod)") < screen.indexOf("ExperimentalGroup(settings, change, pod = pod)"))
    }

    @Test
    fun `every row of the section says experimental in its title, and the other rows of the list do not`() {
        // Where an experiment lives: the section. A row whose title says "(experimental)" and is not in the section would be red in the middle of the list.
        for (folder in listOf("values", "values-pt", "values-es", "values-hi", "values-it", "values-th", "values-de", "values-fr", "values-in")) {
            val xml = File("src/main/res/$folder/strings.xml").readText()
            val red = Regex("""<string name="([a-z_0-9]+)_title">(.*?)</string>""").findAll(xml).filter { ExperimentalMark.marks(it.groupValues[2]) }.map { it.groupValues[1] }.toSet()
            assertEquals(folder, setOf("resume_after_kill", "quiet_reaction", "stronger_video", "contain_big_frames", "react_stalled_output"), red)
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
    fun `the names of the sections are in the four languages`() {
        assertEquals("Phone compatibility", string("values", "group_screen_keep"))
        assertEquals("Compatibilidade do celular", string("values-pt", "group_screen_keep"))
        assertEquals("Compatibilidad del teléfono", string("values-es", "group_screen_keep"))
        assertEquals("फ़ोन संगतता", string("values-hi", "group_screen_keep"))
        for (folder in listOf("values", "values-pt", "values-es")) assertEquals(folder, "Experimental", string(folder, "group_experimental"))
        assertEquals("प्रायोगिक", string("values-hi", "group_experimental"))
        for (name in listOf("Celular bloqueado", "Locked phone", "Teléfono bloqueado", "लॉक किया हुआ फ़ोन")) {
            for (folder in listOf("values", "values-pt", "values-es", "values-hi", "values-it", "values-th", "values-de", "values-fr", "values-in")) {
                assertFalse("$folder says $name", name in File("src/main/res/$folder/strings.xml").readText())
            }
        }
    }
}
