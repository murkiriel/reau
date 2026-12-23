package com.reau.app.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * "O REau e os seus dados" (short texts, and no "Limites" part): every part text stays short
 * enough to read at a glance, and the page keeps the parts the privacy answer needs. The texts are in strings.xml.
 */
class AboutDataTextTest {
    private val strings = File("src/main/res/values-pt/strings.xml").readText()

    private fun text(name: String): String =
        Regex("""<string name="$name">(.*?)</string>""").find(strings)?.groupValues?.get(1) ?: error("sem o texto $name")

    @Test
    fun `no part is longer than a short paragraph`() {
        for (part in listOf("what", "leaves", "pod", "abroad", "stays", "sensors", "kept", "control", "reach", "web")) {
            val body = text("about_data_$part")
            assertTrue("$part tem ${body.length} caracteres: $body", body.length <= 340)
        }
    }

    /**
     * The part that tells where the two services on the internet are (Open-Meteo in Europe, GitHub in the United States) is the same text for everyone, in the ten languages: it says where the
     * services are and nothing of the reader's own country (the owner's decision of 17/12/2026: the app is global). The privacy page of the site says the same places.
     */
    @Test
    fun `the part on the services on the internet names where they are, with no word on the reader's country, and the privacy page says the same`() {
        val folders = mapOf(
            "pt" to "values-pt", "en" to "values", "es" to "values-es", "it" to "values-it", "de" to "values-de", "fr" to "values-fr", "hi" to "values-hi", "th" to "values-th", "id" to "values-in", "ko" to "values-ko",
        )
        val title = mapOf(
            "pt" to "Serviços na internet", "en" to "Services on the internet", "es" to "Servicios en internet", "it" to "Servizi su internet", "de" to "Dienste im Internet",
            "fr" to "Services sur internet", "hi" to "इंटरनेट की सेवाएँ", "th" to "บริการบนอินเทอร์เน็ต", "id" to "Layanan di internet", "ko" to "인터넷 서비스",
        )
        val europe = mapOf("pt" to "Europa", "en" to "Europe", "es" to "Europa", "it" to "Europa", "de" to "Europa", "fr" to "Europe", "hi" to "यूरोप", "th" to "ยุโรป", "id" to "Eropa", "ko" to "유럽")
        val states = mapOf(
            "pt" to "Estados Unidos", "en" to "United States", "es" to "Estados Unidos", "it" to "Stati Uniti", "de" to "Vereinigten Staaten", "fr" to "États-Unis",
            "hi" to "अमेरिका", "th" to "สหรัฐอเมริกา", "id" to "Amerika Serikat", "ko" to "미국",
        )
        val country = Regex("Brasil|Brazil|Brésil|Brasile|Brasilien|ब्राज़ील|ब्राजील|บราซิล|your country|seu país|tu país|votre pays|tuo Paese|\\bdein(es|em)? Land(es)?\\b|negara Anda|आपके देश|ประเทศของคุณ|fora do país|en el extranjero|abroad|대한민국|우리나라|귀하의 국가|해외", RegexOption.IGNORE_CASE)
        val privacyPlaces = mapOf("pt" to "Europa", "en" to "Europe", "es" to "Europa", "it" to "Europa", "de" to "Europa", "fr" to "Europe", "hi" to "यूरोप", "th" to "ยุโรป", "id" to "Eropa", "ko" to "유럽")
        for ((language, folder) in folders) {
            val xml = File("src/main/res/$folder/strings.xml").readText()
            fun of(name: String) = Regex("""<string name="$name">(.*?)</string>""").find(xml)?.groupValues?.get(1) ?: error("$language: sem o texto $name")
            val abroad = of("about_data_abroad")
            assertTrue("$language: $abroad", "Open-Meteo" in abroad && "GitHub" in abroad && europe.getValue(language) in abroad && states.getValue(language) in abroad)
            assertTrue("$language: the title is the same in the app and here", of("about_data_abroad_title") == title.getValue(language))
            for (name in Regex("""<string name="(about_data_[a-z_]+)">""").findAll(xml).map { it.groupValues[1] }) {
                assertFalse("$language/$name names a country of the reader: ${of(name)}", country.containsMatchIn(of(name)))
            }
            val privacy = File("../docs/$language/privacy.html").readText()
            assertTrue(
                "$language/privacy.html: the same two places",
                "Open-Meteo" in privacy && "GitHub" in privacy && privacyPlaces.getValue(language) in privacy && states.getValue(language) in privacy,
            )
            assertFalse("$language/privacy.html names a country of the reader", country.containsMatchIn(privacy.replace(Regex("""<[^>]+>"""), " ")))
        }
    }

    /** What goes to the Tripper Pod and what is kept of it, in the ten languages, as the privacy page of the site says. */
    @Test
    fun `the page says what goes to the Pod over Bluetooth and that its address stays encrypted on the phone`() {
        for (folder in listOf("values", "values-pt", "values-es", "values-it", "values-de", "values-fr", "values-hi", "values-th", "values-in", "values-ko")) {
            val body = Regex("""<string name="about_data_pod">(.*?)</string>""").find(File("src/main/res/$folder/strings.xml").readText())?.groupValues?.get(1).orEmpty()
            assertTrue("$folder: what goes and what stays: $body", Regex("Bluetooth").findAll(body).count() == 2 && "Pod" in body)
        }
        val pod = text("about_data_pod")
        assertTrue(pod, listOf("manobras", "hora", "dia ou noite", "chamada tocando", "bateria fraca", "sem rede", "fica no celular, cifrado").all { it in pod })
        assertTrue("the part is on the page", File("src/main/java/com/reau/app/ui/AboutDataScreen.kt").readText().contains("R.string.panel_pod_name, R.string.about_data_pod),"))
    }

    @Test
    fun `the Limites part is gone`() {
        assertFalse(strings.contains("about_data_limits"))
        assertFalse(strings.contains(">Limites<"))
    }

    @Test
    fun `the page says what the web server sends, to whom, and that it is not encrypted`() {
        val web = text("about_data_web")
        assertTrue(web, web.contains("Ligar o servidor de rede") && web.contains("desligado de fábrica"))
        assertTrue(web, web.contains("PIN") && web.contains("mesma rede") && web.contains("sem criptografia"))
        assertTrue("the paragraph that says what leaves the phone points to the panel only, the web has its own part", !text("about_data_leaves").contains("Só para o painel"))
        assertTrue(text("about_data_web_title"), text("about_data_web_title").contains("navegador"))
        assertTrue(text("permissions_intro"), text("permissions_intro").contains("servidor de rede"))
    }

    @Test
    fun `the shorter texts keep what the privacy answer says`() {
        val leaves = text("about_data_leaves")
        // One short sentence (28/10/2026): the dash, with the switches that are on, and on the internet only the weather and the update check
        // (on a tap, and daily by itself since P32A); the details (Open-Meteo, 11 km, the Wi-Fi's password, GitHub) are in the privacy page of the site, which has them.
        assertTrue(leaves, leaves.contains("painel") && leaves.contains("clima") && leaves.contains("verificação de atualização") && leaves.contains("ao tocar ou diariamente"))
        assertTrue(text("about_data_stays"), text("about_data_stays").contains("registro de diagnóstico") && text("about_data_stays").contains("posição"))
        // 28/10/2026: the optional recordings, off in the app you ride with, are said to hold what the log does not.
        assertTrue(text("about_data_stays"), text("about_data_stays").contains("gravações opcionais") && text("about_data_stays").contains("desligadas"))
        val kept = text("about_data_kept")
        assertTrue(kept, kept.contains("senha") && kept.contains("Wi-Fi") && kept.contains("cifrados") && kept.contains("posição") && kept.contains("clima"))
        assertTrue(text("about_data_control"), text("about_data_control").contains("Depuração") && text("about_data_control").contains("apaga"))
    }
}
