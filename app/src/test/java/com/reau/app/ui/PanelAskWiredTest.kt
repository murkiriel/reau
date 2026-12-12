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
        assertTrue(activity, "com.reau.app.ui.PanelAsk.start(this, lifecycleScope, card, ran) { nameKnown -> start(card, nameKnown) }" in activity)
        val ask = main("ui/PanelAsk.kt")
        val start = ask.substringAfter("fun start(").substringBefore("/** Whether the question")
        assertTrue(start, "withContext(Dispatchers.IO) { beforeStart(context, card) }" in start)
        assertTrue("the question comes before the permissions' window: go is what carries on to them, and only when it is not asked", "if (ask) asking.value = true else go(nameKnown)" in start)
        assertTrue(ask, "PanelChoice.mustAsk(PanelQuestionStore.open(context).question(), card)" in ask)
        val choose = ask.substringAfter("fun choose(")
        assertTrue(choose, choose.indexOf("store.save(PanelChoice.withType(before, type))") in 0 until choose.indexOf("PanelQuestionStore.open(context).answered()"))
        assertTrue("then the question closes and the Ligar goes on", choose.indexOf("asking.value = false") in 0 until choose.indexOf("then()"))
        assertTrue("the Ligar that asked starts again, in the chosen mode, with the screens reading the settings again", "PanelAskHost(termsAccepted) { settingsVersion++; start(card = false) }" in activity)
        val host = main("ui/PanelTypeUi.kt").substringAfter("internal fun PanelAskHost(")
        assertTrue("never before the terms", "if (!PanelAsk.asking.value || !termsAccepted) return" in host)
        assertTrue("back closes it with nothing kept", "{ PanelAsk.asking.value = false }" in host)
    }

    @Test
    fun `in the Pod mode the Ligar does not ask for the location, which is only for the dash's Wi-Fi list, and going back to the dash puts its suggestion in step`() {
        val ask = main("ui/PanelAsk.kt")
        assertTrue(ask, "DashPairing.open(context).ssid.isNotBlank() || SidesChoice.podModeOf(context)" in ask)
        val activity = main("MainActivity.kt")
        assertTrue(activity, "(before.tripperPodInUse() && !after.tripperPodInUse())) DashWifiSuggestions.syncSoon(this)" in activity)
    }

    @Test
    fun `a tile of the selector answers the question for good, with no help from the activity`() {
        assertTrue(main("ui/PanelTypeUi.kt").contains("PanelQuestionStore.open(context).answered()"))
        assertTrue("onPanelChosen" !in main("ui/UiState.kt"))
    }
}
