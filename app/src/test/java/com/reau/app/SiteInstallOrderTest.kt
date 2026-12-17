package com.reau.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The install page (17/12/2026) is direct, in the nine languages: one short line and the button to the newest Release first, the installation video right below it (with the note about the
 * narration and the subtitles under it), "Which APK to download" in two lines, the written summary ("Prefer to read?"), the videos of problems and of everyday use, and the check of the APK
 * (the fingerprint) at the very end. No mention of the test build, REau Dev, before the summary. Read from the files, as [SiteIntegrityTest] does.
 */
class SiteInstallOrderTest {
    private val root = listOf(File(".."), File(".")).first { File(it, "gradle/wrapper").isDirectory }
    private val docs = File(root, "docs")
    private val languages = listOf("pt", "en", "es", "it", "de", "fr", "hi", "th", "id")

    /** The Release page, not the fixed file link, which only works once a Release carries REau.apk (the newest, v0.4.1, has only REau-0.4.1.apk). */
    private val releasePage = "https://github.com/Murkiriel/reau/releases/latest"

    private val prefer = mapOf(
        "pt" to "Prefere ler? ", "en" to "Prefer to read? ", "es" to "¿Prefieres leer? ", "it" to "Preferisci leggere? ", "de" to "Lieber lesen? ",
        "fr" to "Vous préférez lire ? ", "hi" to "पढ़ना पसंद है? ", "th" to "ชอบอ่านมากกว่าไหม? ", "id" to "Lebih suka membaca? ",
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
    fun `which APK to download is two lines, the file in the Assets of the Release, with the source code explained`() {
        for (language in languages) {
            val section = main(language).substringAfter("id=\"qual-apk\"").substringBefore("<h2")
            assertEquals("$language: two paragraphs: $section", 2, Regex("""<p>""").findAll(section).count())
            val first = section.substringAfter("<p>").substringBefore("</p>")
            assertTrue("$language: the Release page is linked", "href=\"$releasePage\"" in first)
            assertTrue("$language: Assets and the .apk file with the version in the name: $first", "<strong>Assets</strong>" in first && "<code>.apk</code>" in first && Regex("""<code>REau-&lt;[^&]+&gt;\.apk</code>""").containsMatchIn(first))
            val second = section.substringAfter("</p><p>").substringBefore("</p>")
            assertTrue("$language: the Source code items are named, and the repository linked", "Source code" in second && "href=\"https://github.com/Murkiriel/reau\"" in second)
        }
    }

    @Test
    fun `the test build is not mentioned before the summary, nor the fixed file link before a Release has it`() {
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
