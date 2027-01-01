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
        assertTrue("the question comes before the permissions' window: go is what carries on to them, and only when it is not asked", "if (ask) { ligarWaits = true; asking.value = true } else go(nameKnown)" in start)
        assertTrue(ask, "{ DashPairing.open(context).ssid.isNotBlank() }, { SettingsStore.open(context).load() }, { PanelQuestionStore.open(context).question() }," in ask)
        val choose = ask.substringAfter("fun choose(")
        assertTrue(choose, choose.indexOf("store.save(PanelChoice.withType(before, type))") in 0 until choose.indexOf("PanelQuestionStore.open(context).answered()"))
        assertTrue("then the question closes and the Ligar goes on", choose.indexOf("asking.value = false") in 0 until choose.indexOf("then("))
        assertTrue("the answer is saved before anything goes on", choose.indexOf("PanelQuestionStore.open(context).answered()") in 0 until choose.indexOf("then("))
        assertTrue("the Ligar that asked starts again, in the chosen mode, with the screens reading the settings again", "if (startLigar) start(card = false) else dashSearch.onResume(this)" in activity)
        val host = main("ui/PanelTypeUi.kt").substringAfter("internal fun PanelAskHost(")
        assertTrue("never before the terms", "if (!PanelAsk.asking.value || !termsAccepted) return" in host)
        assertTrue("back closes it with nothing kept", "PanelChoiceDialog({ PanelAsk.choose(context, it, then) }, asScreen = PanelDirect.coversScreen(termsAccepted)) { PanelAsk.dismiss(); then(false) }" in host)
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
        assertTrue(main("ui/PanelTypeUi.kt").contains("choosePanel(context, s, type, change)"))
        assertTrue(main("ui/BikePanelLine.kt").contains("PanelQuestionStore.open(context).answered()"))
        assertTrue("onPanelChosen" !in main("ui/UiState.kt"))
    }

    @Test
    fun `the question goes with the composition of the screen, so a destroyed activity cannot be followed by a Continuar that starts the projection`() {
        val host = main("ui/PanelTypeUi.kt").substringAfter("internal fun PanelAskHost(")
        assertTrue("the process-wide flag of a question closed with back goes with the screen too: a warm reopening decides the Wi-Fi search in onResume before atOpening runs", "PanelAsk.ligarWaits = false; PanelAsk.closedUnanswered = false } }" in host)
        assertTrue(host, host.indexOf("DisposableEffect(Unit) { onDispose { PanelAsk.asking.value = false; PanelAsk.ligarWaits = false; PanelAsk.closedUnanswered = false } }") in 0 until host.indexOf("if (!PanelAsk.asking.value || !termsAccepted) return"))
    }

    @Test
    fun `after the terms the opening asks, the answer of the opening starts nothing and the Wi-Fi search waits for it`() {
        val activity = main("MainActivity.kt")
        val host = main("ui/PanelTypeUi.kt").substringAfter("internal fun PanelAskHost(")
        assertTrue("the question of the opening is looked for as the terms are accepted, and at each opening", "LaunchedEffect(termsAccepted) { PanelAsk.atOpening(context, termsAccepted) }" in host)
        assertTrue("the Ligar that asked starts, the opening's answer only lets the Wi-Fi search go on", "if (startLigar) start(card = false) else dashSearch.onResume(this)" in activity)
        assertTrue("the location window waits for the question", "searchOff = { SidesChoice.podModeOf(this) || com.reau.app.ui.PanelAsk.searchWaits(this) }" in activity)
        val accept = activity.substringAfter("onAccept = {").substringBefore("onDecline")
        assertTrue(accept, accept.indexOf("PanelDirect.accept(termsStore)") in 0 until accept.indexOf("termsAccepted = true"))
        assertTrue("the terms are kept by it", "terms.accept()" in main("ui/PanelDirect.kt").substringAfter("fun accept("))
        val ask = main("ui/PanelAsk.kt")
        val opening = ask.substringAfter("suspend fun atOpening(").substringBefore("fun searchWaits(")
        assertTrue(opening, "withContext(Dispatchers.IO) { PanelOpening.mustAsk(PanelQuestionStore.open(context).question(), termsAccepted) }" in opening)
        assertTrue(opening, opening.indexOf("if (due) {") in 0 until opening.indexOf("asking.value = true"))
        val choose = ask.substringAfter("fun choose(")
        assertTrue("the Ligar waiting is read before the question closes", choose.indexOf("val ligar = ligarWaits") in 0 until choose.indexOf("then(ligar)"))
        assertTrue("a Ligar waiting is told to the host", "then(ligar)" in choose)
        val waits = ask.substringAfter("fun searchWaits(").substringBefore("/** Whether the question of the panel's type is on")
        assertTrue("the activity's decision reads the real files through the lambdas, and only after the build and the closed question are checked", "PanelOpening.searchWaitsRead(" in waits)
        assertTrue(waits, "question = { PanelQuestionStore.open(context).question() }" in waits)
        assertTrue(waits, "termsAccepted = { !com.reau.app.settings.Terms.needsAcceptance(TermsStore.open(context).accepted()) }" in waits)
        assertTrue(waits, "dismissedNow = closedUnanswered" in waits)
        val read = main("settings/PanelChoice.kt").substringAfter("fun searchWaitsRead(")
        assertTrue(read, "if (!PanelChoice.enabled(debugBuild) || dismissedNow) return false" in read)
        assertTrue(read, "runCatching { searchWaits(question(), termsAccepted(), dismissedNow, debugBuild) }.getOrDefault(false)" in read)
        val dismiss = ask.substringAfter("fun dismiss()").substringBefore("/**")
        assertTrue(dismiss, "ligarWaits = false" in dismiss && "closedUnanswered = true" in dismiss && "asking.value = false" in dismiss)
    }
}
