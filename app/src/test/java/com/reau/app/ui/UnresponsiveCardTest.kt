package com.reau.app.ui

import com.reau.app.R
import com.reau.app.aa.AaLinkState
import com.reau.app.service.Headline
import com.reau.app.service.Phase
import com.reau.app.service.PodLink
import com.reau.app.service.Projection
import com.reau.app.service.ProjectionNotification
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The "Android Auto accepts the connection and does not answer" notice (the owner's field test of 12/12/2026: he had to restart Android Auto's head unit server by hand, from the ⋮ menu of its
 * settings): the card, the notification and the line under the headline teach that short step in the four languages, and the card has the button to Android Auto's settings, as the guided repair's
 * card and the server's have. The state is Android Auto's own, so the card is the same in the dash mode and the pod mode (what changes for the dash mode is the text, and the button).
 */
class UnresponsiveCardTest {
    private val res = File("src/main/res")
    private val folders = listOf("values", "values-pt", "values-es", "values-hi", "values-it", "values-th", "values-de", "values-fr", "values-in", "values-ko")
    private fun text(folder: String, name: String): String =
        Regex("""<string name="$name">(.*?)</string>""", RegexOption.DOT_MATCHES_ALL).find(File(res, "$folder/strings.xml").readText())?.groupValues?.get(1) ?: error("$folder $name")

    private val item = mapOf(
        "values" to listOf("Stop head unit server", "Start head unit server"),
        "values-pt" to listOf("Parar servidor da unid. princ.", "Iniciar servidor da unidade principal"),
        "values-es" to listOf("Parar servidor unidad principal", "Iniciar servidor de la unidad principal"),
        "values-hi" to listOf("मुख्य इकाई सर्वर बंद करें", "मुख्य इकाई सर्वर प्रारंभ करें"),
        "values-it" to listOf("Arresta server unità principale", "Avvia server unità principale"),
        "values-th" to listOf("หยุดเซิร์ฟเวอร์เครื่องเสียง", "เริ่มเซิร์ฟเวอร์เครื่องเสียง"),
        "values-de" to listOf("Server für Infotainmentsystem stoppen", "Server für Infotainmentsystem starten"),
        "values-fr" to listOf("Arrêter serveur unité principale", "Démarrer serveur unité princ."),
        "values-in" to listOf("Hentikan server head unit", "Mulai server head unit"),
        // Korean keeps Android Auto's English names, quoted, until its own names are read from Android Auto's package (19/12/2026).
        "values-ko" to listOf("Stop head unit server", "Start head unit server"),
    )

    @Test
    fun `both cards name the menu and the two items in this order, in the four languages, as the repair card does`() {
        for (key in listOf("aa_unresponsive_warning", "aa_unresponsive_warning_pod")) for (folder in folders) {
            val card = text(folder, key)
            assertTrue("$folder $key names the menu: $card", "⋮" in card)
            for (words in item.getValue(folder)) assertTrue("$folder: $words in $card", words in card)
            assertTrue(card, card.indexOf(item.getValue(folder)[0]) < card.indexOf(item.getValue(folder)[1]))
            val repair = text(folder, "aa_repair_warning")
            for (words in item.getValue(folder)) assertTrue("$folder: $words is in the repair card too", words in repair)
        }
        // The names as the rider saw them on the phone's screen, in Portuguese, quoted.
        for (key in listOf("aa_unresponsive_warning", "aa_unresponsive_warning_pod", "aa_repair_warning")) assertTrue(text("values-pt", key).contains("\\\"Parar servidor da unid. princ.\\\""))
        assertTrue(text("values-pt", "notif_text_aa_repair").contains("Parar servidor da unid. princ."))
        // Hindi, Thai, German, French and Indonesian say the names as Android Auto's own resources translate them (read from its 17.3 package), quoted.
        for (folder in listOf("values-hi", "values-th", "values-de", "values-fr", "values-in", "values-ko")) for (key in listOf("aa_unresponsive_warning", "aa_unresponsive_warning_pod", "aa_repair_warning")) {
            for (words in item.getValue(folder)) assertTrue("$folder $key quotes $words", text(folder, key).contains("\\\"$words\\\""))
        }
        for (folder in listOf("values-th", "values-de", "values-fr", "values-in", "values-ko")) {
            val start = item.getValue(folder)[1]
            val version = mapOf("values-th" to "เวอร์ชัน", "values-in" to "Versi").getOrDefault(folder, "Version")
            for (key in listOf("notif_text_server_off", "server_warning")) assertTrue("$folder $key", text(folder, key).contains("\\\"$start\\\""))
            assertTrue(folder, text(folder, "server_warning").contains("\\\"$version\\\""))
            // The steps of the first card are quoted with each language's own marks, the names are Android Auto's own.
            assertTrue(folder, listOf(version, start).all { name -> Regex("""[“„«][\s\u00a0]?${Regex.escape(name)}[\s\u00a0]?[”“»]""").containsMatchIn(text(folder, "first_steps_2")) })
        }
    }

    @Test
    fun `the dash mode's card says nothing of a button, and the pod mode's says to tap it`() {
        val panelWords = mapOf("values" to "button", "values-pt" to "botão", "values-es" to "botón", "values-hi" to "बटन", "values-it" to "pulsante", "values-th" to "ปุ่ม", "values-de" to "Button", "values-fr" to "bouton", "values-in" to "tombol", "values-ko" to "버튼")
        for (folder in folders) {
            assertFalse("$folder: the dash's card has no button to tap", panelWords.getValue(folder) in text(folder, "aa_unresponsive_warning"))
            assertTrue("$folder: the pod's card says to tap it", panelWords.getValue(folder) in text(folder, "aa_unresponsive_warning_pod"))
        }
        assertTrue(text("values-pt", "aa_unresponsive_warning").startsWith("O Android Auto aceita a conexão e não responde. Nas configurações do desenvolvedor do Android Auto, toque em ⋮"))
        assertTrue(text("values-pt", "aa_unresponsive_warning_pod").contains("Toque no botão e, nas configurações do desenvolvedor do Android Auto, toque em ⋮"))
        assertTrue(text("values", "aa_unresponsive_warning_pod").contains("Tap the button and, in Android Auto’s developer settings, tap ⋮"))
    }

    @Test
    fun `the notification and the line under the headline are the dash mode's own words, for both modes`() {
        assertEquals("Ele aceita e não responde: pare e inicie o servidor da unidade principal no menu ⋮ do Android Auto", text("values-pt", "notif_text_unresponsive"))
        assertEquals("Pare e inicie o servidor no menu ⋮; o REau tenta de novo sozinho", text("values-pt", "sub_unresponsive"))
        for (folder in folders) for (key in listOf("notif_text_unresponsive", "sub_unresponsive")) assertTrue("$folder $key", "⋮" in text(folder, key))
        assertEquals(R.string.notif_title_unresponsive to R.string.notif_text_unresponsive, ProjectionNotification.contentFor(Headline.ANDROID_AUTO_UNRESPONSIVE))
        val running = Projection(phase = Phase.RUNNING, androidAuto = AaLinkState.UNRESPONSIVE)
        assertEquals(R.string.sub_unresponsive, MainLook.sub(running))
        assertEquals(R.string.sub_unresponsive, MainLook.sub(running.copy(podMode = true, pod = PodLink.SCANNING)))
    }

    @Test
    fun `the warning is the same state in both modes, and only the pod mode's card is given the button`() {
        val running = Projection(phase = Phase.RUNNING, androidAuto = AaLinkState.UNRESPONSIVE)
        val fine = BatteryUi(saverOn = false, exempt = true)
        assertEquals(listOf(MainLook.Warning.UNRESPONSIVE), MainLook.warnings(running, fine))
        assertEquals(listOf(MainLook.Warning.UNRESPONSIVE), MainLook.warnings(running.copy(podMode = true), fine, podInUse = true))
        val parts = File("src/main/java/com/reau/app/ui/MainParts.kt").readText()
        assertTrue(parts.contains("Warning.UNRESPONSIVE -> UnresponsiveWarning(PodLook.podSide(state.projection, state.podInUse), state.androidAutoInstalled, onOpenAndroidAutoSettings)"))
        val card = parts.substringAfter("private fun UnresponsiveWarning(").substringBefore("/** While Android Auto's head unit server is off")
        assertTrue(card, card.contains("if (pod) CardAction(aaButtonLabel(aaInstalled), \"open_aa_settings\", onOpenAndroidAutoSettings) else null,"))
        assertTrue(card, card.contains("stringResource(if (pod) R.string.aa_unresponsive_warning_pod else R.string.aa_unresponsive_warning)"))
        // Its on-screen behaviour, for both modes, is proved by MainScreenServerTest (instrumented).
    }
}
