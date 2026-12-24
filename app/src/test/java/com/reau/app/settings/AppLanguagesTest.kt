package com.reau.app.settings

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** A escolha de idioma: como uma etiqueta de idioma do Android vira uma das dez opcoes do app (Auto e os nove idiomas). */
class AppLanguagesTest {
    @Test
    fun `qualquer portugues e portugues, em qualquer caixa`() {
        for (tag in listOf("pt", "pt-BR", "pt-PT", "PT", "pt_BR", "Pt-br")) {
            assertEquals(tag, AppLanguage.PT, AppLanguages.fromTag(tag))
        }
    }

    @Test
    fun `qualquer ingles e ingles`() {
        for (tag in listOf("en", "en-US", "en-GB", "EN", "en_AU")) {
            assertEquals(tag, AppLanguage.EN, AppLanguages.fromTag(tag))
        }
    }

    @Test
    fun `qualquer espanhol e espanhol`() {
        for (tag in listOf("es", "es-CO", "es-ES", "es-419", "ES", "es_MX", "Es-ar")) {
            assertEquals(tag, AppLanguage.ES, AppLanguages.fromTag(tag))
        }
    }

    @Test
    fun `qualquer hindi e hindi`() {
        for (tag in listOf("hi", "hi-IN", "HI", "hi_IN", "Hi-in")) {
            assertEquals(tag, AppLanguage.HI, AppLanguages.fromTag(tag))
        }
    }

    @Test
    fun `qualquer italiano e italiano`() {
        for (tag in listOf("it", "it-IT", "IT", "it_IT", "It-ch")) {
            assertEquals(tag, AppLanguage.IT, AppLanguages.fromTag(tag))
        }
        // A tag whose first two letters are not "it" is not Italian, even with IT as its region.
        assertEquals(AppLanguage.AUTO, AppLanguages.fromTag("ja-IT"))
    }

    @Test
    fun `qualquer tailandes e tailandes`() {
        for (tag in listOf("th", "th-TH", "TH", "th_TH", "Th-th")) {
            assertEquals(tag, AppLanguage.TH, AppLanguages.fromTag(tag))
        }
        // A tag whose first two letters are not "th" is not Thai, even with TH as its region.
        assertEquals(AppLanguage.AUTO, AppLanguages.fromTag("ja-TH"))
    }

    @Test
    fun `qualquer alemao e alemao`() {
        for (tag in listOf("de", "de-DE", "de-AT", "de-CH", "DE", "de_DE", "De-at")) {
            assertEquals(tag, AppLanguage.DE, AppLanguages.fromTag(tag))
        }
        // A tag whose first two letters are not "de" is not German, even with DE as its region.
        assertEquals(AppLanguage.AUTO, AppLanguages.fromTag("ja-DE"))
    }

    @Test
    fun `qualquer frances e frances`() {
        for (tag in listOf("fr", "fr-FR", "fr-CA", "fr-BE", "fr-CH", "FR", "fr_FR", "Fr-ca")) {
            assertEquals(tag, AppLanguage.FR, AppLanguages.fromTag(tag))
        }
        // A tag whose first two letters are not "fr" is not French, even with FR as its region.
        assertEquals(AppLanguage.AUTO, AppLanguages.fromTag("ja-FR"))
    }

    @Test
    fun `qualquer indonesio e indonesio, tanto id como o in antigo que o Locale do Android ainda devolve`() {
        for (tag in listOf("id", "id-ID", "ID", "id_ID", "Id-id", "in", "in-ID", "IN", "in_ID")) {
            assertEquals(tag, AppLanguage.ID, AppLanguages.fromTag(tag))
        }
        // Only the language part counts: a tag that merely begins with the letters of the old code is not Indonesian, and "ID" or "IN" as a region does not make one.
        for (tag in listOf("ja-ID", "ja-IN", "hi-IN", "en-IN", "ind", "idx", "inh", "ing")) {
            assertEquals(tag, if (tag == "hi-IN") AppLanguage.HI else if (tag == "en-IN") AppLanguage.EN else AppLanguage.AUTO, AppLanguages.fromTag(tag))
        }
    }

    @Test
    fun `o codigo do idioma e comparado inteiro, e outro idioma que so comeca pelas mesmas letras fica com o do telefone`() {
        // Konkani, Kosraean, Central Yupik, Middle English, Hiligaynon, Interlingua, Northern Frisian, Slave and codes that are no language: none is a language of the app.
        for (tag in listOf("kok", "kok-IN", "kos", "esu", "esu_US", "pto", "ptx", "enm", "hil", "ina", "itx", "thx", "frr", "den", "KOK", "Esu-us")) {
            assertEquals(tag, AppLanguage.AUTO, AppLanguages.fromTag(tag))
        }
        // The code alone decides, whatever comes after its first hyphen or underscore, in any case.
        val whole = mapOf(
            "pt" to AppLanguage.PT, "pt-BR" to AppLanguage.PT, "pt_BR" to AppLanguage.PT, "PT" to AppLanguage.PT, "en-US" to AppLanguage.EN, "es-419" to AppLanguage.ES,
            "es_MX" to AppLanguage.ES, "hi-IN" to AppLanguage.HI, "it_CH" to AppLanguage.IT, "th-TH" to AppLanguage.TH, "DE-at" to AppLanguage.DE, "fr_CA" to AppLanguage.FR,
            "id" to AppLanguage.ID, "in" to AppLanguage.ID, "IN_id" to AppLanguage.ID, "ko-KR" to AppLanguage.KO, "KO_kr" to AppLanguage.KO, "zh-Hant-TW" to AppLanguage.AUTO,
            "pt-Latn-BR" to AppLanguage.PT, "-pt" to AppLanguage.AUTO, "_ko" to AppLanguage.AUTO,
        )
        for ((tag, language) in whole) assertEquals(tag, language, AppLanguages.fromTag(tag))
    }

    @Test
    fun `qualquer coreano e coreano`() {
        for (tag in listOf("ko", "ko-KR", "ko-KP", "KO", "ko_KR", "Ko-kr")) {
            assertEquals(tag, AppLanguage.KO, AppLanguages.fromTag(tag))
        }
        // A tag whose first two letters are not "ko" is not Korean, even with KR as its region.
        assertEquals(AppLanguage.AUTO, AppLanguages.fromTag("ja-KR"))
        assertEquals(AppLanguage.EN, AppLanguages.fromTag("en-KR"))
    }

    @Test
    fun `o app tem Auto e dez idiomas, na ordem da lista, e o coreano e o ultimo`() {
        assertEquals(listOf("", "pt-BR", "en", "es", "it", "de", "fr", "hi", "th", "id", "ko"), AppLanguage.entries.map { it.tag })
        assertEquals(AppLanguage.KO, AppLanguage.entries.last())
    }

    @Test
    fun `sem etiqueta, ou com um idioma que o app nao tem, vale o do telefone`() {
        for (tag in listOf(null, "", "  ", "\t", "ja", "ja-JP", "zh-Hans", "vi-VN", "xx")) {
            assertEquals("'$tag'", AppLanguage.AUTO, AppLanguages.fromTag(tag))
        }
    }

    @Test
    fun `as etiquetas de cada idioma voltam ao mesmo idioma`() {
        for (language in AppLanguage.entries) {
            assertEquals(language, AppLanguages.fromTag(language.tag))
        }
    }

    @Test
    fun `as etiquetas gravadas sao as que o Android entende`() {
        assertEquals("", AppLanguage.AUTO.tag)
        assertEquals("pt-BR", AppLanguage.PT.tag)
        assertEquals("en", AppLanguage.EN.tag)
        assertEquals("es", AppLanguage.ES.tag)
        assertEquals("hi", AppLanguage.HI.tag)
        assertEquals("it", AppLanguage.IT.tag)
        assertEquals("th", AppLanguage.TH.tag)
        assertEquals("de", AppLanguage.DE.tag)
        assertEquals("fr", AppLanguage.FR.tag)
        // BCP 47 says "id", which is what the app and LocaleManager use (toLanguageTag answers "id" for the system's Locale "in"); the resource folder and the locale list say the old "in" (see the test of the folders below).
        assertEquals("id", AppLanguage.ID.tag)
        assertEquals("ko", AppLanguage.KO.tag)
    }

    @Test
    fun `o Android conhece os dez idiomas do app pela lista de locais, e o seletor tem o nome de cada um`() {
        val locales = Regex("""<locale android:name="([^"]+)" />""").findAll(File("src/main/res/xml/locales_config.xml").readText()).map { it.groupValues[1] }.toList()
        assertEquals(listOf("en", "pt-BR", "es", "it", "de", "fr", "hi", "th", "in", "ko"), locales)
        // The indonesian is "in" there, as in its resource folder: lint (UnusedTranslation) compares the two as written, and the system reads both "in" and "id" as the same Locale.
        assertEquals("a lista de locais tem os idiomas do app, sem o Auto", AppLanguage.entries.filter { it != AppLanguage.AUTO }.map { if (it == AppLanguage.ID) "in" else it.tag }.toSet(), locales.toSet())
        val names = File("src/main/res/values/strings_language.xml").readText()
        for (language in AppLanguage.entries.filter { it != AppLanguage.AUTO }) {
            assertTrue(language.name, Regex("""<string name="language_${language.name.lowercase()}" translatable="false">[^<]+</string>""").containsMatchIn(names))
        }
        assertTrue("o nome do hindi no seletor, na propria escrita", names.contains(">\u0939\u093F\u0928\u094D\u0926\u0940</string>"))
        assertTrue("o nome do italiano no seletor, na propria escrita", names.contains(">Italiano</string>"))
        assertTrue("o nome do tailandes no seletor, na propria escrita", names.contains(">\u0E44\u0E17\u0E22</string>"))
        assertTrue("o nome do alemao no seletor, na propria escrita", names.contains(">Deutsch</string>"))
        assertTrue("o nome do frances no seletor, na propria escrita", names.contains(">Fran\u00E7ais</string>"))
        assertTrue("o nome do indonesio no seletor, na propria escrita", names.contains(">Bahasa Indonesia</string>"))
        assertTrue("o nome do coreano no seletor, na propria escrita", names.contains(">\uD55C\uAD6D\uC5B4</string>"))
        val enum = File("src/main/java/com/reau/app/settings/AppLanguage.kt").readText()
        for (language in AppLanguage.entries.filter { it != AppLanguage.AUTO }) {
            assertTrue(language.name, """${language.name}("${language.tag}", R.string.language_${language.name.lowercase()})""" in enum)
        }
        assertTrue("o do celular tem o nome na lingua do app", """AUTO("", R.string.language_auto)""" in enum)
        val screen = File("src/main/java/com/reau/app/ui/SettingsScreen.kt").readText()
        assertTrue("a lista do seletor oferece todos os idiomas, um de cada", "val all = AppLanguage.entries\n" in screen)
    }

    @Test
    fun `a pasta de recursos do indonesio e a antiga in, a unica que o Android resolve em qualquer versao, e a etiqueta e id`() {
        // Android's Locale (and so the system's resource lookup) answers "in" for Indonesian, so the folder is values-in, and the locale list says "in" too (lint holds the two to the same word); the app's own tag is the BCP 47 "id".
        val res = File("src/main/res")
        assertTrue("the locale list names the folder's code", """<locale android:name="in" />""" in File(res, "xml/locales_config.xml").readText())
        assertTrue(File(res, "values-in/strings.xml").isFile)
        assertTrue("no second folder for the same language", !File(res, "values-id").exists())
        assertTrue(File("src/debug/res/values-in/strings.xml").isFile)
        assertEquals(listOf("de", "fr", "in", "ko"), listOf("de", "fr", "in", "ko").filter { File(res, "values-$it").isDirectory })
        assertTrue("Korean has its folder in the debug build too", File("src/debug/res/values-ko/strings.xml").isFile && File("src/debug/res/values-ko/pod_lab.xml").isFile)
        assertTrue("the locale list names Korean", """<locale android:name="ko" />""" in File(res, "xml/locales_config.xml").readText())
        val enum = File("src/main/java/com/reau/app/settings/AppLanguage.kt").readText()
        assertTrue("""ID("id", R.string.language_id)""" in enum)
        assertTrue("the old code is read too", """"id", "in" -> AppLanguage.ID""" in enum)
    }
}
