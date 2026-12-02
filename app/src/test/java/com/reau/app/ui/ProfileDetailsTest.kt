package com.reau.app.ui

import com.reau.app.dash.DashConfig
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The fixed video profiles show their name and one short line, and keep their numbers (frame ceiling, bitrate, mode, keyframe) behind a
 * "Detalhes" row that starts closed (the owner's decision, 12/11/2026). No value changed: only what is in sight.
 */
class ProfileDetailsTest {
    @Test
    fun `the details start closed and show no number while they are`() {
        assertFalse(ProfileDetails.START_OPEN)
        assertEquals(emptyList<String>(), ProfileDetails.rowsShown(ProfileDetails.START_OPEN))
        assertEquals(emptyList<String>(), ProfileDetails.rowsShown(false))
    }

    @Test
    fun `opened, they show the fixed video line, the mode and the keyframe`() {
        assertEquals(listOf("video_fixed", "bitrate_mode", "keyframe"), ProfileDetails.rowsShown(true))
    }

    private val video = File("src/main/java/com/reau/app/ui/SettingsVideo.kt").readText()
    private val screen = File("src/main/java/com/reau/app/ui/SettingsScreen.kt").readText()

    @Test
    fun `the rows of numbers are the ones behind the details, and only there`() {
        val rows = video.substringAfter("fun StreamProfileRows").substringBefore("fun NavProfileRows")
        for (tag in ProfileDetails.ROWS) assertTrue("$tag is one of the rows of StreamProfileRows", rows.contains("\"$tag\""))
        // The stream's rows are asked for by the details row alone; the group itself never draws them.
        assertEquals(1, Regex("""StreamProfileRows\(s\)""").findAll(video).count())
        assertFalse(screen.contains("StreamProfileRows"))
        assertTrue(video.substringAfter("fun ProfileDetailsRow").contains("if (ProfileDetails.rowsShown(open).isNotEmpty())"))
        assertTrue("the state starts from the constant", video.contains("rememberSaveable { mutableStateOf(ProfileDetails.START_OPEN) }"))
    }

    @Test
    fun `the group shows each profile by name, then the navigation profiles, then the details row`() {
        val group = screen.substringAfter("private fun VideoProfilesGroup").substringBefore("tag = \"group_video_profiles\"")
        val order = listOf("\"profile_a\"", "\"profile_b\"", "NavProfileRows()", "ProfileDetailsRow(s)").map { group.indexOf(it) }
        assertTrue("all four are there: $order", order.all { it >= 0 })
        assertEquals("in that order", order.sorted(), order)
    }

    private fun text(folder: String, name: String): String {
        val strings = File("src/main/res/$folder/strings.xml").readText()
        return Regex("""<string name="$name">(.*?)</string>""").find(strings)?.groupValues?.get(1) ?: error("no $name in $folder")
    }

    @Test
    fun `the names and short lines of the profiles carry no number but the bitrate of each profile, in the four languages`() {
        val bitrates = mapOf("profile_a_sub" to DashConfig.PROFILE_FULL_BPS / 1000, "profile_b_sub" to DashConfig.PROFILE_REDUCED_LIGHT_BPS / 1000)
        for (folder in listOf("values-pt", "values", "values-es", "values-hi")) {
            for ((name, kbps) in bitrates) {
                val body = text(folder, name)
                assertTrue("$folder/$name says $kbps kbps: $body", body.endsWith(", $kbps kbps"))
            }
        }
        for (folder in listOf("values-pt", "values", "values-es")) {
            for (name in listOf("profile_a_title", "profile_a_sub", "profile_b_title", "profile_b_sub", "profile_fixed", "profile_details_title", "profile_details_sub")) {
                val body = text(folder, name)
                assertTrue("$folder/$name is empty", body.isNotBlank())
                // Only the bitrate of the profile ("..., 400 kbps") is a number there.
                val without = body.replace(Regex("""\d+ kbps"""), "")
                if (name != "profile_a_title" && name != "profile_b_title") assertFalse("$folder/$name has a number: $body", without.any { it.isDigit() })
            }
            assertTrue(text(folder, "profile_a_title").endsWith("A") && text(folder, "profile_b_title").endsWith("B"))
        }
        assertEquals("Detalhes", text("values-pt", "profile_details_title"))
        assertEquals("Details", text("values", "profile_details_title"))
        assertEquals("Detalles", text("values-es", "profile_details_title"))
    }

    @Test
    fun `the pace's help and the video tip say the bitrate of each profile, from the same constants, in the four languages`() {
        val a = DashConfig.PROFILE_FULL_BPS / 1000
        val b = DashConfig.PROFILE_REDUCED_LIGHT_BPS / 1000
        for (folder in listOf("values-pt", "values", "values-es", "values-hi")) {
            for (name in listOf("video_pace_info", "tip_video_fps_text")) {
                val body = text(folder, name)
                assertTrue("$folder/$name says $a kbps: $body", "$a kbps" in body)
                assertTrue("$folder/$name says $b kbps: $body", "$b kbps" in body)
            }
            val line = text(folder, "video_fixed_line")
            assertTrue("$folder: the line has both bitrates", "%3\$d kbps" in line && "%4\$d kbps" in line && "%5\$s" in line)
            assertTrue("$folder: A's bitrate comes before B's", line.indexOf("%3\$d") < line.indexOf("%4\$d"))
        }
        assertEquals(400, a)
        assertEquals(200, b)
    }

    @Test
    fun `the fixed video has no choice in the screen, only the line that says it, in the three languages`() {
        assertFalse("no selector, slider, switch or warning", Regex("""SegmentedRow|SliderRow|SwitchRow|FlickerWarning|flicker_warning|reserve_cap|VideoChoice""").containsMatchIn(video))
        assertTrue(
            "the line is made of the pace of the settings, their bitrate and the picture the stream runs in",
            video.contains("R.string.video_fixed_line, s.videoPace.fullFps, s.videoPace.reducedFps, s.streamBitrateBps / KBPS,") &&
                video.contains("DashConfig.PROFILE_REDUCED_LIGHT_BPS / KBPS, picture,") &&
                video.contains("val picture = \"\${frame.width}\\u00d7\${frame.height}\""),
        )
        assertTrue(video.contains("val frame = s.frameSize"))
        assertEquals("Vídeo: perfil A %1\$d fps e %3\$d kbps, perfil B %2\$d fps e %4\$d kbps, %5\$s", text("values-pt", "video_fixed_line"))
        assertEquals("Video: profile A %1\$d fps and %3\$d kbps, profile B %2\$d fps and %4\$d kbps, %5\$s", text("values", "video_fixed_line"))
        assertEquals("Video: perfil A %1\$d fps y %3\$d kbps, perfil B %2\$d fps y %4\$d kbps, %5\$s", text("values-es", "video_fixed_line"))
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
        assertEquals(3, d.PROFILE_REDUCED_FPS)
    }
}
