package com.reau.app.ui

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Sentences of the app and of the site, in the ten languages, that say what the code does: each test reads the code it is about and the sentence in every
 * language, so that neither goes on without the other (full review of 23/12/2026: a few sentences had outlived what they described).
 */
class TextsFollowTheCodeTest {
    private val main = File("src/main/java/com/reau/app")
    private val docs = File("../docs")

    /** The site's language to the folder of the app's texts. */
    private val folders = mapOf(
        "pt" to "values-pt", "en" to "values", "es" to "values-es", "it" to "values-it", "de" to "values-de",
        "fr" to "values-fr", "hi" to "values-hi", "th" to "values-th", "id" to "values-in", "ko" to "values-ko",
    )

    private fun string(language: String, name: String): String =
        Regex("""<string name="$name"[^>]*>(.*?)</string>""").find(File("src/main/res/${folders.getValue(language)}/strings.xml").readText())?.groupValues?.get(1)
            ?: error("$language: no text $name")

    /** The answer of the FAQ's question [id] (`s11-q7`), its title included. */
    private fun answer(language: String, id: String): String =
        File(docs, "$language/faq.html").readText().substringAfter("id=\"$id\">", "").substringBefore("</article>").also { assertTrue("$language: no question $id", it.isNotEmpty()) }

    /**
     * The location permission finds the dash's Wi-Fi and, with "Usar a localização" on, as it comes, gives the rounded position for the sun and the weather, which goes to the
     * weather service ([com.reau.app.settings.LocationUse]): where the permission is asked for, and in the site's summary, nothing says that it is for the Wi-Fi alone.
     */
    @Test
    fun `where the location is asked for, no text says that it is only for the Wi-Fi, and the switch that reads the position is named`() {
        assertTrue("the switch is on as it comes", com.reau.app.settings.REauSettings().useLocation)
        val only = mapOf(
            "pt" to "só ", "en" to "only", "es" to "solo ", "it" to "solo ", "de" to "nur ", "fr" to "seulement|que pour", "hi" to "सिर्फ़", "th" to "เฉพาะ|เท่านั้น|เพียงเพื่อ", "id" to "hanya", "ko" to "데만",
        )
        for (language in folders.keys) {
            val alone = Regex(only.getValue(language))
            val switch = string(language, "use_location_title")
            val button = string(language, "action_allow_wifi_list")
            assertFalse("$language, the button: $button", alone.containsMatchIn(button))
            val help = string(language, "find_dash_help")
            assertTrue("$language, over the button: $help", "\\\"$switch\\\"" in help && "11" in help)
            assertFalse("$language, over the button: $help", alone.containsMatchIn(help.substringBefore(switch)))
            val step = Regex("<li>(.*?)</li>", RegexOption.DOT_MATCHES_ALL).findAll(File(docs, "$language/install.html").readText().substringAfter("id=\"resumo\"")).elementAt(1).value
            assertTrue("$language, the site's summary: $step", switch in step)
            assertFalse("$language, the site's summary: $step", alone.containsMatchIn(step))
        }
    }

    /** The turn off by itself of the Pod mode ([com.reau.app.service.PodAway]): never with the Pod connected, and not before an hour for one that goes away with no route. */
    @Test
    fun `the time without the Pod says that a connected one stops nothing and how long one with no route is waited for`() {
        val hour = Regex("(?<!\\d)${com.reau.app.service.PodAway.ON_CLOCK_STOP_MS / 60_000L}(?!\\d)")
        // As the notice of a Pod that is connected says it.
        val connected = mapOf(
            "pt" to "conectado", "en" to "connected", "es" to "conectado", "it" to "connesso", "de" to "verbunden", "fr" to "connecté", "hi" to "जुड़ा", "th" to "เชื่อมต่อ", "id" to "tersambung", "ko" to "연결",
        )
        for (language in folders.keys) {
            val info = string(language, "no_dash_stop_info_pod")
            for (text in listOf(string(language, "no_dash_stop_sub_pod"), info)) {
                assertTrue("$language: $text", hour.containsMatchIn(text))
                assertTrue("$language: $text", connected.getValue(language) in text)
            }
            assertTrue("$language: the choice that never stops, by its name", "\\\"${string(language, "no_dash_stop_never")}\\\"" in info)
        }
    }

    /** The dash is asked for its data once, in the burst that opens the connection: the question of every 15 minutes left the app in 0.4.1. */
    @Test
    fun `no text says that the dash is asked again every 15 minutes, for nothing in the app asks it again`() {
        // The request (0A 02) is written in one place only, the burst: a second one would be a second asking.
        val request = Regex("0a020008aa55|0x0A, *0x02", RegexOption.IGNORE_CASE)
        val asking = main.walkTopDown().filter { it.extension == "kt" }.flatMap { file -> request.findAll(file.readText()).map { file.name } }.toList()
        assertEquals("asked again somewhere: the texts below have to say when", listOf("DashCommands.kt"), asking)
        for (language in folders.keys) {
            assertFalse("$language, the app: ${string(language, "bike_last_read_info")}", "15" in string(language, "bike_last_read_info"))
            assertFalse("$language, the FAQ: ${answer(language, "s11-q7")}", "15" in answer(language, "s11-q7"))
        }
    }

    /**
     * The tag on the row is what says it: the FAQ's list names some of the settings that have it, not all, so what it says of "the rest" is of the rows without the tag. Two whole screens have no
     * tag and count at once all the same, and are named as the app names them: the wallpaper's (its loop looks at the gallery's changes) and the network server's ([com.reau.app.service.LiveTuning.Step.WEB]).
     */
    @Test
    fun `the FAQ gives the settings that take effect at once as examples, and only what has no tag waits for the next start`() {
        val example = mapOf(
            "pt" to "por exemplo", "en" to "for example", "es" to "por ejemplo", "it" to "per esempio", "de" to "zum Beispiel",
            "fr" to "par exemple", "hi" to "जैसे", "th" to "เช่น", "id" to "misalnya", "ko" to "예를 들면",
        )
        val rest = mapOf(
            "pt" to "O resto, sem o selo,", "en" to "The rest, without the tag,", "es" to "Lo demás, sin la etiqueta,", "it" to "Il resto, senza etichetta,",
            "de" to "Der Rest, ohne Markierung,", "fr" to "Le reste, sans étiquette,", "hi" to "बिना टैग वाला बाकी सब", "th" to "ที่เหลือซึ่งไม่มีป้าย",
            "id" to "Sisanya, yang tanpa label,", "ko" to "표시가 없는 나머지는",
        )
        for (language in folders.keys) {
            val text = answer(language, "s6-q6")
            assertTrue("$language, the list is of examples: $text", example.getValue(language) in text)
            assertTrue("$language, the rest is what has no tag: $text", rest.getValue(language) in text)
            for (screen in listOf("group_card", "server_screen_title")) {
                val name = string(language, screen).replace("\\'", "’")
                assertTrue("$language, what is changed on the screen $name does not wait: $text", name in text.substringBefore(rest.getValue(language)))
            }
        }
    }

    /** The low battery is said by voice only with the spoken alerts on, and they come off: the card of the news does not promise the voice to everyone. (Later news may say nothing of it.) */
    @Test
    fun `the news of the low battery at 15 percent names the spoken alerts, which come off`() {
        assertFalse("the spoken alerts come off", com.reau.app.settings.REauSettings().spokenAlerts)
        val alerts = mapOf(
            "pt" to "avisos falados", "en" to "spoken alerts", "es" to "avisos hablados", "it" to "avvisi vocali", "de" to "gesprochenen Warnungen",
            "fr" to "alertes vocales", "hi" to "बोलकर अलर्ट", "th" to "การเตือนด้วยเสียงพูด", "id" to "peringatan lisan", "ko" to "음성 경고",
        )
        for (language in folders.keys) {
            File("src/main/assets/novidades/$language.md").readLines().filter { Regex("""15[\s\u00a0]?%""").containsMatchIn(it) }
                .forEach { assertTrue("$language: $it", alerts.getValue(language) in it) }
        }
    }
}
