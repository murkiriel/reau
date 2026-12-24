package com.reau.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The install page (17/12/2026) is direct, in the ten languages: one short line and the button to the newest Release first, the installation video right below it (with the note about the
 * narration and the subtitles under it), "Which APK to download" in two lines, the written summary ("Prefer to read?"), the videos of problems and of everyday use, and the check of the APK
 * (the fingerprint) at the very end. No mention of the test build, REau Dev, before the summary. Read from the files, as [SiteIntegrityTest] does.
 */
class SiteInstallOrderTest {
    private val root = listOf(File(".."), File(".")).first { File(it, "gradle/wrapper").isDirectory }
    private val docs = File(root, "docs")
    private val languages = listOf("pt", "en", "es", "it", "de", "fr", "hi", "th", "id", "ko")

    /** The Release page, not the direct file link, which only works once a Release carries REau.apk (the newest, v0.4.1, has only REau-0.4.1.apk): every download button of the site and of the READMEs goes here. */
    private val releasePage = "https://github.com/Murkiriel/reau/releases/latest"

    private val prefer = mapOf(
        "pt" to "Prefere ler? ", "en" to "Prefer to read? ", "es" to "¿Prefieres leer? ", "it" to "Preferisci leggere? ", "de" to "Lieber lesen? ",
        "fr" to "Vous préférez lire\u00a0? ", "hi" to "पढ़ना पसंद करेंगे? ", "th" to "ชอบอ่านมากกว่าไหม? ", "id" to "Lebih suka membaca? ", "ko" to "읽는 편이 좋으신가요? ",
    )

    private fun main(language: String) = File(docs, "$language/install.html").readText().substringAfter("<main id=\"c\">").substringBefore("</main>")

    @Test
    fun `the first things are one short line, the button to the newest Release and the installation video`() {
        for (language in languages) {
            val main = main(language)
            val top = main.substringBefore("<div class=\"videos\">")
            assertTrue("$language: the heading, the line and the button come before the video", top.startsWith("<h1>") && "<p class=\"lead\">" in top)
            assertEquals("$language: only the line and the button before the video: $top", 2, Regex("""<p[ >]""").findAll(top).count())
            assertFalse("$language: no section before the video", "<h2" in top)
            assertEquals("$language: the one main button leads to the Release page", listOf(releasePage), Regex("""class="btn p" href="([^"]+)"""").findAll(main).map { it.groupValues[1] }.toList())
            val button = main.indexOf("class=\"btn p\"")
            val video = main.indexOf("<video")
            assertTrue("$language: the button comes before the video", button in 0 until video)
            assertTrue("$language: the first video is the installation one", "poster=\"../videos/instalacao." in main.substring(video, main.indexOf(">", video) + 1))
        }
    }

    @Test
    fun `the sections follow the order button, installation video, which APK, summary, problems and use videos, test build, check of the APK`() {
        for (language in languages) {
            val main = main(language)
            val ids = Regex("""\sid="([^"]+)"""").findAll(main).map { it.groupValues[1] }.toList()
            assertEquals("$language: the ids in order", listOf("qual-apk", "resumo", "migracao", "obtainium", "dev", "conferir-apk"), ids)
            val posters = Regex("""poster="\.\./videos/([a-z]+)\.""").findAll(main).map { it.groupValues[1] }.toList()
            assertEquals("$language: the videos in order", listOf("instalacao", "problemas", "uso"), posters)
            val at = { what: String -> main.indexOf(what).also { assertTrue("$language: $what", it >= 0) } }
            val videos = Regex("""<video """).findAll(main).map { it.range.first }.toList()
            assertEquals("$language: three players", 3, videos.size)
            assertTrue("$language: video, which APK, summary", videos[0] < at("id=\"qual-apk\"") && at("id=\"qual-apk\"") < at("id=\"resumo\""))
            assertTrue("$language: the summary comes before the videos of problems and use", at("id=\"resumo\"") < videos[1] && videos[1] < videos[2])
            assertTrue("$language: the check of the APK is after the last video, the tip and the test build", videos[2] < at("id=\"obtainium\"") && at("id=\"dev\"") < at("id=\"conferir-apk\""))
            assertFalse("$language: nothing after the check but its own text", "<h2" in main.substringAfter("id=\"conferir-apk\""))
        }
    }

    @Test
    fun `the note about the narration and the subtitles is right under the installation video`() {
        for (language in languages) {
            val main = main(language)
            val note = main.indexOf("<p class=\"subs\"")
            assertTrue("$language: the note", note > 0)
            assertTrue("$language: after the first video and before the next block", main.indexOf("</video>") < note && note < main.indexOf("id=\"qual-apk\""))
            assertEquals("$language: no other player between the video and its note", 1, Regex("<video ").findAll(main.substring(0, note)).count())
        }
    }

    @Test
    fun `which APK to download is two lines, the file in the Assets of the Release, and the source code items to ignore, nothing more`() {
        for (language in languages) {
            val section = main(language).substringAfter("id=\"qual-apk\"").substringBefore("<h2")
            assertEquals("$language: two paragraphs: $section", 2, Regex("""<p>""").findAll(section).count())
            val first = section.substringAfter("<p>").substringBefore("</p>")
            assertTrue("$language: the Release page is linked", "href=\"$releasePage\"" in first)
            assertTrue("$language: Assets and the .apk file with the version in the name: $first", "<strong>Assets</strong>" in first && "<code>.apk</code>" in first && Regex("""<code>REau-&lt;[^&]+&gt;\.apk</code>""").containsMatchIn(first))
            val second = section.substringAfter("</p><p>").substringBefore("</p>")
            assertTrue("$language: the Source code items are named, with zip and tar.gz: $second", "Source code" in second && "zip" in second && "tar.gz" in second)
            assertFalse("$language: no license talk and no repository link in the two lines: $second", "AGPL" in section || "<a " in second)
            assertTrue("$language: the second line is short (${second.length} characters)", second.length < 140)
        }
    }

    /** The sentence about the exact source code and the AGPL-3.0 (kept whole by [SiteIntegrityTest]) is at the very end, in "Checking the APK", not in "Which APK to download". */
    @Test
    fun `the AGPL sentence is in the check of the APK at the end, not in which APK to download`() {
        for (language in languages) {
            val main = main(language)
            val end = main.substringAfter("id=\"conferir-apk\"")
            assertTrue("$language: AGPL-3.0 in the check of the APK", "AGPL-3.0" in end && "href=\"https://github.com/Murkiriel/reau\"" in end)
            assertFalse("$language: no AGPL before the check of the APK", "AGPL" in main.substringBefore("id=\"conferir-apk\""))
        }
    }

    /** The file downloaded from the Release is REau-<version>.apk, so the commands of the check name it that way (the bare REau.apk is not what the reader has), in the ten languages. */
    @Test
    fun `the commands of the check of the APK name the downloaded file with its version, never the bare REau dot apk`() {
        for (language in languages) {
            val check = main(language).substringAfter("id=\"conferir-apk\"")
            val commands = Regex("""<code>((?:apksigner|certutil)[^<]*)</code>""").findAll(check).map { it.groupValues[1] }.toList()
            assertEquals("$language: the two commands that name the file: $commands", 2, commands.size)
            for (command in commands) {
                assertTrue("$language: the file with the version in the name: $command", Regex("""REau-&lt;[^&]+&gt;\.apk""").containsMatchIn(command))
                assertFalse("$language: no bare REau.apk: $command", Regex("""(?<!-)REau\.apk""").containsMatchIn(command) || " REau.apk" in command)
            }
            assertFalse("$language: no bare REau.apk anywhere in the check", "<code>REau.apk" in check || " REau.apk" in check)
        }
    }

    /** The first step of the summary is short and about installing: no talk of the test (debug) build, of uninstalling or of sharing the logs. */
    @Test
    fun `the first step of the summary is short, with no word about the debug build or uninstalling`() {
        val steps = mapOf(
            "pt" to "Baixe e instale o APK (<code>REau-&lt;versão&gt;.apk</code>) da página de Releases; uma versão nova instala por cima e mantém os ajustes.",
            "en" to "Download and install the APK (<code>REau-&lt;version&gt;.apk</code>) from the Releases page; a new version installs over the old one and keeps the settings.",
            "es" to "Descarga e instala el APK (<code>REau-&lt;versión&gt;.apk</code>) desde la página de Releases; una versión nueva se instala sobre la anterior y conserva los ajustes.",
            "it" to "Scarica e installa l’APK (<code>REau-&lt;version&gt;.apk</code>) dalla pagina delle Release; una nuova versione si installa sopra la vecchia e mantiene le impostazioni.",
            "de" to "Lade die APK (<code>REau-&lt;version&gt;.apk</code>) von der Releases-Seite herunter und installiere sie; eine neue Version wird über die alte installiert und behält die Einstellungen.",
            "fr" to "Téléchargez et installez l’APK (<code>REau-&lt;version&gt;.apk</code>) depuis la page des Releases\u00a0; une nouvelle version s’installe par-dessus l’ancienne et garde les réglages.",
            "hi" to "रिलीज़ पेज से APK (<code>REau-&lt;version&gt;.apk</code>) डाउनलोड करके इंस्टॉल करें; नया वर्शन पुराने के ऊपर इंस्टॉल होता है और सेटिंग्स बनाए रखता है।",
            "th" to "ดาวน์โหลดและติดตั้ง APK (<code>REau-&lt;version&gt;.apk</code>) จากหน้ารีลีส เวอร์ชันใหม่ติดตั้งทับของเดิมและเก็บการตั้งค่าไว้",
            "id" to "Unduh dan pasang APK (<code>REau-&lt;version&gt;.apk</code>) dari halaman Releases; versi baru dipasang di atas yang lama dan mempertahankan setelan.",
            "ko" to "Releases 페이지에서 APK(<code>REau-&lt;version&gt;.apk</code>)를 내려받아 설치합니다. 새 버전은 이전 버전 위에 설치되며 설정이 유지됩니다.",
        )
        for (language in languages) {
            val first = main(language).substringAfter("<h2 id=\"resumo\">").substringAfter("<ol><li>").substringBefore("</li>")
            assertEquals("$language: the first step", steps.getValue(language), first)
        }
    }

    /** Every download button points at the Release page, in the home page of the ten languages and in the three READMEs, and no page promises the direct file link. */
    @Test
    fun `the download buttons of the home pages and of the READMEs open the Release page, and no page promises the direct file link`() {
        for (language in languages) {
            val home = File(docs, "$language/index.html").readText()
            assertEquals("$language: the home page's button", listOf(releasePage), Regex("""class="btn p" href="([^"]+)"""").findAll(home).map { it.groupValues[1] }.toList())
        }
        for (readme in listOf("README.md", "README.pt-br.md", "README.es.md")) {
            val text = File(root, readme).readText()
            assertEquals("$readme: the badge, the link of the top and the step 3 open the Release page", 3, Regex("""[("]${Regex.escape(releasePage)}[")]""").findAll(text).count())
        }
        val pages = docs.walkTopDown().filter { it.isFile && (it.extension == "html" || it.extension == "md") }.toList() + listOf("README.md", "README.pt-br.md", "README.es.md").map { File(root, it) }
        for (page in pages) assertFalse("${page.name}: promises the direct file link", "releases/latest/download/REau.apk" in page.readText())
    }

    @Test
    fun `the test build is not mentioned before the summary, nor the direct file link anywhere before a Release has it`() {
        for (language in languages) {
            val top = main(language).substringBefore("id=\"resumo\"")
            for (word in listOf("dev-build", "REau-Dev", "REau Dev", "latest/download")) assertFalse("$language: $word before the summary", word in top)
            assertTrue("$language: the test build is still in its box, with the section 17 of the FAQ", Regex("""id="dev"><p>[^<]*<a href="https://github\.com/Murkiriel/reau/releases/download/dev-build/REau-Dev\.apk"""").containsMatchIn(main(language)) && "faq.html#s17" in main(language).substringAfter("id=\"dev\""))
        }
    }

    @Test
    fun `the summary has its title asking if the reader prefers to read, its four steps, and the tip and the notes are kept`() {
        for (language in languages) {
            val main = main(language)
            val summary = main.substringAfter("<h2 id=\"resumo\">").substringBefore("</ol>")
            assertTrue("$language: the title: ${summary.take(60)}", summary.startsWith(prefer.getValue(language)))
            assertEquals("$language: four steps", 4, Regex("<li>").findAll(summary).count())
            assertTrue("$language: the tip about Obtainium", "https://github.com/ImranR98/Obtainium" in main.substringAfter("id=\"obtainium\"").substringBefore("</div>"))
            assertTrue("$language: the note for who comes from the Lite", "com.reau.app.lite" in main.substringAfter("id=\"migracao\"").substringBefore("</div>"))
        }
    }
}
