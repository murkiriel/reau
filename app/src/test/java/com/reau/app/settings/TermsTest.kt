package com.reau.app.settings

import com.reau.app.R
import com.reau.app.settings.Terms.Block
import com.reau.app.update.UpdateNotice
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The terms of use: the nine texts say the version the code says, the file at the root of the repository is the same
 * text, the blocks come out as the screen draws them, and the text says nothing of any country's law (a rule of the project;
 * only the AGPL's own two passages, quoted word for word, name "applicable law").
 */
class TermsTest {
    private fun asset(language: AppLanguage) = File("src/main/assets/${Terms.TEXTS.getValue(language).asset}").readText()
    private val portuguese = asset(AppLanguage.PT)
    private val english = asset(AppLanguage.EN)
    private val spanish = asset(AppLanguage.ES)
    private val italian = asset(AppLanguage.IT)
    private val hindi = asset(AppLanguage.HI)
    private val thai = asset(AppLanguage.TH)
    private val german = asset(AppLanguage.DE)
    private val french = asset(AppLanguage.FR)
    private val indonesian = asset(AppLanguage.ID)
    private val korean = asset(AppLanguage.KO)
    private val rootPortuguese = File("../TERMS_OF_USE.pt-br.md").readText()
    private val rootEnglish = File("../TERMS_OF_USE.md").readText()
    private val rootSpanish = File("../TERMS_OF_USE.es.md").readText()
    private val rootItalian = File("../TERMS_OF_USE.it.md").readText()
    private val rootHindi = File("../TERMS_OF_USE.hi.md").readText()
    private val rootThai = File("../TERMS_OF_USE.th.md").readText()
    private val rootGerman = File("../TERMS_OF_USE.de.md").readText()
    private val rootFrench = File("../TERMS_OF_USE.fr.md").readText()
    private val rootIndonesian = File("../TERMS_OF_USE.id.md").readText()
    private val rootKorean = File("../TERMS_OF_USE.ko.md").readText()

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
        assertEquals("a language the app does not have reads English", AppLanguage.EN, Terms.languageOf("ja"))
        assertEquals("the app in German shows the German terms", AppLanguage.DE, Terms.languageOf("de"))
        assertEquals(AppLanguage.DE, Terms.languageOf("de-AT"))
        assertEquals("the app in French shows the French terms", AppLanguage.FR, Terms.languageOf("fr"))
        assertEquals(AppLanguage.FR, Terms.languageOf("fr-CA"))
        assertEquals("the app in Indonesian shows the Indonesian terms", AppLanguage.ID, Terms.languageOf("id"))
        assertEquals("Android's own Locale says in, the old code for Indonesian", AppLanguage.ID, Terms.languageOf("in"))
        assertEquals(AppLanguage.ID, Terms.languageOf("in-ID"))
        assertEquals("the app in Korean shows the Korean terms", AppLanguage.KO, Terms.languageOf("ko"))
        assertEquals(AppLanguage.KO, Terms.languageOf("ko-KR"))
        assertEquals("the app in Hindi shows the Hindi terms", AppLanguage.HI, Terms.languageOf("hi"))
        assertEquals(AppLanguage.HI, Terms.languageOf("hi-IN"))
        assertEquals("the app in Thai shows the Thai terms", AppLanguage.TH, Terms.languageOf("th"))
        assertEquals(AppLanguage.TH, Terms.languageOf("th-TH"))
        assertEquals(AppLanguage.EN, Terms.languageOf(""))
        // Every language of the app has its terms, and the phone's own (no language of a text) reads the fallback.
        assertEquals(AppLanguage.entries.filter { it != AppLanguage.AUTO }.toSet(), Terms.TEXTS.keys)
        assertFalse(AppLanguage.AUTO in Terms.TEXTS)
    }

    @Test
    fun `the languages of the terms are the ones the list offers, in the order Portuguese, English, Spanish, Italian, German, French, Hindi, Thai, Indonesian, Korean, each with its own file and its own button words`() {
        assertEquals(listOf(AppLanguage.PT, AppLanguage.EN, AppLanguage.ES, AppLanguage.IT, AppLanguage.DE, AppLanguage.FR, AppLanguage.HI, AppLanguage.TH, AppLanguage.ID, AppLanguage.KO), Terms.TEXTS.keys.toList())
        assertEquals("each language reads a file of its own", Terms.TEXTS.size, Terms.TEXTS.values.map { it.asset }.toSet().size)
        assertEquals("terms/sharten.hi.md", Terms.TEXTS.getValue(AppLanguage.HI).asset)
        assertEquals("terms/khokamnot.th.md", Terms.TEXTS.getValue(AppLanguage.TH).asset)
        assertEquals("terms/bedingungen.de.md", Terms.TEXTS.getValue(AppLanguage.DE).asset)
        assertEquals("terms/conditions.fr.md", Terms.TEXTS.getValue(AppLanguage.FR).asset)
        assertEquals("terms/ketentuan.id.md", Terms.TEXTS.getValue(AppLanguage.ID).asset)
        assertEquals("terms/yakgwan.ko.md", Terms.TEXTS.getValue(AppLanguage.KO).asset)
        assertEquals(
            listOf(R.string.terms_decline_hi, R.string.terms_accept_hi, R.string.terms_scroll_hi, R.string.terms_scrolling_hi),
            Terms.TEXTS.getValue(AppLanguage.HI).let { listOf(it.decline, it.accept, it.scroll, it.scrolling) },
        )
        assertEquals(
            listOf(R.string.terms_decline_th, R.string.terms_accept_th, R.string.terms_scroll_th, R.string.terms_scrolling_th),
            Terms.TEXTS.getValue(AppLanguage.TH).let { listOf(it.decline, it.accept, it.scroll, it.scrolling) },
        )
        for ((language, code) in listOf(AppLanguage.DE to "de", AppLanguage.FR to "fr", AppLanguage.ID to "id", AppLanguage.KO to "ko")) {
            assertEquals(
                listOf("terms_decline_$code", "terms_accept_$code", "terms_scroll_$code", "terms_scrolling_$code"),
                Terms.TEXTS.getValue(language).let { listOf(it.decline, it.accept, it.scroll, it.scrolling) }.map { id -> R.string::class.java.fields.single { f -> f.getInt(null) == id }.name },
            )
        }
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
        // The words of the Hindi and of the Thai buttons, in the script of each (not the English ones under another name).
        val words = mapOf(
            "hi" to listOf("accept" to "पढ़ लिया, स्वीकार है", "decline" to "स्वीकार नहीं है", "scroll" to "अंत तक जाएँ", "scrolling" to "शर्तें पढ़ी जा रही हैं…"),
            "th" to listOf("accept" to "อ่านแล้วและยอมรับ", "decline" to "ไม่ยอมรับ", "scroll" to "เลื่อนไปจนสุด", "scrolling" to "กำลังอ่านข้อกำหนด…"),
            "de" to listOf("accept" to "Gelesen und akzeptiert", "decline" to "Nicht akzeptieren", "scroll" to "Ans Ende scrollen", "scrolling" to "Bedingungen werden gelesen…"),
            "fr" to listOf("accept" to "J’ai lu et j’accepte", "decline" to "Je n’accepte pas", "scroll" to "Aller jusqu’en bas", "scrolling" to "Lecture des conditions…"),
            "id" to listOf("accept" to "Sudah baca dan setuju", "decline" to "Tidak setuju", "scroll" to "Gulir sampai bawah", "scrolling" to "Membaca ketentuan…"),
            "ko" to listOf("accept" to "읽었으며 동의합니다", "decline" to "동의하지 않음", "scroll" to "끝까지 스크롤", "scrolling" to "약관을 읽는 중…"),
        )
        for ((code, list) in words) for ((word, value) in list) {
            assertTrue("terms_${word}_$code", """<string name="terms_${word}_$code" translatable="false">$value</string>""" in strings)
        }
    }

    @Test
    fun `the language names the list shows are the same in every language of the app`() {
        // Each language is written in its own, once, in strings_language.xml and not translated (so Thai is one line there).
        val names = File("src/main/res/values/strings_language.xml").readText()
        val expected = mapOf(AppLanguage.PT to "Português", AppLanguage.EN to "English", AppLanguage.ES to "Español", AppLanguage.IT to "Italiano", AppLanguage.DE to "Deutsch", AppLanguage.FR to "Français", AppLanguage.ID to "Bahasa Indonesia", AppLanguage.KO to "한국어")
        for ((language, name) in expected) {
            assertTrue("$language", Regex("""<string name="language_${language.name.lowercase()}" translatable="false">$name</string>""").containsMatchIn(names))
        }
        for (dir in File("src/main/res").list { _, n -> n.startsWith("values") }.orEmpty()) {
            val file = File("src/main/res/$dir/strings.xml").readText()
            assertFalse("$dir carries its own copy of a language name", Regex("""name="terms_lang_""").containsMatchIn(file))
        }
    }

    @Test
    fun `all ten texts carry the version the code carries`() {
        assertTrue(portuguese, "Versão ${Terms.VERSION}, de " in portuguese)
        assertTrue(english, "Version ${Terms.VERSION}, " in english)
        assertTrue(spanish, "Versión ${Terms.VERSION}, " in spanish)
        assertTrue(italian, "Versione ${Terms.VERSION}, " in italian)
        assertTrue(hindi, "संस्करण ${Terms.VERSION}, " in hindi)
        assertTrue(thai, "เวอร์ชัน ${Terms.VERSION}, " in thai)
        assertTrue(german, "Version ${Terms.VERSION}, " in german)
        assertTrue(french, "Version ${Terms.VERSION}, " in french)
        assertTrue(indonesian, "Versi ${Terms.VERSION}, " in indonesian)
        assertTrue(korean, "버전 ${Terms.VERSION}, " in korean)
    }

    @Test
    fun `the terms are at version 4 or later, the one that says the app asks GitHub for a new version`() {
        assertTrue("the version of the terms went back below 4 (25/11/2026)", Terms.VERSION >= 4)
        assertTrue(portuguese, "Versão 4, de 25 de novembro de 2026" in portuguese || Terms.VERSION > 4)
        assertTrue(english, "Version 4, November 25, 2026" in english || Terms.VERSION > 4)
        assertTrue(spanish, "Versión 4, de 25 de noviembre de 2026" in spanish || Terms.VERSION > 4)
        assertTrue(italian, "Versione 4, 25 novembre 2026" in italian || Terms.VERSION > 4)
        assertTrue(hindi, "संस्करण 4, 25 नवंबर 2026" in hindi || Terms.VERSION > 4)
        assertTrue(thai, "เวอร์ชัน 4, 25 พฤศจิกายน 2026" in thai || Terms.VERSION > 4)
        assertTrue(german, "Version 4, 25. November 2026" in german || Terms.VERSION > 4)
        assertTrue(french, "Version 4, 25 novembre 2026" in french || Terms.VERSION > 4)
        assertTrue(indonesian, "Versi 4, 25 November 2026" in indonesian || Terms.VERSION > 4)
        assertTrue(korean, "버전 4, 2026년 11월 25일" in korean || Terms.VERSION > 4)
    }

    @Test
    fun `section 6 of the ten texts says the daily check of GitHub, what the request carries, that GitHub sees the IP and which switch turns it off`() {
        // What the code does (ReleaseCheck, UpdateNotice): one GET a day to GitHub with the REau version in the User-Agent, off with the switch "Notify when there is an update".
        assertEquals(24L * 60 * 60 * 1000, UpdateNotice.PERIOD_MS)
        fun title(strings: String) = Regex("""name="update_notice_title">([^<]+)<""").find(File(strings).readText())!!.groupValues[1].replace("\\'", "'")
        val cases = listOf(
            Triple(portuguese, "src/main/res/values-pt/strings.xml", listOf("Uma vez por dia", "GitHub", "User-Agent", "endereço de IP")),
            Triple(english, "src/main/res/values/strings.xml", listOf("Once a day", "GitHub", "User-Agent", "IP address")),
            Triple(spanish, "src/main/res/values-es/strings.xml", listOf("Una vez al día", "GitHub", "User-Agent", "dirección IP")),
            Triple(italian, "src/main/res/values-it/strings.xml", listOf("Una volta al giorno", "GitHub", "User-Agent", "indirizzo IP")),
            Triple(hindi, "src/main/res/values-hi/strings.xml", listOf("दिन में एक बार", "GitHub", "User-Agent", "IP पता")),
            Triple(thai, "src/main/res/values-th/strings.xml", listOf("วันละครั้ง", "GitHub", "User-Agent", "ที่อยู่ IP")),
            Triple(german, "src/main/res/values-de/strings.xml", listOf("Einmal am Tag", "GitHub", "User-Agent", "IP-Adresse")),
            Triple(french, "src/main/res/values-fr/strings.xml", listOf("Une fois par jour", "GitHub", "User-Agent", "adresse IP")),
            Triple(indonesian, "src/main/res/values-in/strings.xml", listOf("Sekali sehari", "GitHub", "User-Agent", "alamat IP")),
            Triple(korean, "src/main/res/values-ko/strings.xml", listOf("하루에 한 번", "GitHub", "User-Agent", "IP 주소")),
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
    fun `the ten files at the root of the repository are the ten texts, one language each`() {
        assertEquals(portuguese, rootPortuguese)
        assertEquals(english, rootEnglish)
        assertEquals(spanish, rootSpanish)
        assertEquals(italian, rootItalian)
        assertEquals(hindi, rootHindi)
        assertEquals(thai, rootThai)
        assertEquals(german, rootGerman)
        assertEquals(french, rootFrench)
        assertEquals(indonesian, rootIndonesian)
        assertEquals(korean, rootKorean)
        assertEquals("no two languages share a text", 10, setOf(portuguese, english, spanish, italian, hindi, thai, german, french, indonesian, korean).size)
        // Each of the two is written in its own script, with only the names and the license's two passages in Latin letters.
        fun outsideQuotes(text: String) = text.lines().filter { !it.startsWith("> ") }.joinToString("\n")
        assertTrue("Hindi in Devanagari", outsideQuotes(hindi).count { it in '\u0900'..'\u097F' } > 4 * outsideQuotes(hindi).count { it in 'a'..'z' || it in 'A'..'Z' })
        // The three in the Latin script are not in English: each has its own words and none is the English text.
        for ((name, text) in listOf("de" to german, "fr" to french, "id" to indonesian)) assertTrue("$name has its own words", outsideQuotes(text).split(Regex("\\W+")).count { it.equals("the", true) || it.equals("and", true) || it.equals("your", true) } < 3)
        assertTrue("Thai in Thai letters", outsideQuotes(thai).count { it in '\u0E01'..'\u0E5B' } > 4 * outsideQuotes(thai).count { it in 'a'..'z' || it in 'A'..'Z' })
        assertTrue("Korean in Hangul", outsideQuotes(korean).count { it in '\uAC00'..'\uD7A3' } > 4 * outsideQuotes(korean).count { it in 'a'..'z' || it in 'A'..'Z' })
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
        assertEquals(headings(portuguese), headings(hindi))
        assertEquals(headings(portuguese), headings(thai))
        assertEquals(headings(portuguese), headings(german))
        assertEquals(headings(portuguese), headings(french))
        assertEquals(headings(portuguese), headings(indonesian))
        assertEquals(headings(portuguese), headings(korean))
        assertTrue(headings(portuguese).size >= 10)
    }

    @Test
    fun `the ten texts have the same shape, block by block, so none says more than the others`() {
        fun shape(text: String) = Terms.parse(text).map { it::class.simpleName }
        assertEquals(shape(portuguese), shape(english))
        assertEquals(shape(portuguese), shape(spanish))
        assertEquals(shape(portuguese), shape(italian))
        assertEquals(shape(portuguese), shape(hindi))
        assertEquals(shape(portuguese), shape(thai))
        assertEquals(shape(portuguese), shape(german))
        assertEquals(shape(portuguese), shape(french))
        assertEquals(shape(portuguese), shape(indonesian))
        assertEquals(shape(portuguese), shape(korean))
        // The plain-words paragraph that follows each of the AGPL's two passages is in all nine (it was only in the Portuguese one).
        for ((text, lead) in listOf(
            portuguese to "Em português:", english to "In plain words:", spanish to "En español:", italian to "In parole semplici:",
            hindi to "सरल शब्दों में:", thai to "กล่าวง่าย ๆ:", german to "In einfachen Worten:", french to "En termes simples :", indonesian to "Dengan kata sederhana:", korean to "쉽게 말하면:",
        )) {
            assertEquals("'$lead' paragraphs", 2, Regex("(?m)^" + Regex.escape(lead)).findAll(text).count())
        }
    }

    @Test
    fun `the texts quote the AGPL's two passages word for word`() {
        val license = File("../LICENSE").readText().replace(Regex("\\s+"), " ")
        for (text in listOf(portuguese, english, spanish, italian, hindi, thai, german, french, indonesian, korean)) {
            val quotes = Terms.parse(text).filterIsInstance<Block.Quote>().map { it.text }
            assertEquals(2, quotes.size)
            for (quote in quotes) assertTrue("not in the LICENSE: ${quote.take(60)}", quote in license)
        }
    }

    @Test
    fun `outside the AGPL's own words the texts name no country's law`() {
        val forbidden = Regex(
            """\b(lei|leis|legisla\w*|jurisdi\w*|foro|tribunal\w*|consumidor\w*|brasil\w*|brazil\w*|laws?|legal|legally|courts?|jurisdiction|statut\w*|ley|leyes|legal\w*|jurisdic\w*|tribunales|colombia\w*|legge|leggi|legali|legislazion\w*|giurisdizion\w*|tribunali|consumator\w*|gesetz\w*|gericht\w*|rechtlich\w*|rechtsprech\w*|verbraucher\w*|jurisdiktion\w*|loi|lois|l[ée]gal\w*|juridi\w*|juridiction\w*|tribunaux|consommateur\w*|hukum|undang\w*|pengadilan|yurisdiksi|konsumen)\b""",
            RegexOption.IGNORE_CASE,
        )
        // Hindi and Thai have no word boundary a regex knows (Thai writes no spaces), so their words are looked for as they are written.
        val forbiddenHindi = listOf("कानून", "क़ानून", "विधि", "न्यायालय", "अदालत", "क्षेत्राधिकार", "उपभोक्ता", "भारत", "अधिनियम")
        val forbiddenThai = listOf("กฎหมาย", "ศาล", "เขตอำนาจ", "ผู้บริโภค", "ประเทศไทย", "พระราชบัญญัติ", "นิติ")
        // Korean joins its particles to the word, so its words are looked for as they are written too.
        val forbiddenKorean = listOf("법률", "법령", "법적", "법원", "재판", "관할", "소비자", "대한민국", "한국")
        for ((name, text) in listOf("pt" to portuguese, "en" to english, "es" to spanish, "it" to italian, "hi" to hindi, "th" to thai, "de" to german, "fr" to french, "id" to indonesian, "ko" to korean)) {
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
            for (word in forbiddenHindi + forbiddenThai + forbiddenKorean) assertFalse("$name names '$word'", word in mine)
        }
    }

    @Test
    fun `the terms speak of no service the app does not have, and no longer speak of editions`() {
        // Version 3 (28/10/2026) still stands. Since 0.3.0 (one app) there are no editions, and since the removal of the accessibility service
        // (03/11/2026) the terms have no clause about one: the version and the date did not change, the clause only said less than the app does.
        val all = mapOf("pt" to portuguese, "en" to english, "es" to spanish, "it" to italian, "hi" to hindi, "th" to thai, "de" to german, "fr" to french, "id" to indonesian, "ko" to korean)
        for ((lang, text) in all) {
            assertFalse("$lang: no service left", Regex("(?i)accessib|acessibil|accesibil").containsMatchIn(text))
            assertFalse("$lang: no voice apps named", listOf("WhatsApp", "Telegram", "Signal").any { it in text })
            assertFalse("$lang: no edition left", Regex("(?i)edi[cç][ãa]o|edici[oó]n|edition|edizione|\\blite\\b|completa").containsMatchIn(text))
            assertFalse("$lang: no service left, in its own script", listOf("एक्सेसिबिलिटी", "सुलभता", "การช่วยเหลือพิเศษ", "การช่วยการเข้าถึง", "접근성", "에디션").any { it in text })
        }
    }
}
