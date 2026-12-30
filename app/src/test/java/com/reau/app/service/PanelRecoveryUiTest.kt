package com.reau.app.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * "Recover the dash's picture" is a debug build's tool and a release has none of it: no button, no action in the notification, no question, no command taken by the
 * service, no tool built. The decisions are functions of the build, so these ask them as a release; and the places of the main source that reach the tool each have
 * their guard (read from the source, as the project's other "is wired" tests do).
 */
class PanelRecoveryUiTest {
    private val main = File("src/main/java/com/reau/app")
    private fun text(path: String) = File(main, path).readText()

    @Test
    fun `the button shows only in a debug build with the projection running and the dash ready`() {
        assertTrue(PanelRecoveryUi.buttonShown(Phase.RUNNING, DashLink.READY, debugBuild = true))
        for (phase in Phase.entries) for (dash in DashLink.entries) {
            assertFalse("a release shows no button ($phase, $dash)", PanelRecoveryUi.buttonShown(phase, dash, debugBuild = false))
            if (phase != Phase.RUNNING || dash != DashLink.READY) assertFalse("not with $phase and $dash", PanelRecoveryUi.buttonShown(phase, dash, debugBuild = true))
        }
    }

    @Test
    fun `the notification's action shows only in a debug build, while the picture is going to the dash, and not in the card mode`() {
        assertTrue(PanelRecoveryUi.actionShown(Headline.STREAMING, card = false, debugBuild = true))
        assertFalse(PanelRecoveryUi.actionShown(Headline.STREAMING, card = true, debugBuild = true))
        for (headline in Headline.entries) {
            for (card in listOf(false, true)) assertFalse("a release has no action ($headline, card $card)", PanelRecoveryUi.actionShown(headline, card, debugBuild = false))
            if (headline != Headline.STREAMING) assertFalse("no action with $headline", PanelRecoveryUi.actionShown(headline, card = false, debugBuild = true))
        }
    }

    @Test
    fun `a release has no tool at all and a debug build has it`() {
        assertFalse(PanelRecoveryUi.enabled(debugBuild = false))
        assertTrue(PanelRecoveryUi.enabled(debugBuild = true))
    }

    @Test
    fun `the service takes the commands only in a debug build with the projection running`() {
        assertTrue(PanelRecoveryUi.commandApplies(Phase.RUNNING, debugBuild = true))
        assertFalse(PanelRecoveryUi.commandApplies(Phase.PREPARING, debugBuild = true))
        assertFalse(PanelRecoveryUi.commandApplies(Phase.STOPPED, debugBuild = true))
        for (phase in Phase.entries) assertFalse(PanelRecoveryUi.commandApplies(phase, debugBuild = false))
    }

    @Test
    fun `the main source reaches the tool in four places and each has its guard for a release`() {
        // The service ignores the three commands before anything else when it is not a debug build.
        val command = text("service/ProjectionService.kt").substringAfter("private fun recoverCommand(").substringBefore("private fun markNote")
        assertTrue(command, command.contains("!PanelRecoveryUi.enabled() -> {\n                log(\"recover: \$action ignored, this build has no such tool\")\n                if (stopped) stopSelf(startId)"))
        assertEquals("the guard is the first branch", 0, command.substringAfter("when {").trim().indexOf("!PanelRecoveryUi.enabled()"))
        // The activity does not send the press from a release.
        assertTrue(text("MainActivity.kt").substringAfter("private fun recoverPicture()").lines().take(2).joinToString("\n").contains("if (!com.reau.app.BuildConfig.DEBUG) return"))
        // The sides build the tool through forBuild only, which answers none for a release; the notification's question is the debug build's too.
        val sides = text("service/LiveSides.kt")
        assertTrue(sides.contains("PanelRecovery.forBuild(RecoveryIo()"))
        assertFalse("never built by hand in the sides", sides.contains("PanelRecovery("))
        assertTrue("asked in the language of now, which the service's own resources have", sides.contains("ProjectionNotification.showPictureQuestion(textContext)"))
        assertTrue(text("service/ProjectionNotification.kt").substringAfter("fun showPictureQuestion(").lines().take(2).joinToString("\n").contains("if (!com.reau.app.BuildConfig.DEBUG) return"))
    }

    @Test
    fun `the sides hand the tool's 06 05 AA to the session, not a stub`() {
        val sides = text("service/LiveSides.kt")
        assertTrue(sides.contains("override fun navigationOff() = session.recoveryNavigationOff()"))
        assertTrue(sides.contains("override fun projectionOff() = session.recoveryProjectionOff()"))
        assertTrue(sides.contains("override fun exitHolds() = session.recoveryExitHeld()"))
    }

    @Test
    fun `the action of the notification and the button of the screen ask the guards, not the build by hand`() {
        assertTrue(text("service/ProjectionNotification.kt").contains("if (PanelRecoveryUi.actionShown(headline, card))"))
        assertTrue(text("ui/MainModeButtons.kt").contains("PanelRecoveryUi.buttonShown(p.phase, p.dash, debugBuild)"))
    }

    @Test
    fun `the button is experimental, in red, in the four languages, and the one that is not in a debug build is not drawn`() {
        val button = text("ui/MainModeButtons.kt").substringAfter("private fun ColumnScope.RecoverPicture(")
        assertTrue(button, "Modifier.align(Alignment.CenterHorizontally), experimental = true," in button)
        assertTrue("a release draws nothing", button.substringBefore("GhostButton(").contains("if (!PanelRecoveryUi.buttonShown(p.phase, p.dash, debugBuild)) return"))
        val cards = text("ui/components/Cards.kt").substringAfter("fun GhostButton(")
        assertTrue(cards, "val ink = if (experimental) colors.error else" in cards)
        for ((folder, word) in listOf("values" to "(experimental)", "values-pt" to "(experimental)", "values-es" to "(experimental)", "values-hi" to "(प्रायोगिक)", "values-it" to "(sperimentale)", "values-th" to "(ทดลอง)", "values-de" to "(experimentell)", "values-fr" to "(expérimental)", "values-in" to "(eksperimental)", "values-ko" to "(실험)")) {
            val xml = File("src/main/res/$folder/strings.xml").readText()
            val label = Regex("""<string name="recover_button">(.*?)</string>""").find(xml)!!.groupValues[1]
            assertTrue("$folder: $label", label.endsWith(word) && com.reau.app.ui.ExperimentalMark.marks(label))
        }
    }

    @Test
    fun `a command that arrives in a release is ignored with a line in the log`() {
        val command = text("service/ProjectionService.kt").substringAfter("private fun recoverCommand(").substringBefore("private fun markNote")
        assertTrue(command, command.substringBefore("action == ACTION_RECOVER ->").contains("log(\"recover: \$action ignored, this build has no such tool\")"))
    }

    @Test
    fun `the commands of the service are the three actions of the tool and no joystick key is bound to it`() {
        val service = text("service/ProjectionService.kt")
        for (a in listOf("ACTION_RECOVER ", "ACTION_RECOVER_YES", "ACTION_RECOVER_NO")) assertTrue(a, service.contains(a))
        for (f in listOf("aa/JoystickMap.kt", "aa/JoystickBindings.kt", "dash/RingByPress.kt")) {
            val file = File(main, f)
            if (file.exists()) assertFalse("$f has no shortcut to the recovery", file.readText().contains("recover", ignoreCase = true))
        }
    }
}
