package com.reau.app.ui

import com.reau.app.settings.AppLanguage
import com.reau.app.settings.Terms
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The choice of the app's language is one line that opens a list (the phone's own on top, then each language in its own), and the
 * terms of use at the gate open in the app's language with a line that opens the list of the languages that have terms (15/12/2026).
 * The screens are drawn on a device (SettingsScreenTest, TermsScreenTest); here the decisions are held where the build can read them.
 */
class LanguageChoiceTest {
    private val settings = File("src/main/java/com/reau/app/ui/SettingsScreen.kt").readText()
    private val terms = File("src/main/java/com/reau/app/ui/TermsScreen.kt").readText()
    private val languageGroup = settings.substringAfter("private fun LanguageGroup(").substringBefore("/** The strip on top")

    private fun strings(dir: String, file: String = "strings.xml") = File("src/main/res/$dir/$file").readText()

    @Test
    fun `the language is one line with the language in use, which opens a list of all the languages with the chosen one marked`() {
        assertTrue(languageGroup.isNotBlank())
        assertFalse("no segments any more", "SegmentedRow" in languageGroup)
        assertTrue("the line shows the language in use, in its own", "stringResource(chosen.nameRes)" in languageGroup)
        assertTrue("a tap on the line opens the list", """{ choosing = true }, "language",""" in languageGroup)
        assertTrue("the line still applies at once", "now = true" in languageGroup)
        assertTrue("the list has every language, the phone's own first", "val all = AppLanguage.entries\n" in languageGroup)
        assertEquals(AppLanguage.AUTO, AppLanguage.entries.first())
        assertTrue(
            "each option is written in its own language and tagged language_<NAME>; the chosen one is marked",
            """all.map { stringResource(it.nameRes) to "language_${'$'}{it.name}" }, all.indexOf(chosen),""" in languageGroup,
        )
        assertTrue("the list has its own tag", """tag = "language_sheet"""" in languageGroup)
    }

    @Test
    fun `a tap on a language applies it, shows it in the line and closes the list`() {
        assertTrue(languageGroup, "choosing = false\n                chosen = all[it]\n                onLanguage(chosen)\n" in languageGroup)
        assertTrue("dismissing closes it without a choice", "{ choosing = false }, tag" in languageGroup)
    }

    @Test
    fun `the list is not kept with the screen, which the system recreates right after a choice`() {
        assertTrue("var choosing by remember { mutableStateOf(false) }" in languageGroup)
        assertFalse("rememberSaveable" in languageGroup)
    }

    @Test
    fun `the line counts no languages in any language of the app, and the phone's own is worded as such`() {
        val numbers = Regex("""\d|\b(one of the five|cinco|cinque|five|पाँच|seis|sei|six|neun|zehn|fünf|sechs|neuf|dix|cinq|sembilan|sepuluh|lima|enam)\b""", RegexOption.IGNORE_CASE)
        for (dir in listOf("values", "values-pt", "values-es", "values-hi", "values-it", "values-th", "values-de", "values-fr", "values-in", "values-ko")) {
            val sub = Regex("""name="language_sub">([^<]+)<""").find(strings(dir, "strings_language.xml"))!!.groupValues[1]
            assertFalse("$dir: '$sub' counts the languages", numbers.containsMatchIn(sub))
        }
        val auto = mapOf(
            "values" to "Automatic", "values-pt" to "Automático", "values-es" to "Automático",
            "values-hi" to "स्वचालित", "values-it" to "Automatica", "values-th" to "อัตโนมัติ",
            "values-de" to "Automatisch", "values-fr" to "Automatique", "values-in" to "Otomatis",
            "values-ko" to "자동",
        )
        for ((dir, text) in auto) {
            assertTrue("$dir says '$text'", """<string name="language_auto">$text</string>""" in strings(dir, "strings_language.xml"))
        }
    }

    @Test
    fun `the terms open in the app's language and give the rider the other languages only at the gate`() {
        assertTrue("val appText = Terms.languageOf(appLanguage)" in terms)
        assertTrue("var picked by rememberSaveable { mutableStateOf(appText.name) }" in terms)
        assertTrue(
            "from the settings it is the app's language alone",
            "val language = if (gate) AppLanguage.entries.firstOrNull { it.name == picked && it in Terms.TEXTS } ?: appText else appText" in terms,
        )
        assertTrue("the line to another language is the gate's", "if (gate) OtherLanguage(stringResource(R.string.terms_other_language)) { choosing = true }" in terms)
        assertTrue("so is the list", "if (gate && choosing) {" in terms)
        assertFalse("no tabs", "TabRail" in terms)
    }

    @Test
    fun `the list of the terms has only the languages that have terms, a tap changes the text and the buttons follow it`() {
        assertTrue("val offered = Terms.TEXTS.keys.toList()" in terms)
        assertTrue("""offered.map { stringResource(it.nameRes) to "terms_lang_${'$'}{it.name.lowercase()}" }, offered.indexOf(language),""" in terms)
        assertTrue("{ choosing = false; picked = offered[it].name }, { choosing = false }, tag = \"terms_lang_sheet\"," in terms)
        assertTrue("the buttons speak the language of the text", "TermsFoot(readToEnd, Terms.TEXTS.getValue(language), scroll, onAccept, onDecline)" in terms)
        assertTrue("the text is the one of the language", "remember(language) { Terms.load(context, Terms.TEXTS.getValue(language).asset) }" in terms)
    }

    @Test
    fun `changing the language of the terms does not clear that they were read`() {
        assertTrue("var readToEnd by rememberSaveable { mutableStateOf(false) }" in terms)
        assertFalse("readToEnd is not tied to the language", Regex("""readToEnd by rememberSaveable\(""").containsMatchIn(terms))
        assertTrue("LaunchedEffect(Unit) { snapshotFlow { !scroll.canScrollForward }.collect { if (it) readToEnd = true } }" in terms)
    }

    @Test
    fun `each text names, between quotes, the button that accepts it, in the words the button has`() {
        val values = strings("values")
        for ((language, text) in Terms.TEXTS) {
            val code = language.name.lowercase()
            val accept = Regex("""name="terms_accept_$code" translatable="false">([^<]+)<""").find(values)!!.groupValues[1]
            val asset = File("src/main/assets/${text.asset}").readText()
            assertTrue("$language: the text does not name \"$accept\"", "\"$accept\"" in asset)
        }
    }

    @Test
    fun `each text says that the license's English text is the one that applies and that a translation is only a help`() {
        val says = mapOf(
            AppLanguage.PT to "O texto em inglês da licença é o que vale; qualquer tradução é só uma ajuda.",
            AppLanguage.EN to "The license's English text is the one that applies; any translation is only an aid.",
            AppLanguage.ES to "El texto de la licencia en inglés es el que vale; cualquier traducción es solo una ayuda.",
            AppLanguage.IT to "Il testo inglese della licenza è quello che vale; qualsiasi traduzione è solo un aiuto.",
            AppLanguage.HI to "लाइसेंस का अंग्रेज़ी पाठ ही मान्य है; कोई भी अनुवाद केवल सहायता के लिए है।",
            AppLanguage.TH to "ข้อความภาษาอังกฤษของสัญญาอนุญาตคือฉบับที่มีผลใช้ คำแปลใด ๆ เป็นเพียงตัวช่วยเท่านั้น",
            AppLanguage.DE to "Maßgeblich ist der englische Text der Lizenz; jede Übersetzung ist nur eine Hilfe.",
            AppLanguage.FR to "Le texte anglais de la licence est celui qui fait foi ; toute traduction n'est qu'une aide.",
            AppLanguage.ID to "Teks lisensi dalam bahasa Inggris adalah yang berlaku; terjemahan apa pun hanyalah bantuan.",
            AppLanguage.KO to "적용되는 것은 라이선스의 영어 원문이며, 번역은 이해를 돕기 위한 것일 뿐입니다.",
        )
        assertEquals(Terms.TEXTS.keys, says.keys)
        for ((language, sentence) in says) {
            val asset = File("src/main/assets/${Terms.TEXTS.getValue(language).asset}").readText()
            assertTrue("$language: '$sentence'", sentence in asset)
        }
    }

    @Test
    fun `the privacy pages link the terms of every language, the Italian, the German, the French, the Hindi, the Thai, the Indonesian and the Korean ones too`() {
        for (page in listOf("en", "pt", "es", "it", "de", "fr", "hi", "th", "id", "ko").map { "docs/$it/privacy.html" }) {
            val html = File("../$page").readText()
            for (file in listOf("TERMS_OF_USE.md", "TERMS_OF_USE.pt-br.md", "TERMS_OF_USE.es.md", "TERMS_OF_USE.it.md", "TERMS_OF_USE.de.md", "TERMS_OF_USE.fr.md", "TERMS_OF_USE.hi.md", "TERMS_OF_USE.th.md", "TERMS_OF_USE.id.md", "TERMS_OF_USE.ko.md")) {
                assertTrue("$page does not link $file", "main/$file\"" in html)
            }
            // Each link is written in the language of its text, as the others are.
            assertTrue(page, "TERMS_OF_USE.hi.md\">उपयोग की शर्तें (हिन्दी)</a>" in html)
            assertTrue(page, "TERMS_OF_USE.th.md\">ข้อกำหนดการใช้งาน (ไทย)</a>" in html)
            assertTrue(page, "TERMS_OF_USE.de.md\">Nutzungsbedingungen (Deutsch)</a>" in html)
            assertTrue(page, "TERMS_OF_USE.fr.md\">Conditions d’utilisation (français)</a>" in html)
            assertTrue(page, "TERMS_OF_USE.id.md\">Ketentuan penggunaan (Bahasa Indonesia)</a>" in html)
            assertTrue(page, "TERMS_OF_USE.ko.md\">이용 약관 (한국어)</a>" in html)
        }
    }
}
