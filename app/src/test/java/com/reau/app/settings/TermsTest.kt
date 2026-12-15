package com.reau.app.settings

import com.reau.app.settings.Terms.Block
import com.reau.app.update.UpdateNotice
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The terms of use: the four texts say the version the code says, the file at the root of the repository is the same
 * text, the blocks come out as the screen draws them, and the text says nothing of any country's law (a rule of the project;
 * only the AGPL's own two passages, quoted word for word, name "applicable law").
 */
class TermsTest {
    private fun asset(language: AppLanguage) = File("src/main/assets/${Terms.TEXTS.getValue(language).asset}").readText()
    private val portuguese = asset(AppLanguage.PT)
    private val english = asset(AppLanguage.EN)
    private val spanish = asset(AppLanguage.ES)
    private val italian = asset(AppLanguage.IT)
    private val rootPortuguese = File("../TERMS_OF_USE.pt-br.md").readText()
    private val rootEnglish = File("../TERMS_OF_USE.md").readText()
    private val rootSpanish = File("../TERMS_OF_USE.es.md").readText()
    private val rootItalian = File("../TERMS_OF_USE.it.md").readText()

    @Test
    fun `a rider who accepted nothing, or an older version, must accept`() {
        assertTrue(Terms.needsAcceptance(0))
        assertTrue(Terms.needsAcceptance(Terms.VERSION - 1))
        assertFalse(Terms.needsAcceptance(Terms.VERSION))
        assertFalse(Terms.needsAcceptance(Terms.VERSION + 1))
    }

    @Test
    fun `the screen opens on the text of the app's language, and on the English one where the terms have none`() {
        assertEquals(AppLanguage.PT, Terms.languageOf("pt"))
        assertEquals(AppLanguage.PT, Terms.languageOf("pt-BR"))
        assertEquals(AppLanguage.ES, Terms.languageOf("es"))
        assertEquals(AppLanguage.ES, Terms.languageOf("ES-mx"))
        assertEquals(AppLanguage.IT, Terms.languageOf("it"))
        assertEquals(AppLanguage.IT, Terms.languageOf("it-IT"))
        assertEquals(AppLanguage.EN, Terms.languageOf("en"))
        assertEquals("any other language reads English", AppLanguage.EN, Terms.languageOf("fr"))
        assertEquals("the app in Hindi shows the terms in English: the terms are in no Hindi until a native speaker reads one", AppLanguage.EN, Terms.languageOf("hi"))
        assertEquals(AppLanguage.EN, Terms.languageOf("hi-IN"))
        assertEquals("the app in Thai shows the terms in English until the Thai terms exist", AppLanguage.EN, Terms.languageOf("th"))
        assertEquals(AppLanguage.EN, Terms.languageOf("th-TH"))
        assertEquals(AppLanguage.EN, Terms.languageOf(""))
    }

    @Test
    fun `the languages of the terms are the ones the list offers, in the order Portuguese, English, Spanish, Italian, each with its own file and its own button words`() {
        assertEquals(listOf(AppLanguage.PT, AppLanguage.EN, AppLanguage.ES, AppLanguage.IT), Terms.TEXTS.keys.toList())
        assertTrue("the language of the fallback has its terms", Terms.FALLBACK in Terms.TEXTS)
        val strings = File("src/main/res/values/strings.xml").readText()
        for ((language, text) in Terms.TEXTS) {
            assertTrue("$language: ${text.asset} is not in assets", File("src/main/assets/${text.asset}").isFile)
            assertTrue("$language: no name in the list", language.nameRes != 0 && language != AppLanguage.AUTO)
            val code = language.name.lowercase()
            for (word in listOf("accept", "decline", "scroll", "scrolling")) {
                assertTrue("terms_${word}_$code is missing", Regex("""<string name="terms_${word}_$code" translatable="false">[^<]+</string>""").containsMatchIn(strings))
            }
        }
        assertEquals("every text has four different button words", Terms.TEXTS.size * 4, Terms.TEXTS.values.flatMap { listOf(it.decline, it.accept, it.scroll, it.scrolling) }.toSet().size)
    }

    @Test
    fun `the language names the list shows are the same in every language of the app`() {
        // Each language is written in its own, once, in strings_language.xml and not translated (so Thai is one line there).
        val names = File("src/main/res/values/strings_language.xml").readText()
        val expected = mapOf(AppLanguage.PT to "Português", AppLanguage.EN to "English", AppLanguage.ES to "Español", AppLanguage.IT to "Italiano")
        for ((language, name) in expected) {
            assertTrue("$language", Regex("""<string name="language_${language.name.lowercase()}" translatable="false">$name</string>""").containsMatchIn(names))
        }
        for (dir in File("src/main/res").list { _, n -> n.startsWith("values") }.orEmpty()) {
            val file = File("src/main/res/$dir/strings.xml").readText()
            assertFalse("$dir carries its own copy of a language name", Regex("""name="terms_lang_""").containsMatchIn(file))
        }
    }

    @Test
    fun `all four texts carry the version the code carries`() {
        assertTrue(portuguese, "Versão ${Terms.VERSION}, de " in portuguese)
        assertTrue(english, "Version ${Terms.VERSION}, " in english)
        assertTrue(spanish, "Versión ${Terms.VERSION}, " in spanish)
        assertTrue(italian, "Versione ${Terms.VERSION}, " in italian)
    }

    @Test
    fun `the terms are at version 4 or later, the one that says the app asks GitHub for a new version`() {
        assertTrue("the version of the terms went back below 4 (25/11/2026)", Terms.VERSION >= 4)
        assertTrue(portuguese, "Versão 4, de 25 de novembro de 2026" in portuguese || Terms.VERSION > 4)
        assertTrue(english, "Version 4, November 25, 2026" in english || Terms.VERSION > 4)
        assertTrue(spanish, "Versión 4, de 25 de noviembre de 2026" in spanish || Terms.VERSION > 4)
        assertTrue(italian, "Versione 4, 25 novembre 2026" in italian || Terms.VERSION > 4)
    }

    @Test
    fun `section 6 of the four texts says the daily check of GitHub, what the request carries, that GitHub sees the IP and which switch turns it off`() {
        // What the code does (ReleaseCheck, UpdateNotice): one GET a day to GitHub with the REau version in the User-Agent, off with the switch "Notify when there is an update".
        assertEquals(24L * 60 * 60 * 1000, UpdateNotice.PERIOD_MS)
        fun title(strings: String) = Regex("""name="update_notice_title">([^<]+)<""").find(File(strings).readText())!!.groupValues[1].replace("\\'", "'")
        val cases = listOf(
            Triple(portuguese, "src/main/res/values-pt/strings.xml", listOf("Uma vez por dia", "GitHub", "User-Agent", "endereço de IP")),
            Triple(english, "src/main/res/values/strings.xml", listOf("Once a day", "GitHub", "User-Agent", "IP address")),
            Triple(spanish, "src/main/res/values-es/strings.xml", listOf("Una vez al día", "GitHub", "User-Agent", "dirección IP")),
            Triple(italian, "src/main/res/values-it/strings.xml", listOf("Una volta al giorno", "GitHub", "User-Agent", "indirizzo IP")),
        )
        for ((text, strings, words) in cases) {
            val section = text.substringAfter("\n## 6. ").substringBefore("\n## 7. ")
            val item = section.lines().singleOrNull { "GitHub" in it && it.startsWith("- ") }
            assertTrue("no item about GitHub in section 6 of $strings", item != null)
            for (word in words) assertTrue("'$word' missing from the GitHub item: $item", word in item!!)
            assertTrue("the item does not name the switch '${title(strings)}'", "\"${title(strings)}\"" in item!!)
        }
    }

    @Test
    fun `the four files at the root of the repository are the four texts, one language each`() {
        assertEquals(portuguese, rootPortuguese)
        assertEquals(english, rootEnglish)
        assertEquals(spanish, rootSpanish)
        assertEquals(italian, rootItalian)
    }

    @Test
    fun `the blocks come out as the screen draws them`() {
        val blocks = Terms.parse("# Title\n\nA line\nand more.\n\n## Part\n\n- one\n- two\n\n> quoted\n---\nlast")
        assertEquals(
            listOf(
                Block.Title("Title"), Block.Paragraph("A line and more."), Block.Heading("Part"),
                Block.Bullet("one"), Block.Bullet("two"), Block.Quote("quoted"), Block.Paragraph("last"),
            ),
            blocks,
        )
    }

    @Test
    fun `the real texts have the same sections in the same order`() {
        fun headings(text: String) = Terms.parse(text).filterIsInstance<Block.Heading>().map { it.text.substringBefore(' ') }.filter { it.first().isDigit() }
        assertEquals(headings(portuguese), headings(english))
        assertEquals(headings(portuguese), headings(spanish))
        assertEquals(headings(portuguese), headings(italian))
        assertTrue(headings(portuguese).size >= 10)
    }

    @Test
    fun `the four texts have the same shape, block by block, so none says more than the others`() {
        fun shape(text: String) = Terms.parse(text).map { it::class.simpleName }
        assertEquals(shape(portuguese), shape(english))
        assertEquals(shape(portuguese), shape(spanish))
        assertEquals(shape(portuguese), shape(italian))
        // The plain-words paragraph that follows each of the AGPL's two passages is in all four (it was only in the Portuguese one).
        for ((text, lead) in listOf(portuguese to "Em português:", english to "In plain words:", spanish to "En español:", italian to "In parole semplici:")) {
            assertEquals("'$lead' paragraphs", 2, Regex("(?m)^" + Regex.escape(lead)).findAll(text).count())
        }
    }

    @Test
    fun `the texts quote the AGPL's two passages word for word`() {
        val license = File("../LICENSE").readText().replace(Regex("\\s+"), " ")
        for (text in listOf(portuguese, english, spanish, italian)) {
            val quotes = Terms.parse(text).filterIsInstance<Block.Quote>().map { it.text }
            assertEquals(2, quotes.size)
            for (quote in quotes) assertTrue("not in the LICENSE: ${quote.take(60)}", quote in license)
        }
    }

    @Test
    fun `outside the AGPL's own words the texts name no country's law`() {
        val forbidden = Regex(
            """\b(lei|leis|legisla\w*|jurisdi\w*|foro|tribunal\w*|consumidor\w*|brasil\w*|brazil\w*|laws?|legal|legally|courts?|jurisdiction|statut\w*|ley|leyes|legal\w*|jurisdic\w*|tribunales|colombia\w*|legge|leggi|legali|legislazion\w*|giurisdizion\w*|tribunali|consumator\w*)\b""",
            RegexOption.IGNORE_CASE,
        )
        for ((name, text) in listOf("pt" to portuguese, "en" to english, "es" to spanish, "it" to italian)) {
            val mine = Terms.parse(text).filter { it !is Block.Quote }.joinToString("\n") {
                when (it) {
                    is Block.Title -> it.text
                    is Block.Heading -> it.text
                    is Block.Paragraph -> it.text
                    is Block.Bullet -> it.text
                    is Block.Quote -> ""
                }
            }
            assertEquals("$name: ${forbidden.findAll(mine).map { it.value }.toList()}", 0, forbidden.findAll(mine).count())
        }
    }

    @Test
    fun `the terms speak of no service the app does not have, and no longer speak of editions`() {
        // Version 3 (28/10/2026) still stands. Since 0.3.0 (one app) there are no editions, and since the removal of the accessibility service
        // (03/11/2026) the terms have no clause about one: the version and the date did not change, the clause only said less than the app does.
        val all = mapOf("pt" to portuguese, "en" to english, "es" to spanish, "it" to italian)
        for ((lang, text) in all) {
            assertFalse("$lang: no service left", Regex("(?i)accessib|acessibil|accesibil").containsMatchIn(text))
            assertFalse("$lang: no voice apps named", listOf("WhatsApp", "Telegram", "Signal").any { it in text })
            assertFalse("$lang: no edition left", Regex("(?i)edi[cç][ãa]o|edici[oó]n|edition|edizione|\\blite\\b|completa").containsMatchIn(text))
        }
    }
}
