package com.reau.app.ui

import com.reau.app.R
import com.reau.app.settings.PanelType
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What the screens draw for the panel's type (the owner's decision of 11/12/2026): the approved drawing of each panel in the variant of the theme, no disc or circle behind it, the four languages, the selector
 * above the experimental section, locked while the projection is on, and the question of the first Ligar.
 */
class PanelTypeUiTest {
    private fun res(path: String) = File("src/main/res/$path")
    private fun main(path: String) = File("src/main/java/com/reau/app/$path").readText()
    private val folders = listOf("values", "values-pt", "values-es", "values-hi", "values-it", "values-th", "values-de", "values-fr", "values-in", "values-ko")
    private fun xml(folder: String) = res("$folder/strings.xml").readText()
    private fun string(folder: String, name: String) = Regex("""<string name="$name">(.*?)</string>""", RegexOption.DOT_MATCHES_ALL).find(xml(folder))!!.groupValues[1]

    @Test
    fun `each type has its drawing in the variant of the theme, the light strokes for the dark theme and the dark ones for the light`() {
        assertEquals(R.drawable.panel_dash_dark, PanelArt.drawable(PanelType.DASH, dark = true))
        assertEquals(R.drawable.panel_dash_light, PanelArt.drawable(PanelType.DASH, dark = false))
        assertEquals(R.drawable.panel_pod_dark, PanelArt.drawable(PanelType.POD, dark = true))
        assertEquals(R.drawable.panel_pod_light, PanelArt.drawable(PanelType.POD, dark = false))
        assertEquals(4, setOf(R.drawable.panel_dash_dark, R.drawable.panel_dash_light, R.drawable.panel_pod_dark, R.drawable.panel_pod_light).size)
    }

    @Test
    fun `the variant follows the app's own theme, not the system's, no night folder, the choice is made from the theme in force`() {
        assertFalse("a drawable-night folder would follow the phone's setting, not the rider's Tema", res("drawable-night").exists())
        val ui = main("ui/PanelTypeUi.kt")
        assertEquals("the tile and the card both read the theme in force", 2, Regex("""PanelArt\.drawable\(type, dark\)""").findAll(ui).count())
        assertEquals(2, Regex("""val dark = LocalREauDark\.current""").findAll(ui).count())
    }

    @Test
    fun `the drawings are strokes and an outline only, nothing is painted behind them, so no disc or circle shows`() {
        for (name in listOf("panel_dash_dark", "panel_dash_light", "panel_pod_dark", "panel_pod_light")) {
            val xml = res("drawable/$name.xml").readText()
            assertTrue(name, "android:viewportWidth=\"240\"" in xml && "android:viewportHeight=\"240\"" in xml)
            val fills = Regex("""android:fillColor="([^"]+)"""").findAll(xml).map { it.groupValues[1] }.toList()
            // The dash is all strokes. The Pod's arrows are one filled outline in gold (with a hole): no fill in the colours of a background.
            assertTrue("$name fills: $fills", fills.all { it == "#E1AD01" })
            assertFalse("$name has a background layer", "android:background" in xml || "<shape" in xml || "<layer-list" in xml)
            assertFalse("a circle that is filled would be a disc", Regex("""a(\d+),\1 0 1,0 [^"]*"\s+android:fillColor""").containsMatchIn(xml))
        }
        assertEquals("the dash has no fill at all", 0, "fillColor" .toRegex().findAll(res("drawable/panel_dash_dark.xml").readText()).count())
        assertEquals("the Pod's arrows are an outline: one path with a hole, filled evenodd", 1, "fillType=\"evenOdd\"".toRegex().findAll(res("drawable/panel_pod_dark.xml").readText()).count())
    }

    @Test
    fun `the light variants are the dark ones with the rings in the dark ink, as the approved drawings are`() {
        for (type in listOf("dash", "pod")) {
            val dark = res("drawable/panel_${type}_dark.xml").readText()
            val light = res("drawable/panel_${type}_light.xml").readText()
            assertTrue(type, "#ECE7DD" in dark && "#211D16" !in dark.replace(Regex("<!--.*?-->", RegexOption.DOT_MATCHES_ALL), ""))
            assertTrue(type, "#211D16" in light && "#ECE7DD" !in light)
            assertTrue("the gold of the arrows is the same in both themes", "#E1AD01" in dark && "#E1AD01" in light)
            assertNotEquals(dark, light)
        }
        assertTrue("the dash's line is Ouro suave in the dark and a darker gold in the light", "#C5A059" in res("drawable/panel_dash_dark.xml").readText() && "#9A7A2E" in res("drawable/panel_dash_light.xml").readText())
        assertTrue("the map's lines are faint", "android:strokeAlpha=\"0.25\"" in res("drawable/panel_dash_dark.xml").readText())
    }

    @Test
    fun `the names are the two panels' and are the same in every language, each with its line`() {
        for (folder in folders) {
            assertEquals(folder, "Tripper Dash", string(folder, "panel_dash_name"))
            assertEquals(folder, "Tripper Pod", string(folder, "panel_pod_name"))
            assertTrue(folder, string(folder, "panel_ask_continue_dash").contains("Tripper Dash"))
            assertTrue(folder, string(folder, "panel_ask_continue_pod").contains("Tripper Pod"))
            for (name in listOf("panel_dash_line", "panel_pod_line", "panel_ask_title", "panel_ask_sub", "group_panel_type", "panel_type_title", "panel_type_sub", "panel_type_locked", "panel_type_info")) {
                assertTrue("$folder/$name", string(folder, name).isNotBlank())
            }
        }
        assertEquals(R.string.panel_dash_name, PanelArt.name(PanelType.DASH))
        assertEquals(R.string.panel_pod_name, PanelArt.name(PanelType.POD))
        assertEquals(R.string.panel_dash_line, PanelArt.line(PanelType.DASH))
        assertEquals(R.string.panel_pod_line, PanelArt.line(PanelType.POD))
        assertEquals(listOf("panel_type_dash", "panel_type_pod"), PanelType.entries.map(PanelArt::tag))
    }

    @Test
    fun `the texts are in the tone of the app's, in four languages, and speak of no other app`() {
        val said = mapOf(
            "values" to "Which panel does your bike have?", "values-pt" to "Qual é o painel da sua moto?",
            "values-es" to "¿Qué panel tiene tu moto?", "values-hi" to "आपकी बाइक में कौन-सा पैनल है?",
            "values-it" to "Che pannello ha la tua moto?",
            "values-th" to "มอเตอร์ไซค์ของคุณใช้จอแบบไหน?",
            "values-de" to "Welche Anzeige hat dein Motorrad?", "values-fr" to "Quel afficheur a votre moto\u00a0?", "values-in" to "Panel mana yang dimiliki motor Anda?",
            "values-ko" to "오토바이에 어떤 패널이 있나요?",
        )
        for ((folder, title) in said) assertEquals(folder, title, string(folder, "panel_ask_title"))
        assertEquals("Painel da moto", string("values-pt", "panel_type_title"))
        assertEquals("Tipo de painel", string("values-pt", "group_panel_type"))
        assertEquals("no pairing exists yet at the first question: it does not speak of both being saved", "Choose once. You can change it later in Settings.", string("values", "panel_ask_sub"))
        for (folder in folders) assertFalse(folder, "stay saved" in string(folder, "panel_ask_sub") || "ficam salvos" in string(folder, "panel_ask_sub") || "quedan guardados" in string(folder, "panel_ask_sub"))
        val forbidden = Regex("""official|oficial|firmware|decompil|reverse|emulator|emulador|bancada|bench|http|@""", RegexOption.IGNORE_CASE)
        for (folder in folders) {
            for (name in listOf("panel_type_title", "panel_type_sub", "panel_type_locked", "panel_type_info", "panel_dash_line", "panel_pod_line", "panel_ask_title", "panel_ask_sub")) {
                assertFalse("$folder/$name", forbidden.containsMatchIn(string(folder, name)))
            }
        }
    }

    @Test
    fun `of a motorcycle being added the question is about that one, with no line of a choice made once, and the first opening's stays as it is`() {
        val said = mapOf(
            "values" to "Which panel does the other bike have?", "values-pt" to "Qual painel a outra moto tem?", "values-es" to "¿Qué panel tiene la otra moto?",
            "values-hi" to "दूसरी बाइक में कौन-सा पैनल है?", "values-it" to "Che pannello ha l\\'altra moto?", "values-th" to "รถอีกคันใช้จอแบบไหน?",
            "values-de" to "Welche Anzeige hat das andere Motorrad?", "values-fr" to "Quel afficheur a l\\'autre moto\u00a0?",
            "values-in" to "Panel mana yang dimiliki motor lainnya?", "values-ko" to "다른 오토바이에는 어떤 패널이 있나요?",
        )
        assertEquals(folders.toSet(), said.keys)
        for ((folder, title) in said) assertEquals(folder, title, string(folder, "panel_ask_other"))
        val question = main("ui/PanelTypeUi.kt").substringAfter("internal fun PanelChoiceDialog(").substringBefore("/** One option of the question")
        assertTrue(question, "stringResource(if (other) R.string.panel_ask_other else R.string.panel_ask_title)," in question)
        assertTrue("the title says it all", "if (!other) Text(\n                        stringResource(R.string.panel_ask_sub)," in question)
        assertTrue("not unless it is said", question.startsWith("onChoose: (PanelType) -> Unit, asScreen: Boolean = false, other: Boolean = false, onDismiss: () -> Unit)"))
        assertTrue("}, other = true) { asking = false }" in main("ui/BikeAdd.kt"))
        assertFalse("other = " in main("ui/PanelTypeUi.kt").substringAfter("internal fun PanelAskHost("))
    }

    @Test
    fun `the selector is the first group, above the lock mode, shown only in the Dev build, and the projection locks it`() {
        val screen = main("ui/SettingsScreen.kt")
        val group = main("ui/PanelTypeUi.kt").substringAfter("internal fun PanelTypeGroup(").substringBefore("/** One panel of the selector")
        assertTrue(screen.indexOf("NowStrip(pod)") < screen.indexOf("PanelTypeGroup(settings, change, projectionOn, moto)"))
        assertTrue(screen.indexOf("PanelTypeGroup(settings, change, projectionOn, moto)") < screen.indexOf("ScreenKeepGroup(settings, change)"))
        assertTrue("a build without the choice draws nothing, not even a title", group.indexOf("if (!PanelChoice.enabled(debugBuild)) return") in 0 until group.indexOf("SettingsGroup("))
        assertTrue(group, "val enabled = PanelChoice.selectorEnabled(projectionOn)" in group)
        assertTrue("a locked tile is dimmed and cannot be selected", "alpha(if (enabled) 1f else 0.5f)" in main("ui/PanelTypeUi.kt") && "selectable(selected = chosen, enabled = enabled," in main("ui/PanelTypeUi.kt"))
        assertTrue("and says why", "R.string.panel_type_locked" in group && "if (!enabled) {" in group)
        assertTrue("the screens hand it the projection's state", "projectionOn = live.projection.phase != com.reau.app.service.Phase.STOPPED" in main("MainScreens.kt"))
        assertTrue("both tiles answer the question for good, the chosen one too", "choosePanel(context, s, type, change)" in group && main("ui/BikePanelLine.kt").contains(
            "if (type != PanelChoice.typeOf(s)) change(PanelChoice.withType(s, type))\n    PanelQuestionStore.open(context).answered()",
        ))
        assertTrue("it counts from the next Ligar: no chip (the row's `now` is the false after the line)", "NowChip" !in group && "now = true" !in group && "stringResource(R.string.panel_type_sub), false," in group)
        assertTrue("the row's texts carry its tag, so the (i) test finds the row (panel_type_info)", "\"panel_type\", Modifier, \"panel_type\"," in group)
        assertTrue("the icon is one the app has", res("drawable/ic_ms_directions_car.xml").exists())
    }

    @Test
    fun `the question is full screen, starts on the Tripper Dash, continues with the chosen one, and back leaves it open`() {
        val ui = main("ui/PanelTypeUi.kt")
        val question = ui.substringAfter("internal fun PanelChoiceDialog(").substringBefore("/** One option of the question")
        assertTrue(question, "mutableStateOf(PanelType.DASH.name)" in question)
        assertTrue("both options are cards of the same tags as the selector's tiles", "PanelCard(option, option == type)" in question)
        assertTrue(question, "{ onChoose(type) }" in question && "\"panel_choice_continue\"" in question)
        assertTrue(question, "R.string.panel_ask_continue_dash else R.string.panel_ask_continue_pod" in question)
        assertTrue("a tap outside does not close it", "dismissOnClickOutside = false" in question)
        assertTrue("back leaves it", "Dialog(onDismissRequest = onDismiss" in question)
        assertEquals("a touch restarts the idle count of the lock mode, in the window of a reopening or a Ligar and in the screen of the opening", 2, question.split(".countsAsTouch()").size - 1)
        val window = question.substringAfter("else Dialog(")
        assertTrue("the window's own touches count too (a Dialog never reaches onUserInteraction)", ".countsAsTouch()" in window)
    }

    @Test
    fun `the lab's old entry text no longer speaks of a switch`() {
        assertFalse("the (i) of the old switch is gone", "tripper_pod_title" in main("ui/PanelTypeUi.kt"))
        assertTrue(main("ui/PodLabEntry.kt").contains("The way from the selector of the panel's type (the button that shows with the Pod chosen) to the pod's lab screen"))
    }
}
