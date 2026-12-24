package com.reau.app.settings

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The credits' section of thanks to who tested REau on the road: a card like the others', between the source code and the first group of
 * projects, with two paragraphs in the nine languages, and the group and the seven people in bold, the names the same in every language.
 */
class CreditsThanksTest {
    private val folders = listOf("values", "values-pt", "values-es", "values-it", "values-de", "values-fr", "values-hi", "values-th", "values-in", "values-ko")
    private val screen = File("src/main/java/com/reau/app/ui/CreditsScreen.kt").readText()

    private fun text(folder: String, name: String): String {
        val xml = File("src/main/res/$folder").listFiles { f -> f.name.startsWith("strings") && f.extension == "xml" }.orEmpty().joinToString("\n") { it.readText() }
        return Regex("""<string name="$name">(.*?)</string>""").find(xml)?.groupValues?.get(1) ?: error("$folder has no $name")
    }

    private fun bold(s: String) = Regex("""<b>(.*?)</b>""").findAll(s).map { it.groupValues[1] }.toList()

    @Test
    fun `in each of the nine languages the group and the seven people are in bold, once each, in the order of the thanks`() {
        for (folder in folders) {
            val road = text(folder, "credits_thanks_road")
            val help = text(folder, "credits_thanks_help")
            assertEquals("$folder: first paragraph", Credits.THANKED.take(7), bold(road))
            assertEquals("$folder: second paragraph", Credits.THANKED.drop(7), bold(help))
            for (s in listOf(road, help)) {
                assertEquals("$folder: every mark is closed", s.split("<b>").size, s.split("</b>").size)
                assertFalse("$folder: no other tag", Regex("""<(?!/?b>)""").containsMatchIn(s))
                // The punctuation and the particles stay outside the bold.
                assertFalse("$folder: punctuation inside the bold", Regex("""<b>[^<]*[,.;:][^<]*</b>""").containsMatchIn(s))
            }
            assertTrue("$folder: the title", text(folder, "credits_thanks_group").isNotBlank())
        }
    }

    @Test
    fun `the group and seven people are thanked, eight names in all, with Latin letters in the languages that do not write them`() {
        assertEquals(8, Credits.THANKED.size)
        assertEquals(Credits.THANKED.size, Credits.THANKED.toSet().size)
        for (name in Credits.THANKED) assertTrue(name, name.all { it.isLetter() && it.code < 0x250 || it == ' ' })
        for (folder in listOf("values-hi", "values-th")) {
            for (name in Credits.THANKED.drop(1)) assertTrue("$folder: $name", name in text(folder, "credits_thanks_road") + text(folder, "credits_thanks_help"))
        }
    }

    @Test
    fun `the Instagram handle of the group's creator comes right after his bold name, outside the bold, the same in every language but for the French space before the colon, and never broken after it`() {
        for (folder in folders) {
            val road = text(folder, "credits_thanks_road")
            val handle = if (folder == "values-fr") "(IG\u00A0:\u00A0@pessoa.trips)" else "(IG:\u00A0@pessoa.trips)"
            assertEquals("$folder: the handle is there once", 1, road.split("@pessoa.trips").size - 1)
            assertEquals("$folder: no other @ in the first paragraph, an Instagram handle for another name would be a decision to be made", 1, road.count { it == '@' })
            assertTrue("$folder: right after Marcus Pessoa", road.contains("<b>Marcus Pessoa</b> $handle"))
            assertFalse("$folder: no ordinary space inside the handle, so it never breaks between IG: and @pessoa.trips", road.contains(": @pessoa"))
            assertTrue("$folder: the space after the colon does not break", road.contains(":\u00A0@pessoa.trips)"))
            assertFalse("$folder: not in the bold", Regex("""<b>[^<]*@[^<]*</b>""").containsMatchIn(road))
            assertFalse("$folder: not in the second paragraph", text(folder, "credits_thanks_help").contains("@"))
        }
    }

    @Test
    fun `an apostrophe is escaped in the strings and the French signs keep the space that does not break`() {
        for (folder in folders) {
            for (name in listOf("credits_thanks_group", "credits_thanks_road", "credits_thanks_help")) {
                assertFalse("$folder $name: an apostrophe not escaped", Regex("""(?<!\\)'""").containsMatchIn(text(folder, name)))
            }
        }
        val fr = text("values-fr", "credits_thanks_road") + text("values-fr", "credits_thanks_help")
        assertEquals("the signs : in French (the Instagram handle and the end of the second paragraph)", 2, Regex("\u00A0:").findAll(fr).count())
        assertEquals("no semicolon any more", 0, fr.count { it == ';' })
        assertFalse("no ordinary space before ; or :", Regex(" [;:]").containsMatchIn(fr))
        assertTrue(text("values-fr", "credits_thanks_help").contains("l\\'aide"))
        assertTrue(text("values-it", "credits_thanks_road").contains("dall\\'inizio"))
        assertTrue(text("values-it", "credits_thanks_help").contains("l\\'aiuto"))
    }

    @Test
    fun `the section sits between the source code and the first group, with the title of a group and no copy button, badge or colour of its own`() {
        val source = screen.indexOf("\"credits_group_source\"")
        val thanks = screen.indexOf("\"credits_group_thanks\"")
        val groups = screen.indexOf("for (group in Credits.groups)")
        assertTrue("source, then thanks, then the groups", source in 0 until thanks && thanks < groups)
        assertTrue("the card is the Thanks() composable", screen.contains("\"credits_group_thanks\") { Thanks() }"))
        assertEquals("the section is there once", thanks, screen.lastIndexOf("\"credits_group_thanks\""))
        val block = screen.substringAfter("private fun Thanks()").substringBefore("/** A group:")
        assertTrue(screen.contains("Group(stringResource(R.string.credits_thanks_group), \"credits_group_thanks\")"))
        for (banned in listOf("CreditRow", "onCopy", "clickable", "brandGold", "BrandGold", "primary", "MsIcon", "Badge", "NEW", "Snackbar")) {
            assertFalse("the section has no $banned", block.contains(banned))
        }
        // The body is the same type and tone as the role line of a project.
        assertTrue(block.contains("MaterialTheme.typography.bodySmall"))
        assertTrue(block.contains("MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f)"))
    }

    @Test
    fun `both paragraphs are read with the marks kept, and the reader turns each bold mark into a semibold span`() {
        assertTrue(screen.contains("R.string.credits_thanks_road") && screen.contains("R.string.credits_thanks_help"))
        assertEquals(1, Regex("boldStringResource\\(text\\)").findAll(screen).count())
        assertFalse("stringResource drops the marks", Regex("""stringResource\(R\.string\.credits_thanks_(road|help)""").containsMatchIn(screen))
        val bold = File("src/main/java/com/reau/app/ui/components/BoldText.kt").readText()
        assertTrue(bold.contains("resources.getText(id)"))
        assertTrue(bold.contains("span.style == Typeface.BOLD"))
        assertTrue(bold.contains("addStyle(SpanStyle(fontWeight = weight), text.getSpanStart(span), text.getSpanEnd(span))"))
        assertTrue(bold.contains("fun boldStringResource(@StringRes id: Int, weight: FontWeight = FontWeight.SemiBold)"))
        assertTrue(bold.contains("fun boldSpans(text: CharSequence, weight: FontWeight = FontWeight.SemiBold)"))
        // The configuration in force, as the main screen's line: a change of language made with the page open shows at once.
        assertTrue(bold.contains("remember(context, configuration) { context.createConfigurationContext(configuration).resources }"))
        assertTrue(bold.contains("LocalConfiguration.current"))
    }
}
