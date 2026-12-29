package com.reau.app.settings

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The app's texts in its ten languages (English is the base, `values/`; Portuguese is `values-pt/`; Spanish is `values-es/`; Hindi, Italian, Thai, German, French and Indonesian are `values-hi/`, `values-it/`, `values-th/`, `values-de/`, `values-fr/` and
 * `values-in/` (the old code of the Indonesian folder: it is what Android's own Locale answers), and Korean is `values-ko/` (19/12/2026), none yet
 * read by a native speaker): every text is in all ten, with the same placeholders (and the same escapes, tags and counts of lines, in Hindi and Italian too), and no English text is still Portuguese. A text added in one language only, or with a
 * `%1$s` lost in the translation, would show as a crash or as a gap in one language only.
 */
class StringsParityTest {
    private class Text(val name: String, val translatable: Boolean, val value: String, val plural: Boolean = false)

    private fun read(folder: String): Map<String, Text> {
        val files = File("src/main/res/$folder").listFiles { f -> f.name.startsWith("strings") && f.extension == "xml" }.orEmpty()
        val texts = mutableMapOf<String, Text>()
        for (file in files) {
            val xml = file.readText()
            Regex("""<string name="([^"]+)"( translatable="false")?>(.*?)</string>""").findAll(xml).forEach {
                texts[it.groupValues[1]] = Text(it.groupValues[1], it.groupValues[2].isEmpty(), it.groupValues[3])
            }
            Regex("""<plurals name="([^"]+)">(.*?)</plurals>""", RegexOption.DOT_MATCHES_ALL).findAll(xml).forEach {
                texts[it.groupValues[1]] = Text(it.groupValues[1], true, it.groupValues[2], plural = true)
            }
        }
        return texts
    }

    /**
     * [text] without the names of people, which are the same in every language and keep their own accents. Only the credits' texts drop the people's names (André Rinas, and who is thanked) and the Instagram
     * handle of the group's creator: anywhere else a name-like word is still checked. The credits' keys are `credits_*` (the page's texts) and `credit_*` (`credit_role_*`, `credit_holder_*`, `credit_name_*`,
     * `credit_licence`: the rows of the projects); a key that merely starts with those letters ("creditor_...") is not one of them.
     */
    private fun names(key: String, text: String) =
        if (!key.startsWith("credit_") && !key.startsWith("credits_")) text
        else (Credits.THANKED + "André Rinas" + "(IG:\u00A0@pessoa.trips)" + "(IG\u00A0:\u00A0@pessoa.trips)").fold(text) { left, name -> left.replace(name, "") }

    /**
     * Texts that are in English in the eight languages besides Portuguese until they are translated: the checks for another language pass them over. Each is in the
     * list for who translates; once one is translated, it leaves this set ([`a text waiting for its translation is the English one, and no other`]).
     */
    private val waiting = setOf("trip_hide_kept", "trip_share_long_stop", "trip_video_moving", "trip_video_full_sub", "trip_video_smaller")

    private val english = read("values")
    private val portuguese = read("values-pt")
    private val spanish = read("values-es")
    private val hindi = read("values-hi")
    private val italian = read("values-it")
    private val thai = read("values-th")
    private val german = read("values-de")
    private val french = read("values-fr")
    private val indonesian = read("values-in")
    private val korean = read("values-ko")
    private val placeholder = Regex("""%(?:\d+\$)?[sdfx%]""")

    @Test
    fun `a name is dropped only from the credits' texts, in a text of any other key it is still checked`() {
        val thanks = "Obrigado, <b>João Henrique</b> e <b>Léo Amato</b> (IG:\u00A0@pessoa.trips), André Rinas"
        for (key in listOf("credits_thanks_road", "credit_role_x", "credit_holder_x", "credit_name_x", "credit_licence")) {
            assertFalse("$key: the names go", Regex("[ãõçéáÃÕÇ]").containsMatchIn(names(key, thanks).replace("Obrigado", "")))
            assertFalse("$key: the Instagram handle goes", names(key, thanks).contains("@pessoa.trips"))
        }
        for (key in listOf("faq_a1", "settings_title", "creditor_note", "credited_by", "credit", "support_credits_x")) {
            assertEquals("$key: nothing is dropped", thanks, names(key, thanks))
            assertTrue("$key: the accents of the name are still there to be checked", Regex("[ãõçÃÕÇ]").containsMatchIn(names(key, "<b>João Henrique</b>")))
        }
    }

    @Test
    fun `every translatable text is in both languages`() {
        val translatableEnglish = english.filterValues { it.translatable }.keys
        val translatablePortuguese = portuguese.filterValues { it.translatable }.keys
        assertEquals("only in English: ${translatableEnglish - translatablePortuguese}", emptySet<String>(), translatableEnglish - translatablePortuguese)
        assertEquals("only in Portuguese: ${translatablePortuguese - translatableEnglish}", emptySet<String>(), translatablePortuguese - translatableEnglish)
        assertTrue(translatableEnglish.size > 600)
    }

    @Test
    fun `a text keeps its placeholders in the translation`() {
        for ((name, pt) in portuguese) {
            val en = english[name] ?: continue
            fun marks(text: Text) = placeholder.findAll(text.value).map { it.value }.sorted().toList().let { if (pt.plural) it.distinct() else it }
            assertEquals("$name: placeholders", marks(pt), marks(en))
        }
    }

    @Test
    fun `no English text is still Portuguese`() {
        val portugueseLetters = Regex("[ãõçÃÕÇ]")
        val portugueseWords = Regex("""\b(você|não|para o|para a|com o|com a|uma|isso|está|são|painel|ligação|moto|ajustes|chave|quando|enquanto)\b""", RegexOption.IGNORE_CASE)
        for ((name, en) in english) {
            if (!en.translatable) continue
            val text = names(name, en.value)
            assertTrue("$name looks Portuguese: ${en.value.take(80)}", !portugueseLetters.containsMatchIn(text) && !portugueseWords.containsMatchIn(text))
        }
    }

    @Test
    fun `an English text is not the Portuguese one, except names and numbers that are the same word in both`() {
        val same = setOf(
            "app_name", "language_pt", "language_en", "language_es",
        )
        val equal = english.filter { (name, en) -> en.translatable && name !in same && portuguese[name]?.value == en.value && en.value.any { it.isLetter() } }
        // Words that are the same in both languages (Wi-Fi, Android Auto, Gemini, ...) are fine; this list only shows what to look at.
        assertTrue("same in both languages, check they are not untranslated: ${equal.keys}", equal.size < 60)
    }

    @Test
    fun `every translatable text is in Spanish too`() {
        val translatableEnglish = english.filterValues { it.translatable }.keys
        val translatableSpanish = spanish.filterValues { it.translatable }.keys
        assertEquals("only in English: ${translatableEnglish - translatableSpanish}", emptySet<String>(), translatableEnglish - translatableSpanish)
        assertEquals("only in Spanish: ${translatableSpanish - translatableEnglish}", emptySet<String>(), translatableSpanish - translatableEnglish)
    }

    @Test
    fun `a text keeps its placeholders in the Spanish translation`() {
        for ((name, es) in spanish) {
            val en = english[name] ?: continue
            fun marks(text: Text) = placeholder.findAll(text.value).map { it.value }.sorted().toList().let { if (es.plural) it.distinct() else it }
            assertEquals("$name: placeholders", marks(es), marks(en))
        }
    }

    @Test
    fun `no Spanish text is Portuguese`() {
        val portugueseLetters = Regex("[ãõÃÕ]")
        val portugueseWords = Regex("""\b(você|não|isso|são|painel|ligação|enquanto)\b""", RegexOption.IGNORE_CASE)
        for ((name, es) in spanish) {
            if (!es.translatable) continue
            val text = names(name, es.value)
            assertTrue("$name looks Portuguese: ${es.value.take(80)}", !portugueseLetters.containsMatchIn(text) && !portugueseWords.containsMatchIn(text))
        }
    }

    @Test
    fun `a Spanish text is not the English one, except names and numbers that are the same word in both`() {
        val same = setOf("app_name", "language_pt", "language_en", "language_es")
        val equal = english.filter { (name, en) -> en.translatable && name !in same && spanish[name]?.value == en.value && en.value.any { it.isLetter() } }
        // Words that are the same in both languages (Wi-Fi, Android Auto, Gemini, ...) are fine; this list only shows what to look at.
        assertTrue("same in both languages, check they are not untranslated: ${equal.keys}", equal.size < 60)
    }

    @Test
    fun `every translatable text is in Hindi too, and no Hindi text is a name that English does not have`() {
        val translatableEnglish = english.filterValues { it.translatable }.keys
        val translatableHindi = hindi.filterValues { it.translatable }.keys
        assertEquals("only in English: ${translatableEnglish - translatableHindi}", emptySet<String>(), translatableEnglish - translatableHindi)
        assertEquals("only in Hindi: ${translatableHindi - translatableEnglish}", emptySet<String>(), translatableHindi - translatableEnglish)
        assertEquals("a text that English marks translatable=false must not be in Hindi", emptySet<String>(), hindi.keys - translatableEnglish)
    }

    @Test
    fun `every format mark of a Hindi text is the English one, the same number of times`() {
        val formatMark = Regex("""%(?:\d+\$)?[-#+ 0,(]*\d*(?:\.\d+)?[sdfxXoeEgGcb%nS]""")
        for ((name, hi) in hindi) {
            val en = english[name] ?: continue
            fun marks(text: Text) = formatMark.findAll(text.value).map { it.value }.sorted().toList()
            if (hi.plural) {
                // The plural's items: each one has the marks of the English `other`, and the set of marks is the same.
                val items = Regex("""<item quantity="(\w+)">(.*?)</item>""", RegexOption.DOT_MATCHES_ALL).findAll(hi.value).associate { it.groupValues[1] to it.groupValues[2] }
                assertEquals("$name: Hindi plural forms (one and other only)", setOf("one", "other"), items.keys)
                val enItems = Regex("""<item quantity="(\w+)">(.*?)</item>""", RegexOption.DOT_MATCHES_ALL).findAll(en.value).associate { it.groupValues[1] to it.groupValues[2] }
                for ((quantity, text) in items) {
                    val expected = formatMark.findAll(enItems.getValue("other")).map { it.value }.toSet()
                    assertEquals("$name/$quantity: marks", expected, formatMark.findAll(text).map { it.value }.toSet())
                }
            } else {
                assertEquals("$name: format marks", marks(en), marks(hi))
            }
        }
    }

    @Test
    fun `a Hindi text keeps the line breaks, the escaped quotes, the entities and the tags of the English one`() {
        for ((name, hi) in hindi) {
            val en = english[name] ?: continue
            if (hi.plural) continue
            fun count(text: Text, token: String) = Regex(Regex.escape(token)).findAll(text.value).count()
            // English may use the curly quotes where Hindi writes none, but an escaped quote is always one of a pair.
            assertEquals("$name: an escaped quote without its pair", 0, count(hi, "\\\"") % 2)
            for (token in listOf("\\n", "&amp;", "&lt;", "&gt;", "<b>", "</b>", "<i>", "</i>", "…", "⋮", "→")) {
                assertEquals("$name: $token", count(en, token), count(hi, token))
            }
            assertFalse("$name: an apostrophe not escaped", Regex("""(?<!\\)'""").containsMatchIn(hi.value))
        }
    }

    @Test
    fun `Hindi texts are in Devanagari, and the ones that are not are only names, units and codes that English has too`() {
        val devanagari = Regex("[\u0900-\u097F]")
        val latinOnly = hindi.filter { (name, hi) -> hi.translatable && !devanagari.containsMatchIn(hi.value) && hi.value.any { it.isLetter() } }
        for ((name, hi) in latinOnly) {
            assertEquals("$name is Latin only but is not the English text (untranslated, or a name?)", english.getValue(name).value, hi.value)
        }
        assertTrue("Latin-only texts, check they are names or codes: ${latinOnly.keys}", latinOnly.size < 40)
        val devanagariDigits = Regex("[\u0966-\u096F]")
        for ((name, hi) in hindi) assertFalse("$name has Devanagari digits (the numbers are ASCII everywhere)", devanagariDigits.containsMatchIn(hi.value))
    }

    @Test
    fun `no Hindi text is still the Portuguese, Spanish or English sentence`() {
        val shared = Regex("""[A-Za-zÀ-ÿ]{4,}(?:\s+[A-Za-zÀ-ÿ]{3,}){3,}""")
        for ((name, hi) in hindi) {
            if (!hi.translatable || name in waiting) continue
            // Four Latin words in a row only in the lines that quote what Android Auto or Android show in English.
            val runs = shared.findAll(hi.value.replace(Regex("""\\"[^"]*\\""""), "").replace(Regex("""<[^>]+>"""), "")).map { it.value }.toList()
            val holder = name.startsWith("credit_holder_") || name.startsWith("credit_name_")
            assertTrue("$name has a run of Latin words (left in English?): $runs", runs.isEmpty() || holder)
        }
    }

    @Test
    fun `the wind points are the sixteen of the compass in Hindi too`() {
        val extra = File("src/main/res/values-hi/strings_extra.xml").readText()
        val items = Regex("""<string-array name="wind_points">(.*?)</string-array>""", RegexOption.DOT_MATCHES_ALL).find(extra)!!.groupValues[1]
        assertEquals(16, Regex("<item>").findAll(items).count())
    }

    @Test
    fun `the Hindi files carry the note that no native speaker has read them`() {
        for (file in File("src/main/res/values-hi").listFiles { f -> f.extension == "xml" && "<string" in f.readText() }.orEmpty()) {
            assertTrue("${file.name}: the note", file.readText().contains("Tradução sem revisão de falante nativo (25/11/2026)."))
        }
    }

    @Test
    fun `every translatable text is in Italian too, and no Italian text is a name that English does not have`() {
        val translatableEnglish = english.filterValues { it.translatable }.keys
        val translatableItalian = italian.filterValues { it.translatable }.keys
        assertEquals("only in English: ${translatableEnglish - translatableItalian}", emptySet<String>(), translatableEnglish - translatableItalian)
        assertEquals("only in Italian: ${translatableItalian - translatableEnglish}", emptySet<String>(), translatableItalian - translatableEnglish)
        assertEquals("a text that English marks translatable=false must not be in Italian", emptySet<String>(), italian.keys - translatableEnglish)
        assertTrue(translatableItalian.size > 1300)
    }

    @Test
    fun `every format mark of an Italian text is the English one, the same number of times, and a plural has one and other`() {
        val formatMark = Regex("""%(?:\d+\$)?[-#+ 0,(]*\d*(?:\.\d+)?[sdfxXoeEgGcb%nS]""")
        for ((name, it) in italian) {
            val en = english[name] ?: continue
            if (it.plural) {
                val items = Regex("""<item quantity="(\w+)">(.*?)</item>""", RegexOption.DOT_MATCHES_ALL).findAll(it.value).associate { m -> m.groupValues[1] to m.groupValues[2] }
                assertEquals("$name: Italian plural forms (one, many and other: lint asks for many in Italian)", setOf("one", "many", "other"), items.keys)
                val expected = formatMark.findAll(Regex("""<item quantity="other">(.*?)</item>""", RegexOption.DOT_MATCHES_ALL).find(en.value)!!.groupValues[1]).map { m -> m.value }.toSet()
                for ((quantity, text) in items) assertEquals("$name/$quantity: marks", expected, formatMark.findAll(text).map { m -> m.value }.toSet())
            } else {
                assertEquals("$name: format marks", formatMark.findAll(en.value).map { m -> m.value }.sorted().toList(), formatMark.findAll(it.value).map { m -> m.value }.sorted().toList())
            }
        }
    }

    @Test
    fun `an Italian text keeps the line breaks, the escaped quotes, the entities and the tags of the English one, and escapes its apostrophes`() {
        for ((name, it) in italian) {
            val en = english[name] ?: continue
            if (it.plural) continue
            fun count(text: Text, token: String) = Regex(Regex.escape(token)).findAll(text.value).count()
            assertEquals("$name: an escaped quote without its pair", 0, count(it, "\\\"") % 2)
            for (token in listOf("\\n", "&amp;", "&lt;", "&gt;", "<b>", "</b>", "<i>", "</i>", "…", "⋮", "→")) {
                assertEquals("$name: $token", count(en, token), count(it, token))
            }
            assertFalse("$name: an apostrophe not escaped", Regex("""(?<!\\)'""").containsMatchIn(it.value))
            assertFalse("$name: a typographic apostrophe (the Italian one is written \\')", it.value.contains('\u2019'))
        }
    }

    @Test
    fun `no Italian text is Portuguese, Spanish or English, and none is the English one but the names and codes that are the same word`() {
        val foreignLetters = Regex("[ãõçñ¿¡ÃÕÇÑ]")
        val quoted = Regex("""\\"[^"]*\\"|“[^”]*”|<[^>]+>""")
        for ((name, it) in italian) {
            if (!it.translatable || name in waiting) continue
            val text = names(name, it.value).replace(quoted, "")
            assertFalse("$name has a letter the Italian does not use: ${it.value.take(80)}", foreignLetters.containsMatchIn(text))
            // "moto" is Italian too (a motorbike), so it is not among the words that give another language away.
            assertFalse("$name looks like another language: ${it.value.take(80)}", Regex("""\b(você|não|isso|painel|ajustes|para o|para a|com o|com a|usted|tablero|the|and|with|your|when)\b""", RegexOption.IGNORE_CASE).containsMatchIn(text))
        }
        val equal = english.filter { (name, en) -> en.translatable && italian[name]?.value == en.value && en.value.any { c -> c.isLetter() } }
        assertTrue("same as English, check they are not untranslated: ${equal.keys}", equal.size < 70)
    }

    @Test
    fun `the wind points are the sixteen of the compass in Italian too, with the Italian west`() {
        val extra = File("src/main/res/values-it/strings_extra.xml").readText()
        val items = Regex("""<string-array name="wind_points">(.*?)</string-array>""", RegexOption.DOT_MATCHES_ALL).find(extra)!!.groupValues[1]
        val points = Regex("""<item>(.*?)</item>""").findAll(items).map { it.groupValues[1] }.toList()
        assertEquals(16, points.size)
        assertEquals("O", points[12])
        assertEquals("SSO", points[9])
        assertTrue("no W in Italian", points.none { 'W' in it })
    }

    @Test
    fun `the Italian files carry the note that no native speaker has read them`() {
        for (file in File("src/main/res/values-it").listFiles { f -> f.extension == "xml" && "<string" in f.readText() }.orEmpty()) {
            assertTrue("${file.name}: the note", file.readText().contains("Traduzione senza revisione di madrelingua (15/12/2026)."))
        }
        for (file in File("src/debug/res/values-it").listFiles { f -> f.extension == "xml" }.orEmpty()) {
            assertTrue("debug ${file.name}: the note", file.readText().contains("Traduzione senza revisione di madrelingua (15/12/2026)."))
        }
    }

    @Test
    fun `every translatable text is in Thai too, and no Thai text is a name that English does not have`() {
        val translatableEnglish = english.filterValues { it.translatable }.keys
        val translatableThai = thai.filterValues { it.translatable }.keys
        assertEquals("only in English: ${translatableEnglish - translatableThai}", emptySet<String>(), translatableEnglish - translatableThai)
        assertEquals("only in Thai: ${translatableThai - translatableEnglish}", emptySet<String>(), translatableThai - translatableEnglish)
        assertEquals("a text that English marks translatable=false must not be in Thai", emptySet<String>(), thai.keys - translatableEnglish)
        assertTrue(translatableThai.size > 1300)
    }

    @Test
    fun `every format mark of a Thai text is the English one, the same number of times, and a plural has only other, the one form Thai has`() {
        val formatMark = Regex("""%(?:\d+\$)?[-#+ 0,(]*\d*(?:\.\d+)?[sdfxXoeEgGcb%nS]""")
        for ((name, th) in thai) {
            val en = english[name] ?: continue
            if (th.plural) {
                val items = Regex("""<item quantity="(\w+)">(.*?)</item>""", RegexOption.DOT_MATCHES_ALL).findAll(th.value).associate { m -> m.groupValues[1] to m.groupValues[2] }
                assertEquals("$name: Thai plural forms (other only)", setOf("other"), items.keys)
                val expected = formatMark.findAll(Regex("""<item quantity="other">(.*?)</item>""", RegexOption.DOT_MATCHES_ALL).find(en.value)!!.groupValues[1]).map { m -> m.value }.toSet()
                for ((quantity, text) in items) assertEquals("$name/$quantity: marks", expected, formatMark.findAll(text).map { m -> m.value }.toSet())
            } else {
                assertEquals("$name: format marks", formatMark.findAll(en.value).map { m -> m.value }.sorted().toList(), formatMark.findAll(th.value).map { m -> m.value }.sorted().toList())
            }
        }
    }

    @Test
    fun `a Thai text keeps the line breaks, the escaped quotes, the entities and the tags of the English one, and has no unescaped apostrophe`() {
        for ((name, th) in thai) {
            val en = english[name] ?: continue
            if (th.plural) continue
            fun count(text: Text, token: String) = Regex(Regex.escape(token)).findAll(text.value).count()
            assertEquals("$name: an escaped quote without its pair", 0, count(th, "\\\"") % 2)
            for (token in listOf("\\n", "&amp;", "&lt;", "&gt;", "<b>", "</b>", "<i>", "</i>", "…", "⋮", "→")) {
                assertEquals("$name: $token", count(en, token), count(th, token))
            }
            assertFalse("$name: an apostrophe not escaped", Regex("""(?<!\\)'""").containsMatchIn(th.value))
        }
    }

    @Test
    fun `no Thai text is Portuguese, Spanish or English, and none is the English one but the names and codes that are the same word`() {
        val foreignLetters = Regex("[ãõçñ¿¡ÃÕÇÑáéíóúàèìòù]")
        val quoted = Regex("""\\"[^"]*\\"|“[^”]*”|<[^>]+>""")
        for ((name, th) in thai) {
            if (!th.translatable || name in waiting) continue
            // A person's name is the same in every language (André Rinas, in the credits).
            val text = names(name, th.value.replace(quoted, "")) // a person's name is the same in every language (André Rinas, and who is thanked in the credits)
            assertFalse("$name has a letter the Thai text does not use: ${th.value.take(80)}", foreignLetters.containsMatchIn(text))
            assertTrue("$name has no Thai letter: ${th.value.take(80)}", th.value.any { c -> c in '\u0E01'..'\u0E5B' } || english[name]?.value == th.value)
            assertFalse("$name looks like another language: ${th.value.take(80)}", Regex("""\b(você|não|isso|painel|ajustes|para o|para a|com o|com a|usted|tablero|the|and|with|your|when)\b""", RegexOption.IGNORE_CASE).containsMatchIn(text))
        }
        val equal = english.filter { (name, en) -> en.translatable && thai[name]?.value == en.value && en.value.any { c -> c.isLetter() } }
        assertTrue("same as English, check they are not untranslated: ${equal.keys}", equal.size < 40)
    }

    @Test
    fun `the wind points are the sixteen of the compass in Thai too, kept as the compass letters`() {
        val extra = File("src/main/res/values-th/strings_extra.xml").readText()
        val items = Regex("""<string-array name="wind_points">(.*?)</string-array>""", RegexOption.DOT_MATCHES_ALL).find(extra)!!.groupValues[1]
        val points = Regex("""<item>(.*?)</item>""").findAll(items).map { it.groupValues[1] }.toList()
        assertEquals(16, points.size)
        assertEquals("W", points[12])
        assertEquals("SSW", points[9])
    }

    @Test
    fun `the Thai files carry the note that no native speaker has read them`() {
        for (file in File("src/main/res/values-th").listFiles { f -> f.extension == "xml" && "<string" in f.readText() }.orEmpty()) {
            assertTrue("${file.name}: the note", file.readText().contains("การแปลนี้ยังไม่ได้ผ่านการตรวจโดยเจ้าของภาษา (15/12/2026)"))
        }
        for (file in File("src/debug/res/values-th").listFiles { f -> f.extension == "xml" }.orEmpty()) {
            assertTrue("debug ${file.name}: the note", file.readText().contains("การแปลนี้ยังไม่ได้ผ่านการตรวจโดยเจ้าของภาษา (15/12/2026)"))
        }
    }

    @Test
    fun `a Thai text keeps no full stop at the end of a sentence and no space inside the Thai letters is added by a line break`() {
        for ((name, th) in thai) {
            if (!th.translatable || th.plural) continue
            assertFalse("$name: Thai has no full stop: ${th.value.take(80)}", Regex("""[\u0E01-\u0E5B]\.(\s|$)""").containsMatchIn(th.value.replace("กม.", "กม").replace("ม.", "ม").replace("ล.", "ล")))
        }
    }

    // -- German, French and Indonesian (16/12/2026), and Korean (19/12/2026) -------------------------------------------------------------------------------

    private val formatMark = Regex("""%(?:\d+\$)?[-#+ 0,(]*\d*(?:\.\d+)?[sdfxXoeEgGcb%nS]""")
    private val pluralItem = Regex("""<item quantity="(\w+)">(.*?)</item>""", RegexOption.DOT_MATCHES_ALL)

    /** Each new language: its folder, its words for the note, the plural forms CLDR gives it, the letters it must not have and the words that would give another language away. */
    private class NewLanguage(val name: String, val folder: String, val texts: Map<String, Text>, val forms: Set<String>, val note: String, val foreignLetters: Regex, val foreignWords: Regex)

    private val newLanguages = listOf(
        NewLanguage("German", "values-de", german, setOf("one", "other"), "Übersetzung ohne Prüfung durch Muttersprachler (16/12/2026).", Regex("[ãõçñ¿¡ÃÕÇÑ]"),
            Regex("""\b(você|não|isso|painel|ajustes|para o|para a|com o|com a|usted|tablero|the|and|with|your|when)\b""", RegexOption.IGNORE_CASE)),
        NewLanguage("French", "values-fr", french, setOf("one", "many", "other"), "Traduction sans relecture par un locuteur natif (16/12/2026).", Regex("[ãõñ¿¡ÃÕÑ]"),
            Regex("""\b(você|não|isso|painel|ajustes|para o|para a|com o|com a|usted|tablero|the|and|with|your|when)\b""", RegexOption.IGNORE_CASE)),
        NewLanguage("Indonesian", "values-in", indonesian, setOf("other"), "Terjemahan tanpa tinjauan penutur asli (16/12/2026).", Regex("[ãõçñ¿¡ÃÕÇÑáéíóúàèìòùâêôäöü]"),
            Regex("""\b(você|não|isso|painel|ajustes|para o|para a|com o|com a|usted|tablero|the|and|with|your|when)\b""", RegexOption.IGNORE_CASE)),
        // Korean (19/12/2026), the tenth language: one plural form, as Thai and Indonesian; no accented Latin letter outside the names of people.
        NewLanguage("Korean", "values-ko", korean, setOf("other"), "원어민 검수를 거치지 않은 번역입니다 (19/12/2026).", Regex("[ãõçñ¿¡ÃÕÇÑáéíóúàèìòùâêôäöü]"),
            Regex("""\b(você|não|isso|painel|ajustes|para o|para a|com o|com a|usted|tablero|the|and|with|your|when)\b""", RegexOption.IGNORE_CASE)),
    )

    @Test
    fun `every translatable text is in German, French, Indonesian and Korean too, and none is a name that English does not have`() {
        val translatableEnglish = english.filterValues { it.translatable }.keys
        for (language in newLanguages) {
            val translatable = language.texts.filterValues { it.translatable }.keys
            assertEquals("${language.name}: only in English: ${translatableEnglish - translatable}", emptySet<String>(), translatableEnglish - translatable)
            assertEquals("${language.name}: only in ${language.name}: ${translatable - translatableEnglish}", emptySet<String>(), translatable - translatableEnglish)
            assertEquals("a text that English marks translatable=false must not be in ${language.name}", emptySet<String>(), language.texts.keys - translatableEnglish)
            assertTrue(translatable.size > 1300)
        }
    }

    @Test
    fun `every format mark of a German, French, Indonesian or Korean text is the English one, the same number of times, and a plural has the forms of its language`() {
        for (language in newLanguages) for ((name, text) in language.texts) {
            val en = english[name] ?: continue
            if (text.plural) {
                val items = pluralItem.findAll(text.value).associate { m -> m.groupValues[1] to m.groupValues[2] }
                assertEquals("$name: ${language.name} plural forms", language.forms, items.keys)
                val expected = formatMark.findAll(Regex("""<item quantity="other">(.*?)</item>""", RegexOption.DOT_MATCHES_ALL).find(en.value)!!.groupValues[1]).map { m -> m.value }.toSet()
                for ((quantity, item) in items) assertEquals("${language.name} $name/$quantity: marks", expected, formatMark.findAll(item).map { m -> m.value }.toSet())
            } else {
                assertEquals("${language.name} $name: format marks", formatMark.findAll(en.value).map { m -> m.value }.sorted().toList(), formatMark.findAll(text.value).map { m -> m.value }.sorted().toList())
            }
        }
    }

    @Test
    fun `a German, French, Indonesian or Korean text keeps the line breaks, the escaped quotes, the entities and the tags of the English one, and escapes its apostrophes`() {
        for (language in newLanguages) for ((name, text) in language.texts) {
            val en = english[name] ?: continue
            if (text.plural) continue
            fun count(of: Text, token: String) = Regex(Regex.escape(token)).findAll(of.value).count()
            assertEquals("${language.name} $name: an escaped quote without its pair", 0, count(text, "\\\"") % 2)
            for (token in listOf("\\n", "&amp;", "&lt;", "&gt;", "<b>", "</b>", "<i>", "</i>", "…", "⋮", "→")) {
                assertEquals("${language.name} $name: $token", count(en, token), count(text, token))
            }
            assertFalse("${language.name} $name: an apostrophe not escaped", Regex("""(?<!\\)'""").containsMatchIn(text.value))
            assertFalse("${language.name} $name: a typographic apostrophe (the apostrophes of this app's files are written \\')", text.value.contains('\u2019'))
        }
    }

    @Test
    fun `no German, French, Indonesian or Korean text is Portuguese, Spanish or English, and none is the English one but the names and codes that are the same word`() {
        val quoted = Regex("""\\"[^"]*\\"|“[^”]*”|„[^“]*“|«[^»]*»|<[^>]+>""")
        for (language in newLanguages) {
            for ((name, text) in language.texts) {
                if (!text.translatable || name in waiting) continue
                val outside = names(name, text.value.replace(quoted, "")) // a person's name is the same in every language (André Rinas, and who is thanked in the credits)
                assertFalse("${language.name} $name has a letter it does not use: ${text.value.take(80)}", language.foreignLetters.containsMatchIn(outside))
                assertFalse("${language.name} $name looks like another language: ${text.value.take(80)}", language.foreignWords.containsMatchIn(outside))
            }
            val equal = english.filter { (name, en) -> name !in waiting && en.translatable && language.texts[name]?.value == en.value && en.value.any { c -> c.isLetter() } }
            assertTrue("${language.name}: same as English, check they are not untranslated: ${equal.keys}", equal.size < 70)
        }
    }

    @Test
    fun `the wind points are the sixteen of the compass in German, French and Indonesian, as each language writes them`() {
        fun points(folder: String): List<String> {
            val extra = File("src/main/res/$folder/strings_extra.xml").readText()
            val items = Regex("""<string-array name="wind_points">(.*?)</string-array>""", RegexOption.DOT_MATCHES_ALL).find(extra)!!.groupValues[1]
            return Regex("""<item>(.*?)</item>""").findAll(items).map { it.groupValues[1] }.toList()
        }
        val de = points("values-de")
        assertEquals(16, de.size)
        assertEquals("the German east is O, as the German west is W", listOf("N", "NNO", "NO", "ONO", "O", "OSO", "SO", "SSO", "S", "SSW", "SW", "WSW", "W", "WNW", "NW", "NNW"), de)
        val fr = points("values-fr")
        assertEquals(16, fr.size)
        assertEquals("the French west is O (ouest)", listOf("N", "NNE", "NE", "ENE", "E", "ESE", "SE", "SSE", "S", "SSO", "SO", "OSO", "O", "ONO", "NO", "NNO"), fr)
        assertTrue("no W in French", fr.none { 'W' in it })
        val id = points("values-in")
        assertEquals(16, id.size)
        assertEquals(
            "the Indonesian way: Utara, Timur, Selatan, Barat and the in-betweens Timur Laut, Tenggara, Barat Daya and Barat Laut",
            listOf("U", "UTL", "TL", "TTL", "T", "TTG", "TG", "STG", "S", "SBD", "BD", "BBD", "B", "BBL", "BL", "UBL"), id,
        )
        assertTrue("no letter of English's compass left but S, the south of both", id.none { 'N' in it || 'E' in it || 'W' in it })
        assertTrue("short, plain Latin letters: they can go to the dash too", id.all { it.length <= 3 && it.all { c -> c in 'A'..'Z' } })
    }

    @Test
    fun `the German, French, Indonesian and Korean files carry the note that no native speaker has read them`() {
        for (language in newLanguages) {
            for (file in File("src/main/res/${language.folder}").listFiles { f -> f.extension == "xml" && "<string" in f.readText() }.orEmpty()) {
                assertTrue("${language.name} ${file.name}: the note", file.readText().contains(language.note))
            }
            for (file in File("src/debug/res/${language.folder}").listFiles { f -> f.extension == "xml" }.orEmpty()) {
                assertTrue("${language.name} debug ${file.name}: the note", file.readText().contains(language.note))
            }
        }
    }

    @Test
    fun `Korean texts are in Hangul, the ones that are not are only names, units and codes that English has too, and the compass is the Korean one`() {
        val hangul = Regex("[\uAC00-\uD7A3]")
        val latinOnly = korean.filter { (name, ko) -> name !in waiting && ko.translatable && !hangul.containsMatchIn(ko.value) && ko.value.any { it.isLetter() } }
        for ((name, ko) in latinOnly) assertEquals("$name is Latin only but is not the English text (untranslated, or a name?)", english.getValue(name).value, ko.value)
        assertTrue("Latin-only texts, check they are names or codes: ${latinOnly.keys}", latinOnly.size < 40)
        // No run of English words left outside the names of the credits (Android Auto's own menu is named as its Korean package writes it).
        val run = Regex("""[A-Za-z]{4,}(?:\s+[A-Za-z]{3,}){3,}""")
        for ((name, ko) in korean) {
            if (!ko.translatable || name in waiting || name.startsWith("credit_holder_") || name.startsWith("credit_name_")) continue
            val outside = ko.value.replace(Regex("""\\"[^"]*\\"|“[^”]*”|<[^>]+>"""), "")
            assertFalse("$name has a run of Latin words (left in English?): ${ko.value.take(80)}", run.containsMatchIn(outside))
        }
        // By itself the year is 연: 년 is only for years that are counted, after their number.
        assertEquals(emptySet<String>(), korean.filterValues { Regex("""(?<![\dds가-힣])(?<!\d )년""").containsMatchIn(it.value) }.keys)
        val extra = File("src/main/res/values-ko/strings_extra.xml").readText()
        val items = Regex("""<string-array name="wind_points">(.*?)</string-array>""", RegexOption.DOT_MATCHES_ALL).find(extra)!!.groupValues[1]
        val points = Regex("""<item>(.*?)</item>""").findAll(items).map { it.groupValues[1] }.toList()
        assertEquals(
            "the Korean way: 북, 동, 남, 서 and the in-betweens named from them",
            listOf("북", "북북동", "북동", "동북동", "동", "동남동", "남동", "남남동", "남", "남남서", "남서", "서남서", "서", "서북서", "북서", "북북서"), points,
        )
        assertFalse("no values-ko-rKR: one folder for the language", File("src/main/res/values-ko-rKR").exists())
    }

    @Test
    fun `the Indonesian folder is values-in, the French quotes keep their non-breaking spaces and German has its own quotes`() {
        assertFalse("no values-id: Android's Locale answers in for Indonesian", File("src/main/res/values-id").exists())
        assertFalse(File("src/debug/res/values-id").exists())
        // French puts a no-break space inside « » and before : ; ? !, so a line never starts with them.
        for ((name, text) in french) {
            if (!text.translatable || text.plural) continue
            assertFalse("$name: a plain space before a colon, a semicolon, a question or exclamation mark: ${text.value.take(80)}", Regex("""[^\s] [:;?!](\s|$)""").containsMatchIn(text.value))
            assertFalse("$name: a plain space inside the guillemets: ${text.value.take(80)}", Regex("""« | »""").containsMatchIn(text.value))
        }
    }

    @Test
    fun `a text waiting for its translation is the English one, and no other`() {
        val others = listOf(spanish, hindi, italian, thai, german, french, indonesian, korean)
        for (name in waiting) for (texts in others) assertEquals("$name: translated, so take it out of the list", english.getValue(name).value, texts.getValue(name).value)
    }

    private val translations = mapOf(
        "values-pt" to portuguese, "values-es" to spanish, "values-hi" to hindi, "values-it" to italian, "values-th" to thai, "values-de" to german, "values-fr" to french,
        "values-in" to indonesian, "values-ko" to korean,
    )

    /** [text] as it is read on the screen: the spaces and the hyphens that keep a line whole are plain ones to the eye. */
    private fun shown(text: String) = text.replace('\u00A0', ' ').replace('\u202F', ' ').replace('\u2011', '-').trim()

    /** What [text] cites, between quotation marks. */
    private fun cited(text: Text): List<String> = Regex("\\\\\"(.*?)\\\\\"").findAll(text.value).map { shown(it.groupValues[1]) }.toList()

    @Test
    fun `a button, a field or a group that a text cites has there the name the screen gives it, in every language`() {
        val labels = english.values.filter { !it.plural }.groupBy({ shown(it.value) }, { it.name })
        var seen = 0
        for ((folder, texts) in translations) for ((name, text) in english) {
            val here = cited(text)
            val there = texts[name]?.let(::cited) ?: continue
            // A translation may say it in other words, and cite something else or nothing.
            if (there.size != here.size) continue
            for (label in here.filter { words -> words.count(Char::isLetter) >= 4 }) {
                val names = labels[label].orEmpty().mapNotNull { texts[it] }.map { shown(it.value) }
                if (names.isEmpty()) continue
                seen++
                assertTrue("$folder, $name: \"$label\" is $names on the screen and the text cites $there", names.any { it in there })
            }
        }
        assertTrue("only $seen were looked at", seen > 250)
    }

    @Test
    fun `the help of the info ring's battery card cites the three words the card writes`() {
        for ((folder, texts) in translations + ("values" to english)) {
            val card = listOf("ring_charging", "ring_saver", "ring_on_battery").map { shown(texts.getValue(it).value) }
            assertEquals(folder, card, cited(texts.getValue("info_ring_data_battery_info")))
        }
    }
}
