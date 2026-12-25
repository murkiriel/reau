package com.reau.app.dash

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The app in Hindi (25/11/2026): the fixed words REau writes in the dash's own text fields (the title of the gold band, the call card's name, the
 * info ring's pages in words) go in English, because nobody knows yet whether the dash has a Devanagari font; what REau draws on the video (the ring,
 * the joystick's legend, the volume and call cards, the badges) keeps the app's language, as Android renders that. Read from the code: which text goes
 * by which door is what these tests hold.
 */
class ProtocolTextTest {
    private val root = File("src/main/java/com/reau/app")
    private fun code(path: String) = File(root, path).readLines().filterNot { it.trimStart().startsWith("*") || it.trimStart().startsWith("/*") || it.trimStart().startsWith("//") }.joinToString("\n")

    @Test
    fun `with the app in Hindi the fixed words of the dash's text fields are English, in any other language they are the app's`() {
        for (tag in listOf("hi", "hi-IN", "HI", "hi_IN", "Hi-in")) assertTrue(tag, ProtocolText.inEnglish(tag))
        // Thai script is no Latin-1 either, and the dash very probably has no font for it: Thai goes in English like Hindi.
        for (tag in listOf("th", "th-TH", "TH", "th_TH")) assertTrue(tag, ProtocolText.inEnglish(tag))
        // Hangul is no Latin-1 either: Korean goes in English like Hindi and Thai.
        for (tag in listOf("ko", "ko-KR", "KO", "ko_KR")) assertTrue(tag, ProtocolText.inEnglish(tag))
        for (tag in listOf("en", "pt-BR", "pt", "es", "es-419", "fr", "")) assertFalse(tag, ProtocolText.inEnglish(tag))
        assertEquals("only Hindi, Thai and Korean, until the owner tests the font", setOf("hi", "th", "ko"), ProtocolText.ENGLISH_FOR)
        // Italian goes in Italian: its accented letters (à è é ì ò ù) are all Latin-1, which the dash reads, as the Portuguese and the Spanish ones.
        for (tag in listOf("it", "it-IT", "IT", "it_CH")) assertFalse(tag, ProtocolText.inEnglish(tag))
        // German, French and Indonesian go in their own words too: their letters (the umlauts and the sharp s, the accents and the cedilla, the plain Latin of Indonesian) are Latin-1.
        for (tag in listOf("de", "de-AT", "DE", "de_CH", "fr", "fr-CA", "FR", "fr_BE", "id", "id-ID", "in", "in_ID")) assertFalse(tag, ProtocolText.inEnglish(tag))
    }

    @Test
    fun `what goes in a text field of the dash is read with the English words`() {
        val sides = code("service/LiveSides.kt")
        // The title of the gold band: the tap's name and the volume level, and the caller's card (the name when there is none).
        assertTrue(sides, "ActionEchoText.text(ProtocolText.context(words), label)" in sides)
        assertTrue(sides, "{ ActionEchoText.volume(ProtocolText.context(words), change) }" in sides)
        assertTrue(sides, "session.showCallerCard(caller, ProtocolText.context(context).getString(R.string.caller_private))" in sides)
        // The title's pages of the info ring.
        val feed = code("service/InfoRingFeed.kt")
        assertTrue(feed, "val fieldWords = ProtocolText.context(context)" in feed)
        assertTrue(feed, "val title = titleWords(fieldWords)" in feed)
        assertTrue(feed, "words = words(fieldWords)," in feed)
    }

    @Test
    fun `what is drawn on the video keeps the app's language`() {
        val sides = code("service/LiveSides.kt")
        assertTrue(sides, "ActionLegend.card(map.legend(mode)) { com.reau.app.dash.ActionEchoText.text(words, it) }" in sides)
        assertTrue(sides, "ActionEchoText.volumeCard(textContext, step.card)" in sides)
        assertTrue(sides, "ActionEchoText.callWords(textContext)" in sides)
        assertTrue(sides, "callCard.heard(caller, context.getString(R.string.caller_private))" in sides)
        val feed = code("service/InfoRingFeed.kt")
        assertEquals("the ring's frame reads the words of the app's context, once", 1, Regex("""words = words\(context\),""").findAll(feed).count())
        // The compositor and the painters take no ProtocolText: only the places above do.
        val users = File(root, "").walkTopDown().filter { it.isFile && it.extension == "kt" && "ProtocolText" in it.readText() }.map { it.name }.sorted().toList()
        assertEquals(users.toString(), listOf("InfoRingFeed.kt", "LiveSides.kt", "ProtocolText.kt"), users)
    }

    @Test
    fun `the Hindi and Thai texts that go in a field exist anyway, so that taking the language out of the set is the only change`() {
        for (folder in listOf("values-hi", "values-th", "values-ko")) for (name in listOf("caller_private", "volume_echo_level", "volume_echo_call", "title_rain_now", "title_battery", "echo_confirm")) {
            assertTrue("$folder $name", Regex("""name="$name"""").containsMatchIn(File("src/main/res").walkTopDown().filter { folder in it.path && it.extension == "xml" }.joinToString("") { it.readText() }))
        }
    }

    @Test
    fun `the Italian, German, French and Indonesian words that go in a field of the dash are all letters the dash reads, so they can go in their own language`() {
        for (folder in listOf("values-it", "values-de", "values-fr", "values-in")) {
            val xml = File("src/main/res").walkTopDown().filter { "/$folder/" in it.path && it.extension == "xml" && "debug" !in it.path }.joinToString("") { it.readText() }
            // "ring_title" and "ring_sub" are the titles of the maneuver ring's setting, drawn by Android on the phone's screen: they never go to the dash, so they are not field
            // words and are left out (French writes "manœuvre" with the ligature, which is not Latin-1). The other "ring_*" ones are the words of the info ring's title.
            val names = listOf("caller_private", "echo_confirm") + Regex("""name="((?:echo|title|ring)_\w+|volume_echo_\w+)"""").findAll(xml).map { it.groupValues[1] }.filter { it != "ring_title" && it != "ring_sub" }.toList()
            assertTrue("$folder: the field words are found: ${names.size}", names.size > 40)
            for (name in names.distinct()) {
                val text = Regex("""<string name="$name">(.*?)</string>""").find(xml)?.groupValues?.get(1)?.replace("\\'", "'") ?: continue
                val shown = text.replace(Regex("%\\d?\\$?[sd]"), "1").replace("%%", "%")
                assertEquals("$folder $name: the dash would change a letter of '$shown'", shown, com.reau.app.dash.protocol.DashCommands.legible(shown))
            }
        }
    }
}
