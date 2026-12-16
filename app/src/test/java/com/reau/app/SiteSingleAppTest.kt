package com.reau.app

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The site describes the app of today, which is one app (`com.reau.app`): no Lite or Full edition to choose, no step that turns on an
 * Accessibility service, no "Try again" button (the owner's decision of 15/11/2026, in the three languages). What may still be said is
 * history that is true and useful, and each such phrase is in [allowed]: the migration note for whoever has the old Lite installed and the
 * statements that the Accessibility service is gone. A page that says anything else about them fails here.
 *
 * The three videos (installation, problems, everyday use) were remade for 0.3.0, one narrated file per language (`video.pt.mp4`, `.en.mp4`,
 * `.es.mp4`), so no video says it is from an earlier version any more; the pictures were all redone for 0.4.1 (01/12/2026), so none does either. Each narrated video has its own subtitles and the other two
 * languages' subtitles on the same timing, and each install page offers the video of its own language, with its own subtitles first and chosen.
 * Read from the files, as [SiteIntegrityTest] does.
 */
class SiteSingleAppTest {
    private val root = listOf(File(".."), File(".")).first { File(it, "gradle/wrapper").isDirectory }
    private val docs = File(root, "docs")
    /** The languages of the narrated videos, and so of the subtitles and of the install pages' players. */
    private val narrations = listOf("pt", "en", "es")

    /** The nine languages of the site: the other six use the English video with the English subtitles. */
    private val languages = narrations + listOf("it", "de", "fr", "hi", "th", "id")
    private val videos = listOf("instalacao", "problemas", "uso")
    private fun pages(language: String) = File(docs, language).listFiles { f -> f.extension == "html" }!!.sortedBy { it.name }

    /** What a page may not say, by language: the old editions, the Accessibility step and the button that went with the service. */
    private val forbidden: Map<String, List<Regex>> = mapOf(
        "pt" to listOf(
            Regex("""\bLite\b"""), Regex("""\bCompleta\b"""), Regex("""acessibilidade""", RegexOption.IGNORE_CASE), Regex("""Tentar de novo"""),
        ),
        "en" to listOf(
            Regex("""\bLite\b"""), Regex("""\bFull edition\b"""), Regex("""accessibility""", RegexOption.IGNORE_CASE), Regex("""Try again"""),
        ),
        "es" to listOf(
            Regex("""\bLite\b"""), Regex("""\bCompleta\b"""), Regex("""accesibilidad""", RegexOption.IGNORE_CASE), Regex("""Intentar de nuevo|Reintentar"""),
        ),
        "it" to listOf(Regex("""\bLite\b"""), Regex("""accessibilità""", RegexOption.IGNORE_CASE)),
        "de" to listOf(Regex("""\bLite\b"""), Regex("""Bedienungshilfe""", RegexOption.IGNORE_CASE)),
        "fr" to listOf(Regex("""\bLite\b"""), Regex("""accessibilité""", RegexOption.IGNORE_CASE)),
        "hi" to listOf(Regex("""\bLite\b"""), Regex("""एक्सेसिबिलिटी""")),
        "th" to listOf(Regex("""\bLite\b"""), Regex("""การช่วยเหลือพิเศษ""")),
        "id" to listOf(Regex("""\bLite\b"""), Regex("""aksesibilitas""", RegexOption.IGNORE_CASE)),
    )

    /** The only phrases that may carry one of the forbidden words: history, never a step of today. */
    private val allowed: Map<String, List<String>> = mapOf(
        "pt" to listOf("antiga REau Lite", "Lite antiga", "a Lite tinha o pacote", "serviço de acessibilidade que as versões anteriores usavam", "configurações de Acessibilidade do Android"),
        "en" to listOf("old REau Lite", "old Lite", "the Lite had the package", "accessibility service that earlier versions used", "Android’s Accessibility settings"),
        "es" to listOf("antigua REau Lite", "Lite antigua", "la Lite tenía el paquete", "servicio de accesibilidad que usaban las versiones anteriores", "ajustes de Accesibilidad de Android"),
        "it" to listOf("vecchio REau Lite", "vecchio Lite", "il Lite aveva il pacchetto", "servizio di accessibilità usato dalle versioni precedenti", "impostazioni di Accessibilità di Android"),
        "de" to listOf("alten REau Lite", "alte REau Lite", "alte Lite", "das Lite hatte das Paket", "Bedienungshilfen-Dienst, den frühere Versionen nutzten", "Bedienungshilfen von Android"),
        "fr" to listOf("ancien REau Lite", "ancien Lite", "le Lite avait le paquet", "service d’accessibilité utilisé par les versions précédentes", "réglages d’Accessibilité d’Android"),
        "hi" to listOf("पुराने REau Lite", "पुराना REau Lite", "पुराना Lite", "Lite का पैकेज", "एक्सेसिबिलिटी सेवा", "एक्सेसिबिलिटी सेटिंग्स"),
        "th" to listOf("REau Lite เวอร์ชันเก่า", "Lite เดิม", "Lite ใช้แพ็กเกจ", "บริการการช่วยเหลือพิเศษ", "การตั้งค่าการช่วยเหลือพิเศษ"),
        "id" to listOf("REau Lite yang lama", "Lite yang lama", "Lite memakai paket", "Layanan aksesibilitas yang dipakai versi sebelumnya", "setelan Aksesibilitas Android"),
    )

    private fun offenders(language: String, html: String): List<String> {
        var text = html
        for (phrase in allowed.getValue(language).sortedByDescending { it.length }) text = text.replace(phrase, "")
        return forbidden.getValue(language).flatMap { rule -> rule.findAll(text).map { it.value }.toList() }
    }

    @Test
    fun `no page offers the Lite or the Full edition, an Accessibility step or a Try again button`() {
        for (language in languages) for (page in pages(language)) {
            assertEquals("${page.relativeTo(docs)}", emptyList<String>(), offenders(language, page.readText()))
        }
        for (page in listOf(File(docs, "index.html"), File(docs, "404.html"))) for (language in languages) {
            assertEquals("${page.relativeTo(docs)} ($language)", emptyList<String>(), offenders(language, page.readText()))
        }
    }

    @Test
    fun `every allowed phrase is still said by some page of its language`() {
        for (language in languages) {
            val text = pages(language).joinToString("\n") { it.readText() }
            for (phrase in allowed.getValue(language)) assertTrue("$language: '$phrase' is in no page (take it off the list)", phrase in text)
        }
    }

    @Test
    fun `the rule catches an old step that is not on the list`() {
        val old = mapOf(
            "pt" to listOf("Escolha a edição Lite", "Ligue a Acessibilidade", "Toque em Tentar de novo", "edição Completa"),
            "en" to listOf("Choose the Lite edition", "Turn on Accessibility", "Tap Try again", "the Full edition"),
            "es" to listOf("Elige la edición Lite", "Activa Accesibilidad", "Toca Intentar de nuevo", "edición Completa"),
            "it" to listOf("Scegli l’edizione Lite", "Attiva l’accessibilità"),
            "de" to listOf("Wähle die Edition Lite", "Schalte die Bedienungshilfen ein"),
            "fr" to listOf("Choisissez l’édition Lite", "Activez l’accessibilité"),
            "hi" to listOf("Lite संस्करण चुनें", "एक्सेसिबिलिटी चालू करें"),
            "th" to listOf("เลือกรุ่น Lite", "เปิดการช่วยเหลือพิเศษ"),
            "id" to listOf("Pilih edisi Lite", "Aktifkan aksesibilitas"),
        )
        for (language in languages) {
            for (sample in old.getValue(language)) assertTrue("$language: $sample", offenders(language, sample).isNotEmpty())
            for (phrase in allowed.getValue(language)) assertEquals("$language: $phrase", emptyList<String>(), offenders(language, "<p>$phrase</p>"))
        }
    }

    @Test
    fun `every video exists once per narration language, small enough, with a poster and subtitles in the three languages on the same timing`() {
        for (video in videos) for (narration in narrations) {
            val name = "$video.$narration"
            val mp4 = File(docs, "videos/$name.mp4")
            assertTrue("$name.mp4 is there", mp4.isFile)
            assertTrue("$name.mp4 is under 6.5 MB (the repository carries nine of them): ${mp4.length()}", mp4.length() in 1_000_000L..6_500_000L)
            assertTrue("$name.jpg poster", File(docs, "videos/$name.jpg").isFile)
            val own = cuesOf(File(docs, "videos/$name.vtt"))
            assertEquals("$name.vtt", emptyList<String>(), problemsOf(own))
            for (sub in narrations - narration) {
                val other = cuesOf(File(docs, "videos/$name.$sub.vtt"))
                assertEquals("$name.$sub.vtt: cue by cue the times of the narration", own.map { it.from to it.to }, other.map { it.from to it.to })
                assertTrue("$name.$sub.vtt: another language", other.map { it.text } != own.map { it.text })
            }
        }
    }

    @Test
    fun `each install page offers the video of its own language, with the poster, its subtitles chosen and the other two as options`() {
        val said = mapOf(
            "pt" to "Cada página tem a narração no seu idioma",
            "en" to "Each page has the narration in its own language",
            "es" to "Cada página tiene la narración en su propio idioma",
        )
        for (language in narrations) {
            val html = File(docs, "$language/install.html").readText()
            assertTrue("$language: says the narration is in its language", said.getValue(language) in html)
            val players = Regex("""<video [^>]*>.*?</video>""", RegexOption.DOT_MATCHES_ALL).findAll(html).map { it.value }.toList()
            assertEquals("$language: players", videos.size, players.size)
            for ((index, video) in videos.withIndex()) {
                val player = players[index]
                val opening = player.substringBefore(">") + ">"
                for (attribute in listOf("controls", "playsinline", "preload=\"metadata\"", "poster=\"../videos/$video.$language.jpg\"", "aria-label=\"")) {
                    assertTrue("$language/$video: $attribute", attribute in opening)
                }
                assertTrue("$language/$video: the narrated file of its language", "<source src=\"../videos/$video.$language.mp4\" type=\"video/mp4\">" in player)
                val tracks = Regex("""<track [^>]*>""").findAll(player).map { it.value }.toList()
                assertEquals("$language/$video: tracks", narrations.size, tracks.size)
                val own = tracks.first()
                assertTrue("$language/$video: its own subtitles first and chosen: $own", "src=\"../videos/$video.$language.vtt\"" in own && "srclang=\"$language\"" in own && own.endsWith(" default>") && "label=" in own)
                for (sub in narrations - language) {
                    val found = tracks.count { "src=\"../videos/$video.$language.$sub.vtt\"" in it && "srclang=\"$sub\"" in it && "label=" in it && "default" !in it }
                    assertEquals("$language/$video: the $sub subtitles as an option", 1, found)
                }
            }
        }
    }

    @Test
    fun `the install pages of the six languages with no narration show the English video, with the English subtitles chosen, and say so`() {
        for (language in languages - narrations) {
            val html = File(docs, "$language/install.html").readText()
            val players = Regex("""<video [^>]*>.*?</video>""", RegexOption.DOT_MATCHES_ALL).findAll(html).map { it.value }.toList()
            assertEquals("$language: players", videos.size, players.size)
            for ((index, video) in videos.withIndex()) {
                val player = players[index]
                assertTrue("$language/$video: the English file", "<source src=\"../videos/$video.en.mp4\" type=\"video/mp4\">" in player)
                assertTrue("$language/$video: the English poster", "poster=\"../videos/$video.en.jpg\"" in player)
                assertTrue("$language/$video: the English subtitles first and chosen", Regex("""<track [^>]*src="../videos/$video\.en\.vtt"[^>]*srclang="en"[^>]*default>""").containsMatchIn(player))
            }
            assertTrue("$language: the line that says the videos are English", "<p class=\"lead\">" in html && html.substringAfter("<p class=\"lead\">").substringBefore("</p>").isNotBlank())
        }
    }

    @Test
    fun `the script swaps the narrated file, the poster and the subtitles when the language changes in the page`() {
        val js = File(docs, "assets/site.js").readText()
        assertTrue("the function is there", "function syncVideo(a,b){" in js)
        val body = js.substringAfter("function syncVideo(a,b){").substringBefore("function sync(a,b){")
        for (part in listOf("poster", "source,track", "a.load()", "currentTime", "textTracks")) assertTrue("syncVideo: $part", part in body)
        assertTrue("sync calls it for a video", "if(a.tagName==='VIDEO'){syncVideo(a,b);return;}" in js)
    }

    @Test
    fun `the script offers the Spanish track to the Spanish pages and gives no language another one`() {
        val js = File(docs, "assets/site.js").readText()
        assertTrue("the function is there", "function tracks(l){" in js)
        val body = js.substringAfter("function tracks(l){").substringBefore("function apply(")
        assertTrue("the function has its body", "textTracks" in body && "srclang" in body)
        assertFalse("tracks() must not change the language it was given", Regex("""\bl\s*=[^=]""").containsMatchIn(body))
    }

    @Test
    fun `no picture or video says it is from an earlier version`() {
        val notice = mapOf(
            "pt" to "Imagem de uma versão anterior do app.",
            "en" to "Picture from an earlier version of the app.",
            "es" to "Imagen de una versión anterior de la app.",
        )
        for (language in languages) {
            // Every picture was redone for 0.4.1, the "Connect to device" request too (on the phone, with the bench's dash, 01/12/2026): no page keeps the notice.
            for (page in pages(language)) {
                val html = page.readText()
                assertFalse("${page.relativeTo(docs)}: a notice class", "class=\"old\"" in html)
                assertFalse("${page.relativeTo(docs)}: a notice text", notice[language]?.let { it in html } ?: false)
            }
        }
    }
}

private class SiteVttCue(val from: Long, val to: Long, val text: String)

private fun millis(time: String): Long {
    val parts = Regex("""(\d\d):(\d\d):(\d\d)\.(\d{3})""").matchEntire(time)?.groupValues ?: error("not a WebVTT time: $time")
    return ((parts[1].toLong() * 60 + parts[2].toLong()) * 60 + parts[3].toLong()) * 1000 + parts[4].toLong()
}

/** The cues of a WebVTT file, after checking its header and that each cue has its number (1, 2, 3...) and its times. */
private fun cuesOf(file: File): List<SiteVttCue> {
    assertTrue("${file.name} is there", file.isFile)
    val blocks = file.readText().replace("\r\n", "\n").trim().split("\n\n")
    assertEquals("${file.name}: header", "WEBVTT", blocks.first())
    return blocks.drop(1).mapIndexed { index, block ->
        val lines = block.split("\n")
        assertEquals("${file.name}: cue number", (index + 1).toString(), lines[0])
        val times = Regex("""(\S+) --> (\S+)""").matchEntire(lines[1])?.groupValues ?: error("${file.name}: no times in cue ${index + 1}")
        SiteVttCue(millis(times[1]), millis(times[2]), lines.drop(2).joinToString("\n"))
    }
}

/** What is wrong with the cues of one subtitle file: they go forward with no overlap, from 0, and have text; there are enough of them. */
private fun problemsOf(cues: List<SiteVttCue>): List<String> {
    if (cues.size < 10) return listOf("too few cues")
    val problems = mutableListOf<String>()
    if (cues.first().from != 0L) problems += "the narration does not start at 0"
    cues.forEachIndexed { i, cue ->
        if (cue.text.isBlank()) problems += "cue ${i + 1} has no text"
        if (cue.to <= cue.from) problems += "cue ${i + 1} ends before it starts"
        if (i > 0 && cue.from < cues[i - 1].to) problems += "cue ${i + 1} starts before the one before it ends"
    }
    return problems
}
