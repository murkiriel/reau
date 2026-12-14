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
    private val folders = listOf("values", "values-pt", "values-es", "values-hi")
    private fun text(folder: String, name: String): String =
        Regex("""<string name="$name">(.*?)</string>""", RegexOption.DOT_MATCHES_ALL).find(File(res, "$folder/strings.xml").readText())?.groupValues?.get(1) ?: error("$folder $name")

    @Test
    fun `the card names the menu, the two items and the way to the settings, in the four languages`() {
        val item = mapOf(
            "values" to listOf("Stop head unit server", "Start head unit server"),
            "values-pt" to listOf("Parar servidor da unid. princ.", "Iniciar servidor da unidade principal"),
            "values-es" to listOf("Detener servidor de unidad principal", "Iniciar servidor de unidad principal"),
            "values-hi" to listOf("Stop head unit server", "Start head unit server"),
        )
        for (folder in folders) {
            val card = text(folder, "aa_unresponsive_warning")
            assertTrue("$folder names the menu: $card", "⋮" in card)
            for (words in item.getValue(folder)) assertTrue("$folder: $words in $card", words in card)
            // The stop comes before the start, as the rider does them.
            assertTrue(card, card.indexOf(item.getValue(folder)[0]) < card.indexOf(item.getValue(folder)[1]))
            assertFalse("$folder: no maker's app named", card.contains("app oficial", ignoreCase = true) || card.contains("official app", ignoreCase = true))
        }
        assertTrue(text("values-pt", "aa_unresponsive_warning").contains("Toque no botão para abrir as configurações dele"))
        assertTrue(text("values", "aa_unresponsive_warning").contains("Tap the button to open its settings"))
    }

    @Test
    fun `the notification and the line under the headline teach the same step`() {
        for (folder in folders) {
            for (key in listOf("notif_text_unresponsive", "sub_unresponsive")) assertTrue("$folder $key", "⋮" in text(folder, key))
        }
        assertTrue(text("values-pt", "notif_text_unresponsive").contains("Parar servidor da unid. princ.") && text("values-pt", "notif_text_unresponsive").contains("Iniciar servidor da unidade principal"))
        assertTrue(text("values", "notif_text_unresponsive").contains("Stop head unit server") && text("values", "notif_text_unresponsive").contains("Start head unit server"))
        assertTrue(text("values-es", "notif_text_unresponsive").contains("Detener servidor de unidad principal"))
        // The states and the resources they point to are the ones they always were.
        assertEquals(R.string.notif_title_unresponsive to R.string.notif_text_unresponsive, ProjectionNotification.contentFor(Headline.ANDROID_AUTO_UNRESPONSIVE))
        val running = Projection(phase = Phase.RUNNING, androidAuto = AaLinkState.UNRESPONSIVE)
        assertEquals(R.string.sub_unresponsive, MainLook.sub(running))
        assertEquals(R.string.sub_unresponsive, MainLook.sub(running.copy(podMode = true, pod = PodLink.SCANNING)))
    }

    @Test
    fun `the warning is the same state in both modes, and its card has the button to Android Auto's settings`() {
        val running = Projection(phase = Phase.RUNNING, androidAuto = AaLinkState.UNRESPONSIVE)
        val fine = BatteryUi(saverOn = false, exempt = true)
        assertEquals(listOf(MainLook.Warning.UNRESPONSIVE), MainLook.warnings(running, fine))
        assertEquals(listOf(MainLook.Warning.UNRESPONSIVE), MainLook.warnings(running.copy(podMode = true), fine, podInUse = true))
        val parts = File("src/main/java/com/reau/app/ui/MainParts.kt").readText()
        assertTrue(parts.contains("Warning.UNRESPONSIVE -> UnresponsiveWarning(state.androidAutoInstalled, onOpenAndroidAutoSettings)"))
        val card = parts.substringAfter("private fun UnresponsiveWarning(").substringBefore("/** While Android Auto's head unit server is off")
        assertTrue(card, card.contains("CardAction(aaButtonLabel(aaInstalled), \"open_aa_settings\", onOpenAndroidAutoSettings)"))
        assertTrue(card, card.contains("tag = \"aa_unresponsive_warning\""))
        assertFalse("not a card of one mode", card.contains("pod", ignoreCase = true))
    }
}
