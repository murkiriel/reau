package com.reau.app

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The settings group of the dash is called, in the site's FAQ and privacy pages, what the app calls it (`group_on_dash`; 17/12/2026 it became "No Dash", "On the Dash", "En el Dash", "Dash पर" and
 * "บน Dash", the name of the home screen's side). In each of the ten languages the FAQ names the group nine times ("Ajustes → No Dash", "Ajustes, No Dash, ...") and the privacy page once, always with
 * the app's own value, and none of the old names follows the word for the settings.
 */
class SiteGroupNameTest {
    private val root = listOf(File(".."), File(".")).first { File(it, "gradle/wrapper").isDirectory }
    private val settingsWord = mapOf(
        "pt" to "Ajustes", "en" to "Settings", "es" to "Ajustes", "hi" to "सेटिंग्स", "th" to "การตั้งค่า",
        "de" to "Einstellungen", "fr" to "Réglages", "id" to "Setelan", "it" to "Impostazioni", "ko" to "설정",
    )
    private val resources = mapOf(
        "pt" to "values-pt", "en" to "values", "es" to "values-es", "hi" to "values-hi", "th" to "values-th",
        "de" to "values-de", "fr" to "values-fr", "id" to "values-in", "it" to "values-it", "ko" to "values-ko",
    )
    private val oldNames = mapOf(
        "pt" to "No painel", "en" to "On the dash", "es" to "En el tablero", "hi" to "डैश पर", "th" to "บนหน้าปัด",
    )

    private fun groupName(lang: String): String {
        val xml = File("src/main/res/${resources.getValue(lang)}/strings.xml").readText()
        return Regex("name=\"group_on_dash\">([^<]*)").find(xml)!!.groupValues[1].replace("\\'", "'")
    }

    private fun mentions(lang: String, page: String, name: String): Int {
        val text = File(root, "docs/$lang/$page.html").readText()
        val word = Regex.escape(settingsWord.getValue(lang))
        return Regex("$word(?: → |, | में, | )${Regex.escape(name)}").findAll(text).count()
    }

    @Test
    fun `every language's FAQ and privacy page name the dash group as the app does`() {
        for (lang in settingsWord.keys) {
            val name = groupName(lang)
            assertEquals("$lang faq", 9, mentions(lang, "faq", name))
            assertEquals("$lang privacy", 1, mentions(lang, "privacy", name))
        }
    }

    @Test
    fun `the old names of the group are gone from the site, after the word for the settings`() {
        for ((lang, old) in oldNames) {
            for (page in listOf("faq", "privacy")) {
                assertEquals("$lang $page still says the old name of the group", 0, mentions(lang, page, old))
            }
        }
    }

    @Test
    fun `the five languages that changed say the side's own name`() {
        assertEquals("No Dash", groupName("pt"))
        assertEquals("On the Dash", groupName("en"))
        assertEquals("En el Dash", groupName("es"))
        assertEquals("Dash पर", groupName("hi"))
        assertEquals("บน Dash", groupName("th"))
        for (lang in listOf("pt", "en", "es", "hi", "th")) assertTrue(lang, "Dash" in groupName(lang))
    }

    @Test
    fun `the Portuguese pages call the permission what Android shows`() {
        for (page in listOf("faq", "privacy")) {
            val text = File(root, "docs/pt/$page.html").readText()
            assertFalse("$page still says Dispositivos próximos", "Dispositivos próximos" in text)
        }
        assertEquals(3, Regex("Dispositivos por perto").findAll(File(root, "docs/pt/faq.html").readText()).count())
        assertEquals(1, Regex("Dispositivos por perto").findAll(File(root, "docs/pt/privacy.html").readText()).count())
    }
}
