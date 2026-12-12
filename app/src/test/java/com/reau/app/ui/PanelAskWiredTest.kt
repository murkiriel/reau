package com.reau.app.ui

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/** Where the question of the first Ligar is wired in the activity (read from the source): it comes before Android's questions and the start, the answer is saved before the start goes on. */
class PanelAskWiredTest {
    private fun main(path: String) = File("src/main/java/com/reau/app/$path").readText()

    @Test
    fun `the Ligar asks first, saves the answer with the question marked, and then goes on with the chosen mode`() {
        val activity = main("MainActivity.kt")
        val start = activity.substringAfter("private fun start(card: Boolean, ran: () -> Unit = {}) {").substringBefore("/** Whether the question of the panel's type is on the screen")
        assertTrue(start, "PanelChoice.mustAsk(com.reau.app.settings.PanelQuestionStore.open(this@MainActivity).question(), card)" in start)
        assertTrue("the question comes before the permissions' window", start.indexOf("panelAsk = true") in 0 until start.indexOf("start(card, nameKnown)"))
        val choose = activity.substringAfter("private fun choosePanel(").substringBefore("\n    }\n")
        assertTrue(choose, choose.indexOf("store.save(com.reau.app.settings.PanelChoice.withType(before, type))") in 0 until choose.indexOf("PanelQuestionStore.open(this).answered()"))
        assertTrue("then it goes on", choose.indexOf("answered()") in 0 until choose.indexOf("start(card = false)"))
        assertTrue("back leaves the question open", "onDismiss = { panelAsk = false }" in activity)
        assertTrue("the selector's tap answers it too", "onPanelChosen = { com.reau.app.settings.PanelQuestionStore.open(this).answered() }" in activity)
    }

    @Test
    fun `in the Pod mode the Ligar does not ask for the location, which is only for the dash's Wi-Fi list, and going back to the dash puts its suggestion in step`() {
        val activity = main("MainActivity.kt")
        assertTrue(activity, "DashPairing.open(this@MainActivity).ssid.isNotBlank() || SidesChoice.podModeOf(this@MainActivity)" in activity)
        assertTrue(activity, "(before.tripperPodInUse() && !after.tripperPodInUse())) DashWifiSuggestions.syncSoon(this)" in activity)
    }
}
