package com.reau.app.ui

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Every setting that is "experimental" or "de teste" has its letters in red, to say it is not yet the app's standard
 * and may be removed. A row is marked by what its own title and line say, so a new experiment is red by writing
 * "Experimental" or "(teste)" in its text, and nothing has to be remembered elsewhere.
 */
class ExperimentalMarkTest {
    private val strings = File("src/main/res/values-pt/strings.xml").readText()

    private fun text(name: String): String =
        Regex("""<string name="$name">(.*?)</string>""").find(strings)?.groupValues?.get(1) ?: error("sem o texto $name")

    @Test
    fun `a row that says experimental or test is marked`() {
        assertTrue(ExperimentalMark.marks("Capa do álbum", "Experimental: a imagem no cartão de música"))
        assertTrue(ExperimentalMark.marks("Protocolo 1.7 do Android Auto (teste)", null))
        assertTrue(ExperimentalMark.marks("SPS de baixa latência (teste)", ""))
        assertTrue("any case", ExperimentalMark.marks("EXPERIMENTAL", null))
        assertTrue("in the title, in brackets", ExperimentalMark.marks("Retomar sozinho (experimental)", null))
        assertTrue("Italian, in brackets", ExperimentalMark.marks("Riprendi da solo (sperimentale)", null))
        assertFalse("Italian, a longer word is not the mark", ExperimentalMark.marks("Registro diagnostico", "Esperimenti e prove"))
    }

    @Test
    fun `the app's own rows are not marked, not even by words that only look alike`() {
        assertFalse(ExperimentalMark.marks("Registro de diagnóstico", "Gravando no celular"))
        assertFalse(ExperimentalMark.marks("Gravar o vídeo enviado ao painel", "Para depuração"))
        assertFalse("plural, a section's line, not a setting that is a test", ExperimentalMark.marks("Depuração", "Testes, registros e gravações"))
        assertFalse(ExperimentalMark.marks("Ligar o servidor de rede", null))
        assertFalse(ExperimentalMark.marks(null, null))
    }

    @Test
    fun `the Hindi word for experimental marks a row, where a plain word boundary would miss it`() {
        // 26/11/2026: "प्रायोगिक" ends in a letter that takes vowel signs, which a \b does not treat as part of the word.
        assertTrue(ExperimentalMark.marks("डैश को जाने वाले पैकेट के बीच अंतर रखें (प्रायोगिक)", null))
        assertTrue(ExperimentalMark.marks(null, "प्रायोगिक: एक परीक्षण"))
        assertTrue(ExperimentalMark.marks("(प्रायोगिक)"))
        assertFalse("a longer word that only contains it", ExperimentalMark.marks("अप्रायोगिक", "प्रायोगिकता"))
        assertFalse("a Latin letter stuck to it", ExperimentalMark.marks("xप्रायोगिक"))
        assertFalse("the plural of the Portuguese word is still not marked", ExperimentalMark.marks("Testes", "experimentais"))
    }

    @Test
    fun `the Thai word for experimental marks a row when it stands alone, as the titles write it, and not inside a longer run of letters`() {
        assertTrue(ExperimentalMark.marks("เริ่มต่อเอง (ทดลอง)", null))
        assertTrue(ExperimentalMark.marks(null, "ทดลอง: เป็นการทดสอบ"))
        assertTrue(ExperimentalMark.marks("(ทดลอง)"))
        assertFalse("a longer word that only contains it", ExperimentalMark.marks("การทดลองใช้", "ทดลองใช้"))
        assertFalse("the Thai word for test is not the mark", ExperimentalMark.marks("ทดสอบการเตือน", "ทดสอบ"))
    }

    @Test
    fun `the Korean word for experimental marks a row when it stands alone, as the titles write it, and not with a particle or a suffix after it`() {
        assertTrue(ExperimentalMark.marks("자동 재개 (실험)", null))
        assertTrue(ExperimentalMark.marks(null, "실험: 테스트입니다"))
        assertTrue(ExperimentalMark.marks("(실험)"))
        assertFalse("a longer word that only contains it", ExperimentalMark.marks("Pod 실험실 화면 열기", "실험적인 기능"))
        assertFalse("the Korean word for test is not the mark", ExperimentalMark.marks("경고 테스트", "테스트"))
        val korean = File("src/main/res/values-ko/strings.xml").readText()
        for (name in listOf("resume_after_kill_title", "quiet_reaction_title", "key_insist_title", "several_bikes_title")) {
            val title = Regex("""<string name="$name">(.*?)</string>""").find(korean)!!.groupValues[1]
            assertTrue("$name: $title", title.endsWith("(실험)") && ExperimentalMark.marks(title))
        }
    }

    private fun redNames(folder: String): Set<String> {
        val xml = File("src/main/res/$folder/strings.xml").readText()
        return Regex("""<string name="([a-z_0-9]+)">(.*?)</string>""", RegexOption.DOT_MATCHES_ALL).findAll(xml)
            .filter { it.groupValues[1].endsWith("_sub") || it.groupValues[1].endsWith("_title") }
            .filter { ExperimentalMark.marks(it.groupValues[2]) }
            .map { it.groupValues[1] }.toSet()
    }

    @Test
    fun `exactly the rows the app calls experimental are red today, in the four languages`() {
        // 26/11/2026 (the owner's request): what 0.4.0 added and the bike has not yet proved is red and says "(experimental)" in its title:
        // "Retomar se o sistema fechar o REau" and "Espaçar os pacotes para o painel"; and, from the same day, "Codificador de vídeo" (the test of the encoder, the owner's decision).
        // 03/12/2026 (the owner): "Codificador de vídeo" is no longer experimental, with the lock mode in "Compatibilidade do celular", in every build; "Retomar sozinho" is the only
        // experimental row left, in the section "Experimental" of the debug build (the button "Recuperar imagem do painel (experimental)" is red too, but it is an action of the main screen, not a row).
        // 0.4.1 (28/11/2026) brings "Mandar ao painel só o que mudou", red the same way. The keyframe's cap and the lighter profile B were red too until 01/12/2026,
        // when they became the app's fixed behaviour and lost their rows.
        // The pilots' "Modo de bloqueio do REau (teste)" is red in Portuguese only, as it was in the 0.3.100: "test" and "prueba" do not mark a row (the FPS test card would be red).
        // The other rows are plain ("Anunciar como moto" and the ring included).
        // 04/12/2026 (the owner): "Reação ao painel mudo" joins it, in the same section, to compare the new reaction to a quiet dash with the old one on the rides.
        // 06/12/2026 (the owner): "Vídeo mais forte" (R86) joins them, off by default, to compare the drops of 512/256 kbps with the usual 400/200 on the rides.
        // 09/12/2026 and 10/12/2026: "Entrada rápida no modo mapa" and "Aparecer como o emulador do Google" joined them; on 16/12/2026 the owner made both native (and "Anunciar como moto" with them), so they left the section.
        // 25/12/2026 (the owner): 512/256 kbps became the app's own, on by default, and "Vídeo mais forte" keeps its row with no mark.
        // 11/12/2026 (the owner): "Conter quadros grandes" joins them, on by default, to see whether the big frames of the openings and the returns stop stalling the dash's network.
        // 26/12/2026 (the owner): "Conter quadros grandes" leaves too, its containment native.
        // 15/12/2026 (the owner): "Reagir à saída de vídeo parada" joins them, on by default in the test build, to see whether ending the session frees the video after the hole of 14/12.
        // 26/12/2026 (the owner): "Reagir à saída de vídeo parada" leaves, with the reaction it turned on.
        // 11/12/2026 (the owner): "Tripper Pod em vez do painel" joined them for a day; the same day it became the choice of the panel's type (PanelChoice), above this section, and left it.
        val experimental = setOf(
            "resume_after_kill_title", "quiet_reaction_title", "key_insist_title",
            // 01/01/2027: one pairing for each motorcycle, off as it comes, until the owner approves it.
            "several_bikes_title",
            // 25/12/2026 (the owner): the trials of the dash join them, one row each, all off as they come. 29/12/2026: "Mostrar cada imagem antes" became the standard and left.
            "trial_video_numbers_title", "trial_closing_picture_title", "trial_direct_commands_title",
            "trial_second_keyframe_title", "trial_signal_steps_title", "trial_route_place_title", "trial_aa_high_res_title", "trial_test_dash_title",
            "trial_no_time_title",
        )
        for (folder in listOf("values", "values-es", "values-hi", "values-it", "values-th", "values-de", "values-fr", "values-in", "values-ko")) assertEquals(folder, experimental, redNames(folder))
        // 0.4.1: "Modo de bloqueio do REau" is an official feature, with no "(teste)" in its name: not red in any language.
        assertEquals(experimental, redNames("values-pt"))
        for (name in experimental) assertTrue(name, text(name).endsWith("(experimental)"))
        // A row becomes red again only by saying so in its own text (a new experiment); the ring's line does not.
        assertFalse(ExperimentalMark.marks(text("ring_title"), text("ring_sub")))
        assertFalse("the real route has no row any more", strings.contains("name=\"route_extras_sub\""))
    }

    @Test
    fun `the Hindi titles of the experimental rows say prayogik, so they are red as the others`() {
        val hindi = File("src/main/res/values-hi/strings.xml").readText()
        for (name in listOf("resume_after_kill_title", "quiet_reaction_title", "key_insist_title", "several_bikes_title")) {
            val title = Regex("""<string name="$name">(.*?)</string>""").find(hindi)!!.groupValues[1]
            assertTrue("$name: $title", title.endsWith("(प्रायोगिक)"))
            assertTrue(name, ExperimentalMark.marks(title))
        }
    }

    @Test
    fun `the long texts of the experimental rows say it is a test that may go in a later version, and stay within the rule of the (i)`() {
        // 26/11/2026: the (i) of each experimental row tells the rider what "experimental" means; the length is InfoTextsTest's rule (3 sentences, 100 words).
        val said = mapOf(
            "values" to "is a test and may be removed in a later version", "values-pt" to "é um teste e pode sair numa próxima versão",
            "values-es" to "es una prueba y puede (salir|desaparecer) en una próxima versión", "values-hi" to "यह एक परीक्षण है और अगले वर्शन में हट सकता है",
            "values-it" to "è una prova e può essere tolta in una versione successiva",
            "values-th" to "เป็นการทดสอบและอาจถูกนำออกในเวอร์ชันถัดไป",
            "values-de" to "ist ein Test und kann in einer späteren Version entfernt werden",
            "values-fr" to "est un test qui peut être retiré dans une version ultérieure",
            "values-in" to "uji coba dan dapat dihapus di versi berikutnya",
            "values-ko" to "테스트이며 이후 버전에서 없어질 수 있습니다",
        )
        for ((folder, phrase) in said) {
            val xml = File("src/main/res/$folder/strings.xml").readText()
            for (name in listOf("resume_after_kill", "quiet_reaction", "key_insist", "several_bikes")) {
                val long = Regex("""<string name="$name">(.*?)</string>""").find(xml)!!.groupValues[1]
                assertTrue("$folder/$name: $long", Regex(phrase).containsMatchIn(long))
            }
        }
    }

    @Test
    fun `there is no legend on the settings, the red letters stand for themselves`() {
        // The red line at the top explaining the red toggles is gone.
        assertFalse(strings.contains("name=\"experimental_legend\""))
    }

    @Test
    fun `the debug section is called Depuração, and the group Avançado (18-12-2026) is another one, with no red letters`() {
        assertEquals("Depuração", text("debug_title"))
        assertFalse(ExperimentalMark.marks(text("debug_title"), text("debug_sub")))
        assertEquals("Avançado", text("group_advanced"))
        assertFalse(ExperimentalMark.marks(text("group_advanced"), text("advanced_sub")))
        assertFalse("the debug section never takes the group's name", text("debug_title").contains("Avançado", ignoreCase = true) || text("debug_sub").contains("Avançado", ignoreCase = true))
    }
}
