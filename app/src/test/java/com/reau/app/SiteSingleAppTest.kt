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
 * `.es.mp4`; French, Italian and Hindi came on 17/12/2026), so no video says it is from an earlier version any more; the pictures were all redone for 0.4.1 (01/12/2026), so none does either. Each narrated video has its own subtitles and
 * the subtitles of other languages on the same timing, and each install page offers the video of its own language, with its own subtitles first and chosen; German, Thai, Indonesian and Korean have no narration of their own: their pages show
 * the English video with the subtitles of their language first and chosen. The chapters of each player start where a scene of the narration starts.
 * Read from the files, as [SiteIntegrityTest] does.
 */
class SiteSingleAppTest {
    private val root = listOf(File(".."), File(".")).first { File(it, "gradle/wrapper").isDirectory }
    private val docs = File(root, "docs")
    /** The languages of the narrated videos, and so of the files `video.<language>.mp4`. */
    private val narrations = listOf("pt", "en", "es", "fr", "it", "hi")

    /** The ten languages of the site, in the order of the switcher: German, Thai, Indonesian and Korean use the English video. */
    private val languages = listOf("pt", "en", "es", "it", "de", "fr", "hi", "th", "id", "ko")

    /** The subtitles each narrated video carries besides its own (`video.<narration>.<language>.vtt`), and no others. */
    private val otherSubtitles = mapOf(
        "pt" to listOf("en", "es"), "en" to listOf("pt", "es", "de", "th", "id", "ko"), "es" to listOf("pt", "en"),
        "fr" to listOf("en", "pt", "es"), "it" to listOf("en", "pt", "es"), "hi" to listOf("en", "pt", "es"),
    )

    /** The name of each language in its own words, as the player's subtitle menu and the language switcher write it. */
    private val endonyms = mapOf(
        "pt" to "Português", "en" to "English", "es" to "Español", "fr" to "Français", "it" to "Italiano",
        "hi" to "हिन्दी", "de" to "Deutsch", "th" to "ไทย", "id" to "Bahasa Indonesia", "ko" to "한국어",
    )

    /** What each install page offers: the narration of its video and the subtitle languages in the player, the first one chosen. */
    private val players = mapOf(
        "pt" to ("pt" to listOf("pt", "en", "es")), "en" to ("en" to listOf("en", "pt", "es")), "es" to ("es" to listOf("es", "pt", "en")),
        "fr" to ("fr" to listOf("fr", "en", "pt", "es")), "it" to ("it" to listOf("it", "en", "pt", "es")), "hi" to ("hi" to listOf("hi", "en", "pt", "es")),
        "de" to ("en" to listOf("de", "en", "pt", "es")), "th" to ("en" to listOf("th", "en", "pt", "es")), "id" to ("en" to listOf("id", "en", "pt", "es")),
        "ko" to ("en" to listOf("ko", "en", "pt", "es")),
    )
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
        "ko" to listOf(Regex("""\bLite\b|Lite(?=[가-힣])"""), Regex("""접근성""")),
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
        "id" to listOf("REau Lite yang lama", "Lite yang lama", "Lite memakai paket", "Layanan aksesibilitas yang dipakai versi sebelumnya", "layanan aksesibilitas yang dipakai versi sebelumnya", "setelan Aksesibilitas Android"),
        "ko" to listOf("예전 REau Lite", "예전 Lite", "Lite의 패키지는", "이전 버전이 쓰던 접근성 서비스", "Android의 접근성 설정"),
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
            "ko" to listOf("Lite 에디션을 선택하세요", "Lite를 선택하세요", "접근성을 켜세요"),
        )
        for (language in languages) {
            for (sample in old.getValue(language)) assertTrue("$language: $sample", offenders(language, sample).isNotEmpty())
            for (phrase in allowed.getValue(language)) assertEquals("$language: $phrase", emptyList<String>(), offenders(language, "<p>$phrase</p>"))
        }
    }

    @Test
    fun `every video exists once per narration language, small enough, with a poster and subtitles in the other languages on the same timing`() {
        for (video in videos) for (narration in narrations) {
            val name = "$video.$narration"
            val mp4 = File(docs, "videos/$name.mp4")
            assertTrue("$name.mp4 is there", mp4.isFile)
            assertTrue("$name.mp4 is under 6.5 MB (the repository carries eighteen of them): ${mp4.length()}", mp4.length() in 1_000_000L..6_500_000L)
            assertTrue("$name.jpg poster", File(docs, "videos/$name.jpg").isFile)
            val own = cuesOf(File(docs, "videos/$name.vtt"))
            assertEquals("$name.vtt", emptyList<String>(), problemsOf(own))
            val found = File(docs, "videos").list { _, file -> file.startsWith("$name.") && file.endsWith(".vtt") }!!.map { it.removePrefix("$name.") }.filter { it != "vtt" }.map { it.removeSuffix(".vtt") }.sorted()
            assertEquals("$name: the subtitle files of the other languages", otherSubtitles.getValue(narration).sorted(), found)
            for (sub in otherSubtitles.getValue(narration)) {
                val other = cuesOf(File(docs, "videos/$name.$sub.vtt"))
                assertEquals("$name.$sub.vtt: cue by cue the times of the narration", own.map { it.from to it.to }, other.map { it.from to it.to })
                assertTrue("$name.$sub.vtt: another language", other.map { it.text } != own.map { it.text })
            }
        }
    }

    @Test
    fun `each install page offers the video of its language, with the poster, its subtitles chosen and the others as options`() {
        for (language in languages) {
            val (narration, subtitles) = players.getValue(language)
            val html = File(docs, "$language/install.html").readText()
            val found = Regex("""<video [^>]*>.*?</video>""", RegexOption.DOT_MATCHES_ALL).findAll(html).map { it.value }.toList()
            assertEquals("$language: players", videos.size, found.size)
            for ((index, video) in videos.withIndex()) {
                val player = found[index]
                val opening = player.substringBefore(">") + ">"
                for (attribute in listOf("controls", "playsinline", "preload=\"metadata\"", "poster=\"../videos/$video.$narration.jpg\"", "aria-label=\"")) {
                    assertTrue("$language/$video: $attribute", attribute in opening)
                }
                assertTrue("$language/$video: the narrated file", "<source src=\"../videos/$video.$narration.mp4\" type=\"video/mp4\">" in player)
                val tracks = Regex("""<track [^>]*>""").findAll(player).map { it.value }.toList()
                assertEquals("$language/$video: tracks", subtitles.size, tracks.size)
                for ((position, sub) in subtitles.withIndex()) {
                    val file = if (sub == narration) "$video.$narration.vtt" else "$video.$narration.$sub.vtt"
                    val track = tracks[position]
                    assertTrue("$language/$video: track ${position + 1} is $file in $sub with a label: $track", "src=\"../videos/$file\"" in track && "srclang=\"$sub\"" in track && "label=\"${endonyms.getValue(sub)}\"" in track)
                    assertEquals("$language/$video: only the first track is chosen: $track", position == 0, track.endsWith(" default>"))
                }
            }
        }
    }

    @Test
    fun `the chapters of every player start where a scene of the narration starts, in order, with the time they show`() {
        for (language in languages) {
            val (narration, _) = players.getValue(language)
            val html = File(docs, "$language/install.html").readText()
            val blocks = html.substringAfter("<div class=\"videos\">").substringBefore("<p class=\"note-small\"").split("<div class=\"vid\">").drop(1)
            assertEquals("$language: blocks", videos.size, blocks.size)
            for ((index, video) in videos.withIndex()) {
                val cues = cuesOf(File(docs, "videos/$video.$narration.vtt"))
                val chapters = Regex("""data-t="([\d.]+)"><span class="tm">(\d+):(\d\d)</span> (.*?)</button>""").findAll(blocks[index])
                    .map { SiteChapter(it.groupValues[1].toDouble(), it.groupValues[2].toInt(), it.groupValues[3].toInt(), it.groupValues[4]) }.toList()
                assertTrue("$language/$video: chapters", chapters.size >= 9)
                assertEquals("$language/$video: in order", chapters.map { it.time }.sorted(), chapters.map { it.time })
                for (chapter in chapters) {
                    val cue = cues.firstOrNull { kotlin.math.abs(it.from - chapter.time * 1000) <= 60 }
                    assertTrue("$language/$video: the chapter at ${chapter.time} is not the start of a scene of $video.$narration.vtt", cue != null)
                    assertEquals("$language/$video: the time shown for ${chapter.time}", chapter.time.toInt(), chapter.minutes * 60 + chapter.seconds)
                    // When the page's language is the narration's, the button says what the scene says: a chapter pointing at the next scene would not.
                    if (language == narration) assertEquals("$language/$video: the button of the chapter at ${chapter.time} and the scene that starts there", plain(cue!!.text), plain(chapter.text))
                }
            }
        }
    }

    @Test
    fun `each install page says in what language its videos are spoken and which subtitles are on, and none says there are no videos yet`() {
        val said = mapOf(
            "pt" to "Cada página tem a narração no seu idioma (português do Brasil, inglês, espanhol, francês, italiano ou hindi; alemão, tailandês, indonésio e coreano usam a narração em inglês)",
            "en" to "Each page has the narration in its own language (Brazilian Portuguese, English, Spanish, French, Italian or Hindi; German, Thai, Indonesian and Korean use the English narration)",
            "es" to "Cada página tiene la narración en su propio idioma (portugués de Brasil, inglés, español, francés, italiano o hindi; alemán, tailandés, indonesio y coreano usan la narración en inglés)",
            "fr" to "Elles sont narrées en français, avec les sous-titres français activés par défaut",
            "it" to "Sono narrati in italiano, con i sottotitoli in italiano attivi per impostazione predefinita",
            "hi" to "उनकी आवाज़ हिन्दी में है, और हिन्दी सबटाइटल डिफ़ॉल्ट रूप से चालू हैं",
            "de" to "Sie sind auf Englisch gesprochen, mit deutschen Untertiteln, die standardmäßig eingeschaltet sind",
            "th" to "บรรยายเป็นภาษาอังกฤษ และเปิดคำบรรยายภาษาไทยไว้เป็นค่าเริ่มต้น",
            "id" to "Video dinarasikan dalam bahasa Inggris, dengan subtitel bahasa Indonesia yang aktif secara bawaan",
            "ko" to "동영상은 영어로 해설되며, 한국어 자막이 기본으로 켜져 있습니다",
        )
        val notYet = mapOf(
            "de" to "noch keine Videos", "fr" to "pas encore de vidéos", "it" to "non ci sono ancora video",
            "hi" to "अभी वीडियो नहीं", "th" to "ยังไม่มีวิดีโอ", "id" to "belum ada video", "ko" to "아직 동영상이 없습니다",
        )
        for (language in languages) {
            val html = File(docs, "$language/install.html").readText()
            val lead = html.substringAfter("<p class=\"subs\" style=\"color:var(--muted)\">").substringBefore("</p>")
            assertTrue("$language: the note under the first video says the language of the videos and of the subtitles: $lead", said.getValue(language) in lead)
            notYet[language]?.let { assertFalse("$language: says there are no videos yet", it in html) }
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
    fun `the script changes the subtitles alone when two languages share the same video file`() {
        val js = File(docs, "assets/site.js").readText()
        val body = js.substringAfter("function syncVideo(a,b){").substringBefore("function sync(a,b){")
        val same = body.substringAfter("if(sa.getAttribute('src')===sb.getAttribute('src')){").substringBefore("var frac=")
        assertTrue("same file: the tracks are compared and swapped", "if(ta!==tb){" in same && "removeChild" in same && "importNode" in same && ".track.mode=" in same)
        assertTrue("same file: with the subtitles off a new track is not chosen by itself", "if(!on)c.removeAttribute('default')" in same)
        assertTrue("same file: it leaves before the video is loaded again", same.trimEnd().endsWith("return;}"))
        assertFalse("same file: the video is not loaded again", "a.load()" in same)
        assertTrue("the video of another file still loads again", "a.load()" in body.substringAfter("var frac="))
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

private class SiteChapter(val time: Double, val minutes: Int, val seconds: Int, val text: String)

/** A line of text as a reader sees it: HTML entities decoded, both kinds of apostrophe and quote as one, spaces (and no-break spaces) as one. */
private fun plain(text: String) = text.replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"")
    .replace('\u2019', '\'').replace('\u2018', '\'').replace('\u201C', '"').replace('\u201D', '"').replace(Regex("""[\s\u00A0]+"""), " ").trim()
