package com.reau.app.ui

import com.reau.app.R
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The "First steps" of the Tripper Pod mode: the steps that hold there, and none of the dash's; the dash's four steps and its video as they were. */
class FirstStepsPodTest {
    private fun strings(folder: String) = File("src/main/res/$folder/strings.xml").readText()

    private fun text(folder: String, name: String): String =
        Regex("""<string name="$name">([^<]+)</string>""").find(strings(folder))!!.groupValues[1]

    @Test
    fun `the dash keeps its four steps and its video`() {
        assertEquals(
            listOf(R.string.first_steps_1, R.string.first_steps_2, R.string.first_steps_3, R.string.first_steps_4),
            firstStepsTexts(pod = false),
        )
        assertTrue(firstStepsVideoShown(pod = false))
    }

    @Test
    fun `the pod mode has four steps without the question of the dash's Wi-Fi, and no video`() {
        val steps = firstStepsTexts(pod = true)
        assertEquals(listOf(R.string.first_steps_pod_1, R.string.first_steps_pod_2, R.string.first_steps_2, R.string.first_steps_4), steps)
        assertFalse("no Connect to device: that is the dash's Wi-Fi", R.string.first_steps_3 in steps)
        assertFalse("the video is the dash's", firstStepsVideoShown(pod = true))
    }

    @Test
    fun `the pod steps say the Bluetooth and the PIN, in the four languages, and say nothing of the Wi-Fi`() {
        for (folder in listOf("values", "values-pt", "values-es", "values-hi", "values-it", "values-th", "values-de", "values-fr", "values-in", "values-ko")) {
            val one = text(folder, "first_steps_pod_1")
            val three = text(folder, "first_steps_pod_2")
            assertTrue("$folder: the first step names Bluetooth", "Bluetooth" in one)
            assertTrue("$folder: the third step names the PIN", "PIN" in three)
            for (step in listOf(one, three)) assertFalse("$folder: $step", step.contains("Wi-Fi", ignoreCase = true) || step.contains("Wi‑Fi"))
        }
        assertEquals("Ligue o Pod e o Bluetooth do celular, abra o REau e toque em Ligar.", text("values-pt", "first_steps_pod_1"))
        assertEquals("Na primeira vez, o Pod mostra um PIN na tela dele: digite-o no cartão “PIN do Pod” do REau.", text("values-pt", "first_steps_pod_2"))
        // The card the third step names is the one that is drawn: its title is in each language's strings.
        assertEquals("PIN do Pod", text("values-pt", "warn_pod_pin_title"))
        assertTrue(text("values", "first_steps_pod_2").contains("Pod’s PIN") && text("values", "warn_pod_pin_title") == "Pod’s PIN")
        assertTrue(text("values-es", "first_steps_pod_2").contains("PIN del Pod") && text("values-es", "warn_pod_pin_title") == "PIN del Pod")
        assertTrue(text("values-hi", "first_steps_pod_2").contains("Pod का PIN") && text("values-hi", "warn_pod_pin_title") == "Pod का PIN")
        assertTrue(text("values-it", "first_steps_pod_2").contains("“PIN del Pod”") && text("values-it", "warn_pod_pin_title") == "PIN del Pod")
        assertTrue(text("values-th", "first_steps_pod_2").contains("“PIN ของ Pod”") && text("values-th", "warn_pod_pin_title") == "PIN ของ Pod")
        assertTrue(text("values-de", "first_steps_pod_2").contains("„PIN des Pods“") && text("values-de", "warn_pod_pin_title") == "PIN des Pods")
        assertTrue(text("values-fr", "first_steps_pod_2").contains("PIN du Pod") && text("values-fr", "warn_pod_pin_title") == "PIN du Pod")
        assertTrue(text("values-in", "first_steps_pod_2").contains("“PIN Pod”") && text("values-in", "warn_pod_pin_title") == "PIN Pod")
        assertTrue(text("values-ko", "first_steps_pod_2").contains("“Pod의 PIN”") && text("values-ko", "warn_pod_pin_title") == "Pod의 PIN")
    }

    @Test
    fun `the card is told the pod side by the same rule as the other cards, and leaves the video out`() {
        val main = File("src/main/java/com/reau/app/ui/MainScreen.kt").readText()
        assertTrue(main.contains("FirstStepsCard(extras.onDismissFirstSteps, PodLook.podSide(p, state.podInUse))"))
        val card = File("src/main/java/com/reau/app/ui/FirstStepsCard.kt").readText()
        assertTrue(card.contains("firstStepsTexts(pod).mapIndexed") && card.contains(".takeIf { firstStepsVideoShown(pod) }"))
    }

    @Test
    fun `the Help page's sheet takes the pod side too, from the same rule, and the video button goes with it`() {
        val sheet = File("src/main/java/com/reau/app/ui/HelpSheet.kt").readText()
        assertTrue(sheet.contains("fun FirstStepsSheet(onDismiss: () -> Unit, pod: Boolean = false)"))
        assertTrue(sheet.contains("firstStepsTexts(pod).forEachIndexed") && sheet.contains("if (firstStepsVideoShown(pod)) {"))
        assertFalse("no KDoc that says the sheet is the dash's whatever the side", sheet.contains("FIRST_STEPS_TEXTS.forEachIndexed"))
        assertTrue(File("src/main/java/com/reau/app/ui/HelpScreen.kt").readText().contains("FirstStepsSheet({ steps = false }, pod)"))
        val screens = File("src/main/java/com/reau/app/MainScreens.kt").readText()
        assertTrue(screens.contains("com.reau.app.ui.PodLook.podSide(live.projection, live.state().podInUse), { nav.page = it },"))
    }
}
