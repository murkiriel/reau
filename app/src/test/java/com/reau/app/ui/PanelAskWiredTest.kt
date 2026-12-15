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
        assertTrue(ask, "{ DashPairing.open(context).ssid.isNotBlank() }, { SettingsStore.open(context).load() }, { PanelQuestionStore.open(context).question() }," in ask)
        val choose = ask.substringAfter("fun choose(")
        assertTrue(choose, choose.indexOf("store.save(PanelChoice.withType(before, type))") in 0 until choose.indexOf("PanelQuestionStore.open(context).answered()"))
        assertTrue("then the question closes and the Ligar goes on", choose.indexOf("asking.value = false") in 0 until choose.indexOf("then()"))
        assertTrue("the Ligar that asked starts again, in the chosen mode, with the screens reading the settings again", "PanelAskHost(termsAccepted) { settingsVersion++; start(card = false) }" in activity)
        val host = main("ui/PanelTypeUi.kt").substringAfter("internal fun PanelAskHost(")
        assertTrue("never before the terms", "if (!PanelAsk.asking.value || !termsAccepted) return" in host)
        assertTrue("back closes it with nothing kept", "PanelChoiceDialog({ PanelAsk.choose(context, it, then) }) { PanelAsk.asking.value = false }" in host)
    }

    @Test
    fun `in the Pod mode the Ligar does not ask for the location, which is only for the dash's Wi-Fi list, and going back to the dash puts its suggestion in step`() {
        val choice = main("settings/PanelChoice.kt")
        assertTrue("the card mode is the real one, not false: it is the dash's and keeps asking", "SidesChoice.podMode(card, debugBuild, settings)" in choice)
        assertTrue(choice, "val nameKnown = podMode || pairingKnown()" in choice)
        assertTrue("podModeOf is not used here: it always passes card = false", "podModeOf" !in main("ui/PanelAsk.kt") + choice)
        val activity = main("MainActivity.kt")
        assertTrue(activity, "(before.tripperPodInUse() && !after.tripperPodInUse())) DashWifiSuggestions.syncSoon(this)" in activity)
    }

    @Test
    fun `a tile of the selector answers the question for good, with no help from the activity`() {
        assertTrue(main("ui/PanelTypeUi.kt").contains("PanelQuestionStore.open(context).answered()"))
        assertTrue("onPanelChosen" !in main("ui/UiState.kt"))
    }

    @Test
    fun `the question goes with the composition of the screen, so a destroyed activity cannot be followed by a Continuar that starts the projection`() {
        val host = main("ui/PanelTypeUi.kt").substringAfter("internal fun PanelAskHost(")
        assertTrue(host, host.indexOf("DisposableEffect(Unit) { onDispose { PanelAsk.asking.value = false } }") in 0 until host.indexOf("if (!PanelAsk.asking.value || !termsAccepted) return"))
    }
}
