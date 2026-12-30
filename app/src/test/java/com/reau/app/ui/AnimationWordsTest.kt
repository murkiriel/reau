package com.reau.app.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** A moving picture that is an image may be a GIF, an animated WebP or an animated PNG, so its own words say "animation" in every language, never "GIF" (29/12/2026). */
class AnimationWordsTest {
    private val res: File = listOf(File("src/main/res"), File("app/src/main/res")).first { it.isDirectory }

    private val word = mapOf(
        "values" to "nimation", "values-pt" to "nimação", "values-es" to "nimación", "values-it" to "nimazione", "values-fr" to "nimation",
        "values-de" to "nimation", "values-hi" to "एनिमेशन", "values-in" to "nimasi", "values-ko" to "애니메이션", "values-th" to "แอนิเมชัน",
    )

    private val keys = listOf(
        "card_title_gif", "wallpaper_gallery_your_gif", "action_wallpaper_remove_gif", "action_wallpaper_adjust_gif", "wallpaper_badge_gif", "wallpaper_cut_title_gif",
    )

    @Test
    fun `the words of an animation say animation in the ten languages`() {
        assertEquals("every language of the app", res.listFiles { f -> File(f, "strings.xml").isFile }!!.map { it.name }.toSet(), word.keys)
        for ((folder, expected) in word) {
            val xml = File(res, "$folder/strings.xml").readText()
            for (key in keys) {
                val said = checkNotNull(Regex("""<string name="$key">([^<]*)</string>""").find(xml)) { "$folder: $key" }.groupValues[1]
                assertFalse("$folder $key: $said", "GIF" in said)
                assertTrue("$folder $key: $said", expected in said)
            }
        }
    }

    /** The two seals stand side by side in the gallery: "video" and "Animation" would be one in small letters and one with a capital. */
    @Test
    fun `the animation seal begins as the video seal does`() {
        for (folder in word.keys) {
            val xml = File(res, "$folder/strings.xml").readText()
            val (video, animation) = listOf("wallpaper_badge_video", "wallpaper_badge_gif").map { key ->
                checkNotNull(Regex("""<string name="$key">([^<]*)</string>""").find(xml)) { "$folder: $key" }.groupValues[1]
            }
            assertEquals("$folder: $video, $animation", video.first().isUpperCase(), animation.first().isUpperCase())
        }
    }
}
