package com.reau.app.ui

import com.reau.app.dash.DashConfig
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The fixed video profiles show their name and one short line, then the navigation profiles, then the rate control mode and the keyframe, all in sight (the owner's decision of
 * 02/12/2026: the "Detalhes" row of 12/11 that kept the numbers closed is gone, and so is the video line it held). No value changed: only what is in sight.
 */
class VideoProfileRowsTest {
    private val video = File("src/main/java/com/reau/app/ui/SettingsVideo.kt").readText()
    private val screen = File("src/main/java/com/reau/app/ui/SettingsScreen.kt").readText()

    @Test
    fun `the mode and the keyframe are rows of the group, in sight, after the navigation profiles`() {
        val group = screen.substringAfter("private fun VideoProfilesGroup").substringBefore("tag = \"group_video_profiles\"")
        val order = listOf("\"profile_a\"", "\"profile_b\"", "ManeuverProfileRow()", "SpeedProfileRow()", "BitrateModeRow()", "KeyframeRow(s)").map { group.indexOf(it) }
        assertTrue("all six are there: $order", order.all { it >= 0 })
        assertEquals("in that order", order.sorted(), order)
        assertTrue(video.contains("LockedRow(stringResource(R.string.bitrate_mode_title), stringResource(R.string.bitrate_cbr), \"bitrate_mode\")"))
        assertTrue(video.contains("LockedRow(stringResource(R.string.keyframe_title), \"\${s.keyframeSec} s\", \"keyframe\")"))
    }

    /** The group draws its divider between items of its list (SettingsGroup), so two rows inside one item have no line between them. */
    @Test
    fun `each row of the group is an item of its own, so the group draws a divider between the two navigation profiles`() {
        val group = screen.substringAfter("private fun VideoProfilesGroup").substringBefore("tag = \"group_video_profiles\"")
        assertTrue(group, "{ ManeuverProfileRow() },\n        { SpeedProfileRow() }," in group)
        for (name in listOf("ManeuverProfileRow", "SpeedProfileRow")) {
            val body = video.substringAfter("internal fun $name()").substringBefore("\n}\n")
            assertEquals("$name draws one row", 1, Regex("LockedRow\\(").findAll(body).count())
        }
        val rows = File("src/main/java/com/reau/app/ui/components/SettingsRows.kt").readText().substringAfter("fun SettingsGroup(").substringBefore("\nfun GroupLabel")
        assertTrue(rows, "if (i > 0) HorizontalDivider(" in rows)
    }

    @Test
    fun `there is no Detalhes row, no state to open it and no line of the video's numbers`() {
        for (gone in listOf("ProfileDetails", "ProfileDetailsRow", "profile_details", "StreamProfileRows", "video_fixed")) {
            assertFalse("SettingsVideo.kt has $gone", gone in video)
            assertFalse("SettingsScreen.kt has $gone", gone in screen)
        }
        for (gone in listOf("rememberSaveable", "START_OPEN", "HorizontalDivider")) assertFalse("SettingsVideo.kt has $gone", gone in video)
        assertFalse(File("src/main/java/com/reau/app/ui/ProfileDetails.kt").exists())
        for (folder in listOf("values-pt", "values", "values-es", "values-hi", "values-it", "values-th", "values-de", "values-fr", "values-in", "values-ko")) {
            val xml = File("src/main/res/$folder/strings.xml").readText()
            for (name in listOf("profile_details_title", "profile_details_sub", "video_fixed_line")) assertFalse("$folder still has $name", "name=\"$name\"" in xml)
        }
    }

    @Test
    fun `the fixed video has no choice in the screen but the pace`() {
        assertFalse("no selector, slider, switch or warning", Regex("""SegmentedRow|SliderRow|SwitchRow|FlickerWarning|flicker_warning|reserve_cap|VideoChoice""").containsMatchIn(video))
    }

    private fun text(folder: String, name: String): String {
        val strings = File("src/main/res/$folder/strings.xml").readText()
        return Regex("""<string name="$name">(.*?)</string>""").find(strings)?.groupValues?.get(1) ?: error("no $name in $folder")
    }

    @Test
    fun `the names and short lines of the profiles carry no number but the bitrate of each profile, in the four languages`() {
        val bitrates = mapOf("profile_a_sub" to DashConfig.PROFILE_FULL_BPS / 1000, "profile_b_sub" to DashConfig.PROFILE_REDUCED_LIGHT_BPS / 1000)
        for (folder in listOf("values-pt", "values", "values-es", "values-hi", "values-it", "values-th", "values-de", "values-fr", "values-in", "values-ko")) {
            for ((name, kbps) in bitrates) {
                val body = text(folder, name)
                assertTrue("$folder/$name says $kbps kbps: $body", body.endsWith(", $kbps kbps"))
            }
        }
        for (folder in listOf("values-pt", "values", "values-es")) {
            for (name in listOf("profile_a_title", "profile_a_sub", "profile_b_title", "profile_b_sub", "profile_fixed")) {
                val body = text(folder, name)
                assertTrue("$folder/$name is empty", body.isNotBlank())
                // Only the bitrate of the profile ("..., 400 kbps") is a number there.
                val without = body.replace(Regex("""\d+ kbps"""), "")
                if (name != "profile_a_title" && name != "profile_b_title") assertFalse("$folder/$name has a number: $body", without.any { it.isDigit() })
            }
            assertTrue(text(folder, "profile_a_title").endsWith("A") && text(folder, "profile_b_title").endsWith("B"))
        }
    }

    @Test
    fun `the pace's help says the bitrate of each profile, from the same constants, in the four languages`() {
        val a = DashConfig.PROFILE_FULL_BPS / 1000
        val b = DashConfig.PROFILE_REDUCED_LIGHT_BPS / 1000
        for (folder in listOf("values-pt", "values", "values-es", "values-hi", "values-it", "values-th", "values-de", "values-fr", "values-in", "values-ko")) {
            for (name in listOf("video_pace_info")) {
                val body = text(folder, name)
                assertTrue("$folder/$name says $a kbps: $body", "$a kbps" in body)
                assertTrue("$folder/$name says $b kbps: $body", "$b kbps" in body)
            }
        }
        assertEquals(400, a)
        assertEquals(200, b)
        for (gone in listOf("pace_option", "pace_sub", "bitrate_cap_title", "bitrate_cap_sub", "flicker_warning", "reserve_cap_title", "reserve_cap_sub", "profiles_info")) {
            for (folder in listOf("values-pt", "values", "values-es")) {
                assertFalse("$folder still has $gone", File("src/main/res/$folder/strings.xml").readText().contains("name=\"$gone\""))
            }
        }
    }

    @Test
    fun `the values themselves are the fixed ones`() {
        val d = com.reau.app.dash.DashConfig
        assertEquals(listOf(6, 400_000, 1), listOf(d.PROFILE_FULL_FPS, d.PROFILE_FULL_BPS, d.PROFILE_KEYFRAME_SEC))
        assertEquals(4, d.PROFILE_REDUCED_FPS)
    }
}
