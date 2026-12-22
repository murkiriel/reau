package com.reau.app.ui

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The tip about Android Auto's own background and the dark theme (22/12/2026, the owner's request): in the app's help and in the site's FAQ (s7-q3), in the ten languages, it leads to
 * REau's Settings, Theme, Dark by the names the app itself shows there. That it is the dash mode's only, and where it stands in the list, is HelpByPanelTest's.
 */
class HelpAaLookTest {
    private val docs = File("../docs").takeIf { it.isDirectory } ?: File("docs")
    private val folders = mapOf(
        "values" to "en", "values-pt" to "pt", "values-es" to "es", "values-it" to "it", "values-de" to "de", "values-fr" to "fr", "values-hi" to "hi", "values-th" to "th",
        "values-in" to "id", "values-ko" to "ko",
    )

    @Test
    fun `the tip leads to the dark theme by the names of the app, in the app and in the FAQ of the ten languages`() {
        assertEquals("s7-q3", Help.ALL.getValue(HelpScreenId.AA_SCREEN).single { it.tag == "aa_look" }.faq)
        for ((folder, site) in folders) {
            val xml = File("src/main/res/$folder/strings.xml").readText()
            fun text(name: String) = Regex("""<string name="$name">([^<]*)</string>""").find(xml)!!.groupValues[1].replace("\\'", "’")
            val path = Regex("${Regex.escape(text("settings_title"))} → ${Regex.escape(text("map_theme_title"))} → [“„«]\\h?${Regex.escape(text("theme_night"))}\\h?[”“»]")
            assertTrue("$folder: ${text("help_aa_look_text")}", path.containsMatchIn(text("help_aa_look_text")))
            val answer = File(docs, "$site/faq.html").readText().substringAfter("id=\"s7-q3\"").substringBefore("</article>")
            assertTrue("$site: $answer", path.containsMatchIn(answer))
            assertTrue("$site tells it from REau's own wallpaper", Regex("[“„«]\\h?${Regex.escape(text("group_card"))}\\h?[”“»]").containsMatchIn(answer.substringAfterLast("<p>")))
        }
    }
}
