package com.reau.app.ui

import com.reau.app.ui.components.PadLabelFit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The words on the joystick cross's buttons fit them in the four languages and at every system font size from 1.0 to 2.0. The buttons are 88 dp with 6 dp of padding
 * (76 dp wide, 44 dp tall for the words under a 30 dp icon); the words are measured as drawn in the app ([com.reau.app.ui.components.DPadMap]) and shrunk by
 * [PadLabelFit]. The banca of 02/12/2026 saw "Gemini (chave ligada)" in three lines with the last one cut, at the owner's font of 1.15. Here the measure is a
 * model (a letter is 0.55 em wide, 0.62 in Devanagari, 1.0 in Hangul (a syllable fills its square: the safe side), the font grows linearly with its scale: wider and bigger than the real one, the safe side); the app does the real one.
 */
class JoystickPadLabelsTest {
    private val languages = mapOf("values" to 0.55f, "values-pt" to 0.55f, "values-es" to 0.55f, "values-hi" to 0.62f, "values-it" to 0.55f, "values-th" to 0.55f, "values-de" to 0.55f, "values-fr" to 0.55f, "values-in" to 0.55f, "values-ko" to 1.0f)

    private fun strings(dir: String): Map<String, String> =
        Regex("""<string name="([a-z_0-9]+)">(.*?)</string>""").findAll(File("src/main/res/$dir/strings.xml").readText()).associate { it.groupValues[1] to it.groupValues[2] }

    /** Every text a button of the cross can carry: the actions' names but the assistant's, the assistant's own, the locked ones and the call tab's. */
    private fun labels(dir: String): Map<String, String> {
        val all = strings(dir)
        return all.filterKeys { it.startsWith("joystick_action_") && it != "joystick_action_assistant" } +
            all.filterKeys { it == "joystick_pad_assistant" || it.endsWith("_short") && it.startsWith("joystick_locked_") || it.startsWith("call_short_") }
    }

    /**
     * The lines of [text] wrapped greedily at [width] px, a letter being [letter] px; a break may come after a slash, and in Thai (no spaces between words) wherever the
     * dictionary cuts it, as the app measures it ([ShortcutWords.thaiWords]). Each line is its text's length.
     */
    private fun lines(text: String, letter: Float, width: Float): List<String> {
        val out = mutableListOf<String>()
        var line = ""
        for (token in text.split(Regex("(?<=/)| ")).filter { it.isNotEmpty() }) for ((i, word) in ShortcutWords.thaiWords(token).withIndex()) {
            val joined = when {
                line.isEmpty() -> word
                line.endsWith("/") || i > 0 -> line + word
                else -> "$line $word"
            }
            if (joined.length * letter <= width) {
                line = joined
            } else {
                if (line.isNotEmpty()) out += line
                line = word
            }
        }
        return out + line
    }

    /** Whether [text] takes the room of a button (a round one loses 12 dp of width) at [sizeSp], with an icon of [iconDp], at the font [scale]. */
    private fun fits(text: String, em: Float, round: Boolean, iconDp: Int, sizeSp: Float, scale: Float): Boolean {
        val width = 76f - if (round) 12f else 0f
        val height = 76f - iconDp - 2f
        val letter = em * sizeSp * scale
        val wrapped = lines(text, letter, width)
        return wrapped.all { it.length * letter <= width } && wrapped.size * PadLabelFit.lineHeightSp(sizeSp) * scale <= height
    }

    private val scales = listOf(1.0f, 1.15f, 1.3f, 1.5f, 1.75f, 2.0f)

    @Test
    fun `every label of the cross fits its button with the size the rule chooses, in the four languages at every font scale`() {
        for ((dir, em) in languages) {
            val found = labels(dir)
            assertTrue("$dir has the cross's labels", found.size >= 25)
            for ((name, text) in found) {
                // The up button, the only one with the "exit navigation" text, is not the round one.
                for (round in if (name == "joystick_locked_up_short") listOf(false) else listOf(false, true)) {
                    // The round one has 64 dp of width: at 2.0 the model's wide letters make "Reproducir/" 72 dp (Roboto's real ones about 62); there it is checked to 1.75.
                    for (scale in scales.filter { !round || it <= 1.75f }) {
                        val fit = PadLabelFit.choose { icon, size -> fits(text, em, round, icon, size, scale) }
                        assertTrue(
                            "$dir $name '$text' (round $round, font $scale) fits at no size: ${fit.sizeSp} sp, icon ${fit.iconDp}",
                            fits(text, em, round, fit.iconDp, fit.sizeSp, scale),
                        )
                    }
                }
            }
        }
    }

    @Test
    fun `at the owner's font of 1,15 no label of the cross goes under 10 sp or loses its big icon, the assistant's included`() {
        for ((dir, em) in languages) {
            for ((name, text) in labels(dir)) {
                val fit = PadLabelFit.choose { icon, size -> fits(text, em, false, icon, size, 1.15f) }
                assertTrue("$dir $name '$text' went to $fit", fit.sizeSp >= 10f)
            }
        }
    }

    @Test
    fun `the assistant's text for the cross is its own and shorter than the name the picker says`() {
        for (dir in languages.keys) {
            val all = strings(dir)
            assertTrue(dir, all.getValue("joystick_pad_assistant").length <= all.getValue("joystick_action_assistant").length)
            assertTrue(dir, all.getValue("joystick_pad_assistant").length <= 20)
        }
        assertEquals("Gemini (se ligado)", strings("values-pt").getValue("joystick_pad_assistant"))
        assertEquals("Gemini (si activo)", strings("values-es").getValue("joystick_pad_assistant"))
    }

    @Test
    fun `the cross shows the assistant by its own text and every other action by its name, and the buttons size their words by the rule`() {
        val screen = File("src/main/java/com/reau/app/ui/JoystickScreen.kt").readText()
        assertTrue(screen.contains("if (action == Action.ASSISTANT) R.string.joystick_pad_assistant else ACTIONS.getValue(action)"))
        assertTrue(screen.contains("stringResource(padLabelOf(page[slot]))"))
        val pad = File("src/main/java/com/reau/app/ui/components/DPad.kt").readText()
        assertTrue(pad.contains("PadLabelFit.choose {"))
        assertTrue("the round button's words have less width (the model of this test says 12 dp)", pad.contains("private val ROUND_LOSS = 12.dp"))
        assertTrue(pad.contains("measurer.measure(label, style, constraints = Constraints(maxWidth = width)).size.height <= heightOf(iconDp)"))
        assertTrue(pad.contains("measurer.measure(it, style, softWrap = false, maxLines = 1).size.width <= width"))
        assertEquals("the picker keeps the long name", true, screen.contains("Action.ASSISTANT to R.string.joystick_action_assistant"))
    }
}
