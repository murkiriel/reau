package com.reau.app.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The words on the joystick cross's buttons ([padLabelOf]) fit them in the four languages: a button is 88 dp wide with 6 dp of padding, so about 12 letters a line at 12 sp
 * (10 in Devanagari, whose letters are wider), and its height takes the icon and three lines ([com.reau.app.ui.components.DPadMap]). The banca of 01/12/2026 saw "Gemini (chave"
 * and "Gemini (con el" cut: the assistant's name, "(com a chave ligada)", is too long for it, so the cross has a shorter text of its own.
 */
class JoystickPadLabelsTest {
    private val languages = mapOf("values" to 12, "values-pt" to 12, "values-es" to 12, "values-hi" to 10)

    private fun strings(dir: String): Map<String, String> =
        Regex("""<string name="([a-z_0-9]+)">(.*?)</string>""").findAll(File("src/main/res/$dir/strings.xml").readText()).associate { it.groupValues[1] to it.groupValues[2] }

    /** The lines of [text] wrapped greedily at [width] letters; a break may come after a slash. */
    private fun lines(text: String, width: Int): List<String> {
        val out = mutableListOf<String>()
        var line = ""
        for (word in text.split(Regex("(?<=/)| ")).filter { it.isNotEmpty() }) {
            val joined = when {
                line.isEmpty() -> word
                line.endsWith("/") -> line + word
                else -> "$line $word"
            }
            if (joined.length <= width) {
                line = joined
            } else {
                if (line.isNotEmpty()) out += line
                line = word
            }
        }
        return out + line
    }

    @Test
    fun `every action's words on the cross take three lines at most in the four languages, no word broken`() {
        for ((dir, width) in languages) {
            val all = strings(dir)
            val labels = all.filterKeys { it.startsWith("joystick_action_") && it != "joystick_action_assistant" } +
                all.filterKeys { it == "joystick_pad_assistant" || it.endsWith("_short") && it.startsWith("joystick_locked_") }
            assertTrue("$dir has the cross's labels", labels.size >= 17)
            for ((name, text) in labels) {
                val wrapped = lines(text, width)
                assertTrue("$dir $name '$text' takes ${wrapped.size} lines: $wrapped", wrapped.size <= 3)
                assertTrue("$dir $name '$text' has a word wider than a line: $wrapped", wrapped.all { it.length <= width })
            }
        }
    }

    @Test
    fun `the assistant's text for the cross is its own and shorter than the name the picker says`() {
        for (dir in languages.keys) {
            val all = strings(dir)
            assertTrue(dir, all.getValue("joystick_pad_assistant").length <= all.getValue("joystick_action_assistant").length)
        }
        assertTrue("the Spanish one was the long one", strings("values-es").getValue("joystick_pad_assistant").length < 20)
    }

    @Test
    fun `the cross shows the assistant by its own text and every other action by its name, and the buttons take three lines`() {
        val screen = File("src/main/java/com/reau/app/ui/JoystickScreen.kt").readText()
        assertTrue(screen.contains("if (action == Action.ASSISTANT) R.string.joystick_pad_assistant else ACTIONS.getValue(action)"))
        assertTrue(screen.contains("stringResource(padLabelOf(page[slot]))"))
        val pad = File("src/main/java/com/reau/app/ui/components/DPad.kt").readText()
        assertTrue(pad.contains("maxLines = LABEL_LINES") && pad.contains("private const val LABEL_LINES = 3"))
        assertEquals("the picker keeps the long name", true, screen.contains("Action.ASSISTANT to R.string.joystick_action_assistant"))
    }
}
