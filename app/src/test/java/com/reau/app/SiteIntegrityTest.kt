package com.reau.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.security.MessageDigest

/**
 * The site (docs/) holds together in its ten languages (the three that were first, and the seven of the app that came after, Korean the last): the same pages, the same questions under the same ids, no link to a page, a file
 * or an anchor that is not there, every picture with its text, each page saying its own language, and the sitemap listing every page.
 * Read from the files, as [SpanishDocsTest] does; what the pages say is not judged here.
 */
class SiteIntegrityTest {
    private val root = listOf(File(".."), File(".")).first { File(it, "gradle/wrapper").isDirectory }
    private val docs = File(root, "docs")
    private val languages = listOf("pt", "en", "es", "it", "de", "fr", "hi", "th", "id", "ko")
    private val firstThree = listOf("pt", "en", "es")
    private fun pages(language: String) = File(docs, language).listFiles { f -> f.extension == "html" }!!.sortedBy { it.name }
    private val all: List<File> get() = languages.flatMap(::pages) + File(docs, "index.html")
    private fun ids(html: String) = Regex("""\sid="([^"]+)"""").findAll(html).map { it.groupValues[1] }.toList()

    @Test
    fun `the ten languages have the same pages`() {
        val names = languages.associateWith { pages(it).map(File::getName) }
        for (language in languages) assertEquals(language, names.getValue("pt"), names.getValue(language))
        assertTrue("some pages", names.getValue("pt").size >= 4)
    }

    @Test
    fun `every page has the same ids, in the same order, in the ten languages, and none twice`() {
        for (page in pages("pt").map(File::getName)) {
            val byLanguage = languages.associateWith { ids(File(docs, "$it/$page").readText()) }
            for (language in languages) assertEquals("$page: $language", byLanguage.getValue("pt"), byLanguage.getValue(language))
            assertEquals("$page: an id twice", byLanguage.getValue("pt").distinct(), byLanguage.getValue("pt"))
        }
        assertTrue("the questions are there", ids(File(docs, "pt/faq.html").readText()).count { Regex("""s\d+-q\d+""").matches(it) } > 50)
    }

    @Test
    fun `no link or picture points to a file or an anchor that is not there`() {
        val broken = mutableListOf<String>()
        for (page in all) {
            val html = page.readText()
            val targets = Regex("""(?:href|src)="([^"]+)"""").findAll(html).map { it.groupValues[1] }
                .filterNot { it.startsWith("http") || it.startsWith("mailto:") || it.startsWith("data:") || it.startsWith("javascript:") }
            for (target in targets) {
                val path = target.substringBefore('#').substringBefore('?')
                val anchor = target.substringAfter('#', "")
                val file = if (path.isEmpty()) page else File(page.parentFile, path).let { if (it.isDirectory) File(it, "index.html") else it }
                if (!file.isFile) broken += "${page.relativeTo(docs)}: $target"
                else if (anchor.isNotEmpty() && file.extension == "html" && anchor !in ids(file.readText())) broken += "${page.relativeTo(docs)}: $target (anchor)"
            }
        }
        assertEquals(emptyList<String>(), broken)
    }

    @Test
    fun `every picture has its text, and each page says its own language`() {
        for (page in all) {
            val html = page.readText()
            val bare = Regex("""<img\b[^>]*>""").findAll(html).map { it.value }.filterNot { Regex("""\salt="""").containsMatchIn(it) }.toList()
            assertEquals("${page.relativeTo(docs)}: pictures with no alt", emptyList<String>(), bare)
        }
        val said = mapOf("pt" to "pt-BR", "en" to "en", "es" to "es", "it" to "it", "de" to "de", "fr" to "fr", "hi" to "hi", "th" to "th", "id" to "id", "ko" to "ko")
        for (language in languages) for (page in pages(language)) {
            val lang = Regex("""<html[^>]*\slang="([^"]+)"""").find(page.readText())?.groupValues?.get(1)
            assertEquals("${page.relativeTo(docs)}", said.getValue(language), lang)
        }
    }

    @Test
    fun `the sitemap lists every page of the ten languages once, and no page that is not there`() {
        val listed = Regex("""<loc>https://murkiriel\.github\.io/reau/([^<]*)</loc>""").findAll(File(docs, "sitemap.xml").readText())
            .map { it.groupValues[1] }.toList()
        val expected = listOf("") + languages.flatMap { language -> pages(language).map { "$language/" + if (it.name == "index.html") "" else it.name } }
        assertEquals(expected.sorted(), listed.sorted())
    }

    @Test
    fun `the questions page says when it was last brought up to date, the same day in the ten languages`() {
        val days = mapOf(
            "pt" to Regex("""atualizado em (\d{2})/(\d{2})/2026"""), "en" to Regex("""updated on (\d{1,2}) (\w{3}) 2026"""), "es" to Regex("""actualizada el (\d{1,2}) (\w{3}) 2026"""),
            "it" to Regex("""aggiornata il (\d{1,2}) dic 2026"""), "de" to Regex("""aktualisiert am (\d{1,2})\. Dez\. 2026"""), "fr" to Regex("""mis à jour le (\d{1,2}) déc\. 2026"""),
            "hi" to Regex("""(\d{1,2}) दिसंबर 2026 को अपडेट"""), "th" to Regex("""อัปเดตเมื่อ (\d{1,2}) ธ\.ค\. 2026"""), "id" to Regex("""diperbarui pada (\d{1,2}) Des 2026"""),
            "ko" to Regex("""2026년 12월 (\d{1,2})일에 업데이트"""),
        )
        // The page says it three times (its description twice, for search engines, and its opening line): the three must agree.
        val day = days.mapValues { (language, pattern) ->
            pattern.findAll(File(docs, "$language/faq.html").readText()).map { it.groupValues[1].toInt() }.toList()
        }
        for (language in languages) assertEquals("$language: said three times, the same day", 1 to 3, day.getValue(language).let { it.distinct().size to it.size })
        for (language in languages) assertEquals(language, day.getValue("pt").first(), day.getValue(language).first())
    }

    private fun question(language: String, id: String): String =
        Regex("""<article class="qa" id="$id">.*?</article>""", RegexOption.DOT_MATCHES_ALL).find(File(docs, "$language/faq.html").readText())?.value ?: error("$language: no $id")

    /**
     * The "common problems, by symptom" section (s18) is in the index and in the page, with its eight questions (the Xiaomi-family brands that close REau with the screen off, the map that freezes
     * while the arrow lives, mobile data that stops, many Wi-Fi networks, the cable or Bluetooth that Android Auto asks for, another dash app, the switch between Waze and Maps, and the Bluetooth helmet that has to be connected before "Turn on"), in the ten languages.
     */
    @Test
    fun `the questions page has the section of common problems by symptom, with its eight questions and its place in the index, in the ten languages`() {
        for (language in languages) {
            val page = File(docs, "$language/faq.html").readText()
            assertTrue("$language: the index entry", Regex("""<li><a href="#s18">18\. [^<]+</a></li>""").containsMatchIn(page))
            assertTrue("$language: the section", page.contains("""<section class="faqsec" id="s18">"""))
            for (n in 1..8) assertTrue("$language: s18-q$n", page.contains("""<article class="qa" id="s18-q$n">"""))
            assertFalse("$language: a ninth question that the other languages do not have", page.contains("id=\"s18-q9\""))
        }
    }

    /** The name of a string of the app, as the language shows it (the escapes of the resource file undone), so a question can be held to the app's own words. */
    private fun uiString(language: String, key: String): String {
        val folder = when (language) { "en" -> "values"; "id" -> "values-in"; else -> "values-$language" }
        val xml = File(root, "app/src/main/res/$folder/strings.xml").readText()
        return Regex("""name="$key">([^<]*)<""").find(xml)?.groupValues?.get(1)?.replace("\\'", "'")?.replace("\\\"", "\"") ?: error("$language: no $key")
    }

    /** What a question says, with the tags gone and the typographic apostrophe made the plain one, to look for a phrase in it. */
    private fun said(html: String) = html.replace(Regex("""<[^>]+>"""), " ").replace('\u00a0', ' ').replace('\u2019', '\'').replace(Regex("""\s+"""), " ")

    /**
     * Each question of the section says what it is about, not only that it is there: the Xiaomi family and its brands (q1), the video encoder by the name the app gives it and the maneuver ring by its name too (q2),
     * mobile data (q3), the 2.4 GHz band (q4), the cable, Bluetooth and the Tripper Dash (q5), the app's own warning "another app has the dash" (q6), Waze and Google Maps (q7) and the helmet connected before the Turn on (q8).
     */
    @Test
    fun `every question of the section of common problems says what it is about, in the ten languages`() {
        val mobileData = mapOf(
            "pt" to "dados móveis", "en" to "mobile data", "es" to "datos móviles", "it" to "dati mobili", "de" to "mobilen Daten",
            "fr" to "données mobiles", "hi" to "मोबाइल डेटा", "th" to "ข้อมูลมือถือ", "id" to "data seluler", "ko" to "모바일 데이터",
        )
        for (language in languages) {
            fun body(n: Int) = said(question(language, "s18-q$n").substringAfter("</h3>"))
            fun opening(n: Int) = said(question(language, "s18-q$n").substringAfter("</h3>").substringBefore("</p>"))
            for (brand in listOf("Xiaomi", "Redmi", "POCO", "realme")) assertTrue("$language: the opening of s18-q1 names $brand", brand in opening(1))
            val q2 = body(2)
            assertTrue("$language: s18-q2 names the video encoder as the app does", said(uiString(language, "video_encoder_title")) in q2)
            assertTrue("$language: s18-q2 names the maneuver ring as the app does", said(uiString(language, "ring_title")) in q2)
            assertTrue("$language: s18-q2 says the ring is only on Waze and Google Maps by default", "Waze" in q2 && "Google Maps" in q2)
            assertFalse("$language: s18-q2 calls the ring a balloon", Regex("balloon|balão|globo|fumetto|Ballon|balon|बुलबुले|บอลลูน|bulle|풍선|버블", RegexOption.IGNORE_CASE).containsMatchIn(q2))
            assertTrue("$language: the opening of s18-q3 is about mobile data", mobileData.getValue(language) in opening(3))
            assertTrue("$language: s18-q4 is about 2.4 GHz", Regex("2[.,]4[ -]GHz").containsMatchIn(body(4)))
            assertTrue("$language: s18-q5 names Bluetooth and the Tripper Dash", "Bluetooth" in body(5) && "Tripper Dash" in body(5))
            assertTrue("$language: s18-q6 quotes the app's warning", said(uiString(language, "headline_dash_taken")) in body(6))
            assertTrue("$language: s18-q7 names Waze and Maps", "Waze" in body(7) && "Maps" in body(7))
            assertTrue("$language: s18-q8 is the helmet's: Gemini's microphone and the connection before the Turn on (the Help's \"helmet\" question links to it)", "Gemini" in body(8) && "<strong>" in question(language, "s18-q8"))
        }
    }

    /** Which motorcycles it works with: every Royal Enfield with a Tripper Dash or a Tripper Pod (the Himalayan 750 with a "?" in front: not tested yet), the same list in each language. */
    @Test
    fun `every language lists the motorcycles with a Tripper Dash or a Tripper Pod, and the Himalayan 750 with a question mark`() {
        val models = listOf("Himalayan 450", "Guerrilla 450", "Bear 650", "Hunter 350", "Meteor 350", "Super Meteor 650")
        for (language in languages) {
            val text = question(language, "s1-q4")
            for (model in models) assertTrue("$language: $model", model in text)
            assertTrue("$language: the Himalayan 750 with the question mark", "<strong>?Himalayan 750</strong>" in text)
            assertFalse("$language: the Pod is in the published app, not only the test version's", "REau Dev" in text)
            assertTrue("$language: the way to the section of the Pod (17)", Regex("""<a href="#s17">[^<]*17</a>""").containsMatchIn(text))
        }
    }

    /**
     * Where the APK is: the Releases page (the newest Release, its Assets) and the fixed link of REau Dev, in the questions of the ten languages. The direct link of the APK is in the
     * download buttons only: the questions send the reader to the Release page on purpose, where the notes are.
     */
    @Test
    fun `the questions about the APK point to the newest Release and to the fixed link of REau Dev, and promise no fixed link of the published APK`() {
        for (language in languages) {
            val where = question(language, "s1-q12")
            val which = question(language, "s2-q1")
            for ((name, text) in mapOf("s1-q12" to where, "s2-q1" to which)) {
                assertTrue("$language/$name: the newest Release", "href=\"https://github.com/Murkiriel/reau/releases/latest\"" in text)
                assertTrue("$language/$name: its Assets", "Assets" in text)
            }
            // The published APK is explained in "Which APK" (qual-apk); REau Dev, in the install page's own section (dev).
            assertTrue("$language/s1-q12: the install page, which APK", "href=\"install.html#qual-apk\"" in where && "install.html#dev" !in where)
            assertTrue("$language/s2-q1: the install page, the test build", "href=\"install.html#dev\"" in which && "install.html#qual-apk" !in which)
            val pod = File(docs, "$language/faq.html").readText().substringAfter("id=\"s17\"")
            assertTrue("$language/s17: where to get REau Dev points to the test build section", "href=\"install.html#dev\"" in pod && "install.html#qual-apk" !in pod)
            assertTrue("$language/s2-q1: REau Dev", "href=\"https://github.com/Murkiriel/reau/releases/download/dev-build/REau-Dev.apk\"" in which && "com.reau.app.dev" in which)
            assertFalse("$language: the questions lead to the Release page, not to the file", File(docs, "$language/faq.html").readText().contains("releases/latest/download"))
        }
    }

    /**
     * The Android Auto server, once turned on by hand, stays on until the phone restarts (the owner's decision of 17/12/2026): the two titles that said "by hand every time" and "why it is not left on" are gone from
     * the ten languages, and the questions say how long it stays on.
     */
    @Test
    fun `no language says any more that the Android Auto server is turned on by hand every time`() {
        val stale = mapOf(
            "pt" to listOf("à mão a cada uso", "Por que o servidor não fica ligado o tempo todo?"),
            "en" to listOf("by hand every time", "Why isn’t the server left on all the time?"),
            "es" to listOf("a mano cada vez", "¿Por qué no se deja el servidor encendido todo el tiempo?"),
            "it" to listOf("a mano ogni volta", "Perché il server non resta sempre acceso?"),
            "de" to listOf("jedes Mal von Hand", "Warum bleibt der Server nicht die ganze Zeit an?"),
            "fr" to listOf("à la main à chaque fois", "Pourquoi le serveur n’est-il pas laissé activé en permanence"),
            "hi" to listOf("हर बार हाथ से", "सर्वर हर समय चालू क्यों नहीं छोड़ा जाता?"),
            "th" to listOf("ด้วยตนเองทุกครั้ง", "ทำไมไม่เปิดเซิร์ฟเวอร์ทิ้งไว้ตลอด"),
            "id" to listOf("secara manual setiap kali", "Mengapa server tidak dibiarkan menyala terus?"),
            "ko" to listOf("매번 직접", "왜 서버를 항상 켜 두지 않나요?"),
        )
        for (language in languages) {
            val page = File(docs, "$language/faq.html").readText()
            for (phrase in stale.getValue(language)) assertFalse("$language: '$phrase'", phrase in page)
            assertTrue("$language: s4-q7 is the question about how long it stays on", "<article class=\"qa\" id=\"s4-q7\">" in page)
        }
    }

    /**
     * The same decision in the three other places that said it: the home page (the "One app" block), the app's own warning of the server being off (`server_warning`) and the FAQ's s4-q7. None
     * says any more that the server turns off when the session ends or has to be turned on at each use; each says it stays on until the phone restarts (or Android Auto updates).
     */
    @Test
    fun `the home page, the server warning and the question about how long it stays on say the server stays on until the phone restarts, in the ten languages`() {
        val oldWords = mapOf(
            "pt" to listOf("a cada vez", "desliga quando a sessão termina"),
            "en" to listOf("every time", "turns off when the session ends"),
            "es" to listOf("cada vez", "se apaga al terminar la sesión", "se apaga cuando termina la sesión"),
            "it" to listOf("ogni volta", "si spegne alla fine della sessione", "si spegne quando la sessione finisce"),
            "de" to listOf("jedes Mal", "am Ende der Sitzung aus", "wenn die Sitzung endet"),
            "fr" to listOf("à chaque fois", "à la fin de la session"),
            "hi" to listOf("हर बार", "सत्र ख़त्म होने पर", "सत्र खत्म होने पर"),
            "th" to listOf("ทุกครั้ง", "เมื่อสิ้นสุดเซสชัน", "เมื่อเซสชันสิ้นสุด"),
            "id" to listOf("setiap kali", "saat sesi berakhir"),
            "ko" to listOf("매번", "때마다", "세션이 끝나면"),
        )
        val untilRestart = mapOf(
            "pt" to "até o celular reiniciar", "en" to "until the phone restarts", "es" to "hasta que el teléfono se reinicie",
            "it" to "fino al riavvio del telefono", "de" to "bis das Handy neu startet", "fr" to "jusqu'au redémarrage du téléphone",
            "hi" to "फ़ोन रीस्टार्ट होने तक", "th" to "จนกว่าโทรศัพท์จะรีสตาร์ต", "id" to "sampai ponsel dimulai ulang", "ko" to "휴대전화를 다시 시작할 때까지",
        )
        // The second condition, the one that turns the server off besides the restart: Android Auto updating (the phrase is the same in the warning and in s4-q7).
        val untilUpdate = mapOf(
            "pt" to "Android Auto ser atualizado", "en" to "Android Auto updates", "es" to "Android Auto se actualice", "it" to "aggiornamento di Android Auto", "de" to "Android Auto aktualisiert wird",
            "fr" to "mise à jour d'Android Auto", "hi" to "Android Auto अपडेट होने", "th" to "Android Auto จะอัปเดต", "id" to "Android Auto diperbarui", "ko" to "Android Auto가 업데이트될 때까지",
        )
        // The home page's phrase has its own wording (it is a parenthesis inside a sentence): the same ending, the same meaning.
        val homeUntil = mapOf(
            "pt" to "até o celular reiniciar", "en" to "until the phone restarts", "es" to "hasta que el teléfono se reinicie",
            "it" to "fino al riavvio del telefono", "de" to "bis das Handy neu startet", "fr" to "jusqu'au redémarrage du téléphone",
            "hi" to "फ़ोन रीस्टार्ट होने", "th" to "จนกว่าโทรศัพท์จะรีสตาร์ต", "id" to "sampai ponsel dimulai ulang", "ko" to "휴대전화를 다시 시작하거나 Android Auto가 업데이트될 때까지",
        )
        for (language in languages) {
            val home = said(File(docs, "$language/index.html").readText().substringAfter("<code>com.reau.app</code>").substringBefore("</p>"))
            val warning = said(uiString(language, "server_warning"))
            for (word in oldWords.getValue(language)) {
                assertFalse("$language/index.html: '$word'", word in home)
                assertFalse("$language/server_warning: '$word'", word in warning)
            }
            assertTrue("$language/index.html: the server stays on until the phone restarts", homeUntil.getValue(language) in home)
            assertTrue("$language/server_warning: the server stays on until the phone restarts", untilRestart.getValue(language) in warning)
            assertTrue("$language/faq.html s4-q7: the server stays on until the phone restarts", untilRestart.getValue(language) in said(question(language, "s4-q7")))
            assertTrue("$language/server_warning: or until Android Auto updates", untilUpdate.getValue(language) in warning)
            assertTrue("$language/faq.html s4-q7: or until Android Auto updates", untilUpdate.getValue(language) in said(question(language, "s4-q7")))
        }
    }

    /** The "last updated" date of the sitemap for the questions page is the one the page says, in each language (the page says its day three times, and the month is December). */
    @Test
    fun `the sitemap's date for each questions page is the day the page says it was updated`() {
        val sitemap = File(docs, "sitemap.xml").readText()
        val days = mapOf(
            "pt" to Regex("""atualizado em (\d{2})/12/2026"""), "en" to Regex("""updated on (\d{1,2}) Dec 2026"""), "es" to Regex("""actualizada el (\d{1,2}) dic 2026"""),
            "it" to Regex("""aggiornata il (\d{1,2}) dic 2026"""), "de" to Regex("""aktualisiert am (\d{1,2})\. Dez\. 2026"""), "fr" to Regex("""mis à jour le (\d{1,2}) déc\. 2026"""),
            "hi" to Regex("""(\d{1,2}) दिसंबर 2026 को अपडेट"""), "th" to Regex("""อัปเดตเมื่อ (\d{1,2}) ธ\.ค\. 2026"""), "id" to Regex("""diperbarui pada (\d{1,2}) Des 2026"""),
            "ko" to Regex("""2026년 12월 (\d{1,2})일에 업데이트"""),
        )
        for (language in languages) {
            val day = days.getValue(language).find(File(docs, "$language/faq.html").readText())?.groupValues?.get(1)?.toInt() ?: error("$language: no date")
            val lastmod = Regex("""<loc>https://murkiriel\.github\.io/reau/$language/faq\.html</loc><lastmod>([^<]+)</lastmod>""").find(sitemap)?.groupValues?.get(1)
            assertEquals("$language: the sitemap's date of faq.html", "2026-12-%02d".format(day), lastmod)
        }
    }

    /**
     * "Exit navigation?" (s8-q1): the way back is said as the code does it. A new guidance reopens the picture: the first one after an exit made with none, or one that starts after more than 10 seconds
     * without guidance ([com.reau.app.dash.RouteHold.NEW_GUIDANCE_AFTER_MS]); so "start the route again" alone is not the advice, and the test version's recover button is named as the app names it.
     */
    @Test
    fun `the way back from the dash's Exit navigation says to wait more than 10 seconds, and names the recover button of the test version, in the ten languages`() {
        assertEquals("the number the page says", 10_000L, com.reau.app.dash.RouteHold.NEW_GUIDANCE_AFTER_MS)
        val tenSeconds = mapOf(
            "pt" to "mais de 10 segundos", "en" to "more than 10 seconds", "es" to "más de 10 segundos", "it" to "più di 10 secondi", "de" to "mehr als 10 Sekunden",
            "fr" to "plus de 10 secondes", "hi" to "10 सेकंड से ज़्यादा", "th" to "นานกว่า 10 วินาที", "id" to "lebih dari 10 detik", "ko" to "10초 넘게",
        )
        for (language in languages) {
            val q = said(question(language, "s8-q1"))
            assertTrue("$language: s8-q1 says to wait more than 10 seconds", tenSeconds.getValue(language) in q)
            assertTrue("$language: s8-q1 names the recover button as the app does", said(uiString(language, "recover_button")) in q)
            assertTrue("$language: s8-q1 says the button is the test version's", "REau Dev" in q)
        }
    }

    /** The page's visible text: tags dropped, whitespace and non-breaking spaces made single spaces. */
    private fun text(file: File) = file.readText().replace(Regex("""<[^>]+>"""), " ").replace('\u00a0', ' ').replace(Regex("""\s+"""), " ")

    /**
     * What the AGPL-3.0 asks of a published APK is said in words: the "Source code" items of the Release are the exact code of that APK. The sentence is on the
     * install page ("Which APK to download") and on the home page ("Free software"), in each language, and the footer of every page names the license. The
     * phrases are kept here whole, so rewording one in a single language, or in a single page, is seen.
     */
    @Test
    fun `the AGPL sentences are on the install page, the home page and every footer, in the ten languages`() {
        val install = mapOf(
            "en" to "They are the exact source code of the APK in the same Release (the tag of that version in the repository), as the AGPL-3.0 license asks",
            "pt" to "Eles são o código-fonte exato do APK da mesma Release (a etiqueta, ou tag, dessa versão no repositório), como a licença AGPL-3.0 pede",
            "es" to "Son el código fuente exacto del APK de la misma Release (la etiqueta, o tag, de esa versión en el repositorio), como pide la licencia AGPL-3.0",
            "it" to "Sono il codice sorgente esatto dell’APK della stessa Release (il tag di quella versione nel repository), come richiede la licenza AGPL-3.0",
            "de" to "Sie sind der genaue Quellcode der APK im selben Release (der Tag dieser Version im Repository), wie es die Lizenz AGPL-3.0 verlangt",
            "fr" to "Ils sont le code source exact de l’APK de la même Release (le tag de cette version dans le dépôt), comme l’exige la licence AGPL-3.0",
            "hi" to "वे उसी रिलीज़ के APK का सटीक सोर्स कोड हैं (रिपॉज़िटरी में उस वर्शन का टैग), जैसा AGPL-3.0 लाइसेंस माँगता है",
            "th" to "ทั้งสองเป็นซอร์สโค้ดที่ตรงกับ APK ในรีลีสเดียวกันทุกประการ (แท็กของเวอร์ชันนั้นในรีโพซิทอรี) ตามที่สัญญาอนุญาต AGPL-3.0 กำหนด",
            "id" to "Keduanya adalah kode sumber persis dari APK pada Release yang sama (tag versi itu di repositori), seperti yang diminta lisensi AGPL-3.0",
            "ko" to "AGPL-3.0 라이선스가 요구하는 대로, 같은 Release에 있는 APK의 정확한 소스 코드(저장소에서 그 버전의 태그)입니다",
        )
        val home = mapOf(
            "en" to "Each APK published on the Releases page comes with its exact source code: the “Source code” items of the same Release (the tag of that version).",
            "pt" to "Cada APK publicado na página de Releases vem com o código-fonte exato dele: os itens “Source code” da mesma Release (a etiqueta da versão).",
            "es" to "Cada APK publicado en la página de Releases viene con su código fuente exacto: los elementos “Source code” de la misma Release (la etiqueta de esa versión).",
            "it" to "Ogni APK pubblicato nella pagina delle Release arriva con il suo codice sorgente esatto: gli elementi “Source code” della stessa Release (il tag di quella versione).",
            "de" to "Jede auf der Seite Releases veröffentlichte APK kommt mit ihrem genauen Quellcode: den Einträgen „Source code“ desselben Releases (dem Tag dieser Version).",
            "fr" to "Chaque APK publié sur la page des Releases vient avec son code source exact : les éléments « Source code » de la même Release (le tag de cette version).",
            "hi" to "रिलीज़ पेज पर प्रकाशित हर APK अपने सटीक सोर्स कोड के साथ आता है: उसी रिलीज़ के “Source code” आइटम (उस वर्शन का टैग)।",
            "th" to "APK ทุกไฟล์ที่เผยแพร่ในหน้ารีลีสมาพร้อมซอร์สโค้ดที่ตรงกันทุกประการ: รายการ “Source code” ของรีลีสเดียวกัน (แท็กของเวอร์ชันนั้น)",
            "id" to "Setiap APK yang dipublikasikan di halaman Releases dilengkapi kode sumber persisnya: item “Source code” pada Release yang sama (tag versi itu).",
            "ko" to "Releases 페이지에 게시된 각 APK에는 정확히 그에 해당하는 소스 코드가 함께 있습니다. 같은 Release의 “Source code” 항목(그 버전의 태그)입니다.",
        )
        val footer = mapOf(
            "en" to "Free software under the AGPL-3.0 license.",
            "pt" to "Software livre sob a licença AGPL-3.0.",
            "es" to "Software libre bajo la licencia AGPL-3.0.",
            "it" to "Software libero con licenza AGPL-3.0.",
            "de" to "Freie Software unter der Lizenz AGPL-3.0.",
            "fr" to "Logiciel libre sous licence AGPL-3.0.",
            "hi" to "AGPL-3.0 लाइसेंस के तहत मुक्त सॉफ़्टवेयर।",
            "th" to "ซอฟต์แวร์เสรีภายใต้สัญญาอนุญาต AGPL-3.0",
            "id" to "Perangkat lunak bebas berlisensi AGPL-3.0.",
            "ko" to "AGPL-3.0 라이선스를 따르는 자유 소프트웨어입니다.",
        )
        for (language in languages) {
            assertTrue("$language/install.html: the exact-source sentence", install.getValue(language) in text(File(docs, "$language/install.html")))
            assertTrue("$language/index.html: the exact-source sentence", home.getValue(language) in text(File(docs, "$language/index.html")))
            for (page in pages(language)) {
                assertTrue("${page.relativeTo(docs)}: the footer names the license", footer.getValue(language) in text(page))
            }
        }
        // The page for an address that is not there says it in the ten languages at once.
        val notFound = text(File(docs, "404.html"))
        for (language in languages) assertTrue("404.html: the footer in $language", footer.getValue(language) in notFound)
    }

    private val tag = Regex("<([a-zA-Z][a-zA-Z0-9]*)")
    private fun tagCounts(file: File) = tag.findAll(file.readText()).groupingBy { it.groupValues[1].lowercase() }.eachCount()
    private fun tagCountsWithoutTracks(file: File) = tagCounts(file) - "track"

    /**
     * The pages of each of the seven languages that came after the three are the English page translated, with the same tags: the only addition is the note that the translation has not been read by a native speaker
     * (a paragraph). The pictures are the English ones, and so are the videos' tags: only the subtitle tracks, which are the language's own, are left out of the count (SiteSingleAppTest keeps them).
     */
    @Test
    fun `the pages of the seven newer languages have the English page's tags, and a note that the translation is not reviewed`() {
        for (language in languages - firstThree) for (page in pages("en")) {
            val own = File(docs, "$language/${page.name}")
            val expected = tagCountsWithoutTracks(page).toMutableMap().also { it["p"] = it.getValue("p") + 1 }
            assertEquals("$language/${page.name}", expected, tagCountsWithoutTracks(own))
            assertTrue("$language/${page.name}: the note of the unreviewed translation", own.readText().contains("""<p class="note-small" style="color:var(--muted)">"""))
        }
    }

    @Test
    fun `every page links its twin in each of the ten languages, in the same order, and says its own language was chosen`() {
        val order = listOf("pt", "en", "es", "it", "de", "fr", "hi", "th", "id", "ko")
        assertEquals(order, languages)
        for (language in languages) for (page in pages(language)) {
            val html = page.readText()
            val bar = html.substringAfter("<div class=\"langs\"").substringBefore("</div>")
            val targets = Regex("""<a href="([^"]+)" hreflang""").findAll(bar).map { it.groupValues[1] }.toList()
            assertEquals("${page.relativeTo(docs)}: the switcher", order.map { if (it == language) page.name else "../$it/${page.name}" }, targets)
            assertToolsRow(page.relativeTo(docs).path, html)
            assertEquals("${page.relativeTo(docs)}: only its own language is marked", 1, Regex("aria-current").findAll(bar).count())
        }
        assertToolsRow("404.html", File(docs, "404.html").readText())
    }

    /** The version of the shared style and scripts is in their address, so a browser never shows a new page with the old style it kept (scripts/dev/site_versao.py writes it). */
    @Test
    fun `every page asks for the style and the scripts by the version of the file`() {
        val link = Regex("""(?:href|src)="[^"]*assets/([^"?]+\.(?:css|js))([^"]*)"""")
        var links = 0
        for (page in docs.walkTopDown().filter { it.isFile && it.extension == "html" }) for (match in link.findAll(page.readText())) {
            val (name, version) = match.destructured
            val hash = MessageDigest.getInstance("SHA-256").digest(File(docs, "assets/$name").readBytes()).joinToString("") { "%02x".format(it) }.take(8)
            assertEquals("${page.relativeTo(docs)}: $name (run python3 scripts/dev/site_versao.py)", "?v=$hash", version)
            links++
        }
        assertEquals("the links of the 50 pages, of the 404 and of the root", 113, links)
        val js = File(docs, "assets/site.js").readText()
        assertTrue("a page with another style is opened whole when the language changes", "if(sheet(d)!==sheet(document)){whole(url);return;}" in js)
        assertTrue("and going back to a page with an anchor does not ask for it without end", "function whole(url){if(url===location.pathname)location.reload();else location.href=url+location.hash;}" in js && Regex("location\\.href=url").findAll(js).count() == 1)
    }

    private fun assertToolsRow(name: String, html: String) {
        assertTrue("$name: the languages come after the menu, in a row of their own", Regex("""</nav>\s*<div class="tools"><div class="langs"""").containsMatchIn(html))
        assertTrue("$name: the theme button is in the same row", Regex("""</a></div><button class="theme" id="theme"[^>]*>[^<]*</button></div>""").containsMatchIn(html))
    }

    @Test
    fun `the hreflang of every page lists the ten pages, each as the page itself does, and the home page as the default`() {
        for (language in languages) for (page in pages(language)) {
            val html = page.readText()
            val alternates = Regex("""<link rel="alternate" hreflang="([^"]+)" href="([^"]+)">""").findAll(html).associate { it.groupValues[1] to it.groupValues[2] }
            for (other in languages) {
                val code = if (other == "pt") "pt-BR" else other
                val tail = if (page.name == "index.html") "" else page.name
                assertEquals("${page.relativeTo(docs)}: hreflang $code", "https://murkiriel.github.io/reau/$other/$tail", alternates[code])
            }
            assertEquals("https://murkiriel.github.io/reau/", alternates["x-default"])
        }
        val home = File(docs, "index.html").readText()
        for (language in languages) assertTrue("the home page links $language/", "href=\"$language/\"" in home)
    }

    /**
     * The Tripper Pod mode is in the published app since 0.5.0 (the owner's decision of 18/12/2026), a normal feature with no "test" mark: the site says so in every language, with no "(test version)"
     * in the headings, and leads the reader to it: the home page has its short section, the install page points to the FAQ's section 17, and the section itself starts with a notice that names the published
     * `REau.apk` and says only the tools to test the Pod stay in the test build (REau Dev).
     */
    @Test
    fun `every language describes the Tripper Pod as a mode of the published app, with no test mark`() {
        for (language in languages) {
            val faq = File(docs, "$language/faq.html").readText()
            val section = faq.substringAfter("id=\"s17\"").substringBefore("id=\"none\"")
            assertTrue("$language: section 17", "id=\"s17\"" in faq && section.length > 3000)
            // The notice is the first thing after the title: it names the published REau.apk, and only the tools to test the Pod stay in REau Dev.
            val notice = section.substringAfter("</h2>").substringBefore("</div>")
            assertTrue("$language: the notice right after the heading: $notice", section.substringAfter("</h2>").startsWith("<div class=\"box note\">"))
            assertTrue("$language: the notice names the published REau.apk", "<code>REau.apk</code>" in notice)
            assertTrue("$language: the notice leads to the test build for the tools", "href=\"install.html#dev\"" in notice && "REau Dev" in notice)
            assertFalse("$language: the heading has no test mark", Regex("""17\. Tripper Pod \(""").containsMatchIn(faq))
            assertTrue("$language: the heading", "<h2>17. Tripper Pod</h2>" in faq && "<a href=\"#s17\">17. Tripper Pod</a>" in faq)
            assertFalse("$language: the file of the test build is not how to get the Pod", "REau-Dev.apk" in section)
            assertTrue("$language: the Bluetooth link", "Bluetooth" in section)
            assertTrue("$language: the table of contents lists it", "<a href=\"#s17\">17." in faq)
            for (question in 1..8) assertTrue("$language: s17-q$question", "id=\"s17-q$question\"" in section)
            val home = File(docs, "$language/index.html").readText()
            assertTrue("$language: the home page's section", "id=\"pod\"" in home && "faq.html#s17" in home)
            assertTrue("$language: the home page's title has no test mark", "<h2 id=\"pod\">Tripper Pod</h2>" in home)
            assertFalse("$language: the home page's section does not say test version only", "REau Dev" in home.substringAfter("id=\"pod\"").substringBefore("</p>"))
            assertTrue("$language: the install page leads to the section", "faq.html#s17" in File(docs, "$language/install.html").readText())
            val privacy = File(docs, "$language/privacy.html").readText()
            assertTrue("$language: the privacy page says what goes to the Pod", "Bluetooth" in privacy)
            assertFalse("$language: the privacy page does not limit the Pod to the test version", "REau Dev" in privacy)
        }
    }

    /** Each page says its own address (canonical and og:url, the home page of a language without the file's name) and its own language to whoever shares it (og:locale), the other nine as alternates. */
    @Test
    fun `the canonical and the og of every page are its own address and its own language, in the ten languages`() {
        val locales = mapOf(
            "pt" to "pt_BR", "en" to "en_US", "es" to "es_ES", "it" to "it_IT", "de" to "de_DE", "fr" to "fr_FR", "hi" to "hi_IN", "th" to "th_TH", "id" to "id_ID", "ko" to "ko_KR",
        )
        for (language in languages) for (page in pages(language)) {
            val html = page.readText()
            fun all(pattern: String) = Regex(pattern).findAll(html).map { it.groupValues[1] }.toList()
            val name = "${page.relativeTo(docs)}"
            val address = listOf("https://murkiriel.github.io/reau/$language/" + if (page.name == "index.html") "" else page.name)
            assertEquals("$name: canonical", address, all("""<link rel="canonical" href="([^"]*)">"""))
            assertEquals("$name: og:url", address, all("""<meta property="og:url" content="([^"]*)">"""))
            assertEquals("$name: og:locale", listOf(locales.getValue(language)), all("""<meta property="og:locale" content="([^"]*)">"""))
            assertEquals("$name: og:locale:alternate", (locales - language).values.sorted(), all("""<meta property="og:locale:alternate" content="([^"]*)">""").sorted())
        }
    }

    /** The wallpaper has a button of its own on the home screen and is no longer in the Settings (s7-q8), and the glossary (s16) says it is the user's picture, with a gallery and an editor, not something for testing. */
    @Test
    fun `the questions page leads to the wallpaper by its button on the home screen, and the glossary does not call it a test, in the ten languages`() {
        val glossary = mapOf(
            "pt" to "galeria e editor", "en" to "a gallery and an editor", "es" to "galería y editor", "it" to "galleria ed editor", "de" to "Galerie und Editor", "fr" to "une galerie et un éditeur",
            "hi" to "गैलरी और संपादक", "th" to "แกลเลอรีและตัวแก้ไข", "id" to "galeri dan editor", "ko" to "갤러리와 편집기",
        )
        for (language in languages) {
            val page = said(File(docs, "$language/faq.html").readText())
            val button = said(uiString(language, "group_card"))
            assertFalse("$language: the wallpaper is not in the Settings", "${said(uiString(language, "settings_title"))} → $button" in page)
            val answer = said(question(language, "s7-q8").substringAfter("</strong>"))
            assertTrue("$language: s7-q8 names the button as the app does", Regex("[“„«] ?${Regex.escape(button)} ?[”“»]").containsMatchIn(answer))
            val row = Regex("""<tr><td>([^<]*)</td><td>([^<]*)</td></tr>""").findAll(File(docs, "$language/faq.html").readText().substringAfter("<h2>16.").substringBefore("<h2>17."))
                .single { said(it.groupValues[1]) == button }.groupValues[2]
            assertTrue("$language: the glossary: $row", glossary.getValue(language) in row)
        }
    }

    /**
     * The Tripper Pod's own page (pod.html): led to from the home page and from section 17 of the questions, with no test mark and no word of the test build, with the app's own names for what it tells to
     * tap, and with its four pictures: the choice of the panel, the permission and the settings in the page's language, and the one full screen, whose map is in Portuguese (the other nine languages say it).
     */
    @Test
    fun `the page of the Tripper Pod has no test mark, uses the app's words and shows its four pictures, in the ten languages`() {
        val inPortuguese = mapOf(
            "en" to "in Portuguese", "es" to "en portugués", "it" to "in portoghese", "de" to "auf Portugiesisch", "fr" to "en portugais", "hi" to "पुर्तगाली", "th" to "ภาษาโปรตุเกส", "id" to "berbahasa Portugis",
            "ko" to "포르투갈어",
        )
        for (language in languages) {
            val page = File(docs, "$language/pod.html").readText()
            assertTrue("$language: the title has no test mark", "<title>Tripper Pod · REau</title>" in page && "<h1>Tripper Pod</h1>" in page)
            assertFalse("$language: the Pod is in the published app", "REau Dev" in page || "install.html#dev" in page)
            assertTrue("$language: since 0.5.0", "0.5.0" in page.substringAfter("id=\"desde\"").substringBefore("</div>"))
            assertFalse("$language: no picture left in a comment", "<!--" in page)
            assertTrue("$language: the home page leads to it", "href=\"pod.html\"" in File(docs, "$language/index.html").readText().substringAfter("<h2 id=\"pod\">").substringBefore("</p>"))
            assertTrue("$language: section 17 leads to it", "href=\"pod.html\"" in File(docs, "$language/faq.html").readText().substringAfter("<h2>17. Tripper Pod</h2>").substringBefore("</div>"))
            // What to tap is in bold; the captions of the pictures repeat some of the names, so the whole page would hide a wrong one in the steps.
            val words = said(Regex("""<strong>.*?</strong>""").findAll(page).joinToString(" | ") { it.value })
            for (key in listOf(
                "panel_ask_title", "panel_ask_continue_pod", "group_panel_type", "panel_type_title", "pod_orientation_title", "pod_landscape_size_title",
                "warn_pod_pin_title", "tile_aa_screen", "tile_wifi", "pod_back_title", "pod_back_allow", "pod_screen_back_title", "group_on_pod", "caller_title_pod", "group_voice",
            )) assertTrue("$language: names $key as the app does", said(uiString(language, key)) in words)
            for (key in listOf("pod_landscape_size_large", "pod_landscape_size_larger")) assertTrue("$language: names $key as the app does", said(uiString(language, key)) in said(page))
            val suffix = if (language == "pt") "" else "_$language"
            val pictures = Regex("""<figure><a class="zoom" href="../assets/img/([^"]+)"><img width="(\d+)" height="(\d+)" src="../assets/img/([^"]+)" alt="[^"]+" loading="lazy"></a><figcaption>([^<]+)</figcaption></figure>""")
                .findAll(page).map { it.groupValues }.toList()
            assertEquals("$language: the four pictures", listOf("pod_panel_choice$suffix.jpg", "pod_nearby$suffix.jpg", "pod_fullscreen.jpg", "pod_settings$suffix.jpg"), pictures.map { it[4] })
            for (picture in pictures) {
                assertEquals("$language: ${picture[4]} opens itself", picture[4], picture[1])
                val image = javax.imageio.ImageIO.read(File(docs, "assets/img/${picture[4]}"))
                assertEquals("$language: ${picture[4]}: its size", "${image.width}x${image.height}", "${picture[2]}x${picture[3]}")
            }
            if (language != "pt") assertTrue("$language: the full screen's caption says it is in Portuguese", inPortuguese.getValue(language) in pictures[2][5])
        }
    }

    /**
     * The nearby devices permission is no longer only the Pod's: with the Dash, from Android 17 on, it is what lets the headset be heard ([com.reau.app.settings.HeadsetPermission]). The table of the
     * permissions, the question about Gemini, the one about what goes to the Pod and the privacy page say so, by the name the app shows.
     */
    @Test
    fun `the site says that the headset needs the nearby devices permission from Android 17 on, in the ten languages`() {
        for (language in languages) {
            val name = uiString(language, "perm_headset_title").substringBefore('(').trim()
            for (id in listOf("s3-q3", "s8-q4", "s17-q8")) {
                val q = said(question(language, id))
                assertTrue("$language: $id names the permission", name in q)
                assertTrue("$language: $id says from which Android", "Android 17" in q)
            }
            val privacy = said(File(docs, "$language/privacy.html").readText()).substringAfter(name)
            assertTrue("$language: the privacy page says it of the Dash, right after the Pod", "Tripper Dash" in privacy.take(500) && "Android 17" in privacy.take(500))
        }
    }

    /** The script that swaps the language of the page without a reload knows the ten, and a language with no subtitle of its own in the player keeps the English one. */
    @Test
    fun `the script of the site knows the ten languages and keeps the English subtitles for a language with none`() {
        val js = File(docs, "assets/site.js").readText()
        assertTrue("the ten, in order", "var LANGS=['pt','en','es','it','de','fr','hi','th','id','ko'],LRE='(pt|en|es|it|de|fr|hi|th|id|ko)';" in js)
        assertTrue("a chapter's button goes to the point of the new language's video", Regex("""KEEP=\[[^]]*'data-t'""").containsMatchIn(js))
        assertTrue("a picture of the page's language is swapped with its size, not only its text", Regex("""KEEP=\[[^]]*'src','width','height']""").containsMatchIn(js))
        assertTrue("an unknown language is Portuguese, the site's first", "function known(g){return LANGS.indexOf(g)>-1?g:'pt';}" in js)
        assertTrue("the subtitle of a language with none is the English one", "===l;})?l:'en';" in js)
        assertTrue("the label of the button that goes back to the top is in each language", Regex("""it:'[^']+',de:'[^']+',fr:'[^']+',hi:'[^']+',th:'[^']+',id:'[^']+',ko:'[^']+'""").containsMatchIn(js))
    }

    /** The page for an address that is not there, and the home page that sends to a language, know the ten as well. */
    @Test
    fun `the 404 page and the home page name the ten languages`() {
        val notFound = File(docs, "404.html").readText()
        val home = File(docs, "index.html").readText()
        for (language in languages) {
            assertTrue("404: a block in $language", Regex("""<section lang="[^"]+" data-l="$language" """).containsMatchIn(notFound))
            assertTrue("404: the way back to /reau/$language/", "href=\"/reau/$language/\"" in notFound)
            val block = notFound.substringAfter(" data-l=\"$language\" data-title=").substringBefore("</section>")
            assertTrue("404: the button of the $language block", "<a class=\"btn p\" href=\"/reau/$language/\">" in block)
            assertTrue("home: the redirect knows $language", "'$language'" in home)
        }
        assertTrue("the whole code of the browser's language counts: Konkani (kok) is not Korean", "toLowerCase().split('-')[0]" in home && "toLowerCase().split('-')[0]" in notFound)
        assertTrue("an Indonesian browser can say \"in\"", "if(l==='in')l='id';" in home && "if(n==='in')n='id';" in notFound)
    }
}
