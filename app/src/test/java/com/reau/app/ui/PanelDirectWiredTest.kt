package com.reau.app.ui

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * From the terms straight to the question of the panel (the owner's report of 17/12/2026: the main screen blinked between them): where it is wired, read from the source. The question is read while the terms are
 * on the screen, goes up in the frame in which they go, and is drawn in the place of the main screen, never as a window over it.
 */
class PanelDirectWiredTest {
    private fun main(path: String) = File("src/main/java/com/reau/app/$path").readText()

    @Test
    fun `the accept raises the question before the terms go, in the same click`() {
        val accept = main("MainActivity.kt").substringAfter("onAccept = {").substringBefore("onDecline")
        assertTrue("before the terms leave the screen: both changes reach the same frame", accept.indexOf("com.reau.app.ui.PanelDirect.accept(termsStore)") in 0 until accept.indexOf("termsAccepted = true"))
        val direct = main("ui/PanelDirect.kt")
        val accepted = direct.substringAfter("fun accept(").substringBefore("/**")
        assertTrue("the terms are kept first", accepted.indexOf("terms.accept()") in 0 until accepted.indexOf("raisedAtAccept(openingDue)"))
        assertTrue(accepted, "if (!PanelOpening.raisedAtAccept(openingDue)) return" in accepted)
        assertTrue(accepted, "atAccept.value = true" in accepted && "PanelAsk.asking.value = true" in accepted)
    }

    @Test
    fun `the screen is covered by what the question holds, the accept's mark and the terms, nothing else`() {
        val covers = main("ui/PanelDirect.kt").substringAfter("fun coversScreen(").substringBefore("/**")
        assertTrue(covers, "PanelOpening.coversScreen(PanelAsk.asking.value, atAccept.value, termsAccepted)" in covers)
    }

    @Test
    fun `what the accept needs is read while the terms are shown, off the main thread, and never in the published app`() {
        val host = main("ui/PanelTypeUi.kt").substringAfter("internal fun PanelAskHost(")
        assertTrue(host, "LaunchedEffect(termsAccepted) { if (!termsAccepted) PanelDirect.readOpeningDue(context) }" in host)
        val read = main("ui/PanelDirect.kt").substringAfter("suspend fun readOpeningDue(").substringBefore("/**\n     * The rider accepted")
        assertTrue(read, "openingDue = withContext(Dispatchers.IO) { PanelOpening.dueAtAccept(question = { PanelQuestionStore.open(context).question() }) }" in read)
        // What it finds (a build without the choice answers before it opens any file, a failed read is unknown) is PanelOpening.dueAtAccept, tested on the JVM (PanelChoiceTest).
        val due = main("settings/PanelChoice.kt").substringAfter("fun dueAtAccept(").substringBefore("/**")
        assertTrue("the published app opens no file for it", due.indexOf("if (!PanelChoice.enabled(debugBuild)) return false") in 0 until due.indexOf("question()"))
        assertTrue(due, "runCatching { mustAsk(question(), termsAccepted = true, debugBuild = debugBuild) }.getOrNull()" in due)
    }

    @Test
    fun `the main screen is not drawn while the question that came with the accept is the screen's content`() {
        val activity = main("MainActivity.kt")
        assertTrue(activity, "} else if (!com.reau.app.ui.PanelDirect.coversScreen(termsAccepted)) {" in activity)
        val branch = activity.substringAfter("} else if (!com.reau.app.ui.PanelDirect.coversScreen(termsAccepted)) {").substringBefore("// The question of the panel's type (Dev build only)")
        assertTrue(branch, "Screens(nav, live) { MainRoute(nav, live, homeUi) }" in branch)
        val host = main("ui/PanelTypeUi.kt").substringAfter("internal fun PanelAskHost(")
        assertTrue(host, "asScreen = PanelDirect.coversScreen(termsAccepted)" in host)
        val dialog = main("ui/PanelTypeUi.kt").substringAfter("internal fun PanelChoiceDialog(").substringBefore("/** One option of the question")
        assertTrue("as the screen's content it is no window, and back leaves it as the window's does", "if (asScreen) BackHandler(onBack = onDismiss)" in dialog)
        assertTrue(dialog, "if (asScreen) Box(Modifier.fillMaxSize().countsAsTouch()) { content() }\n    else Dialog(" in dialog)
        assertTrue("with no top bar under the status bar its icons follow the theme", "if (asScreen) SystemBarIcons(LocalREauDark.current, pageUnderStatusBar = true)" in dialog)
        val bars = main("ui/SystemBars.kt")
        assertTrue(bars, "controller.isAppearanceLightStatusBars = if (pageUnderStatusBar) SystemBars.darkStatusIconsOnPage(darkTheme) else SystemBars.DARK_STATUS_ICONS" in bars)
    }

    @Test
    fun `closing the question gives the screen back, and the look after the accept does not ask again what was just closed`() {
        val ask = main("ui/PanelAsk.kt")
        val dismiss = ask.substringAfter("fun dismiss()").substringBefore("/**")
        assertTrue(dismiss, "PanelDirect.atAccept.value = false" in dismiss)
        val choose = ask.substringAfter("fun choose(")
        assertTrue(choose, choose.indexOf("PanelDirect.atAccept.value = false") in 0 until choose.indexOf("then(ligar)"))
        val opening = ask.substringAfter("suspend fun atOpening(").substringBefore("val due")
        assertTrue(opening, "if (PanelDirect.raisedAtAccept) return" in opening)
        val host = main("ui/PanelTypeUi.kt").substringAfter("internal fun PanelAskHost(")
        assertTrue("what was read and raised goes with the screen", "DisposableEffect(Unit) { onDispose { PanelDirect.forgetOpening() } }" in host)
    }
}
