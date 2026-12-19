package com.reau.app.ui

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The Mask on the "Tela do Android Auto" must not hide Android Auto from whoever uses it on the phone (three testers took it for broken): the shade outside the
 * dash's picture is light enough for the bar and the menu to show through, and a line says what the mask is and how to turn it off. Of the text of the sources and of
 * the strings (the shade is drawn on a canvas; the screen test is on the phone).
 */
class MaskHelpTest {
    private val mask = File("src/main/java/com/reau/app/ui/components/PanelMask.kt").readText()

    private fun shade(name: String) = Regex("""(?:private|internal) const val $name = ([0-9.]+)f""").find(mask)!!.groupValues[1].toFloat()

    @Test
    fun `what is outside the dash is shaded lightly, the part off the glass a little less, and both let Android Auto show through`() {
        val outside = shade("OUTSIDE_SHADE")
        val offGlass = shade("OFF_GLASS_SHADE")
        assertEquals(0.50f, outside, 0f)
        assertTrue("the part inside the picture but off the glass is lighter than the part outside it", offGlass < outside)
        assertTrue("the menu of Android Auto is seen under it", outside <= 0.5f)
    }

    @Test
    fun `the line is on the screen only with the mask on, and says it in the four languages`() {
        val screen = File("src/main/java/com/reau/app/ui/AndroidAutoScreen.kt").readText()
        assertTrue("if (!full && mask?.on == true) MaskHelp()" in screen)
        assertTrue("R.string.mask_help" in screen)
        val words = mapOf(
            "values" to "turn it off",
            "values-pt" to "desligue-a",
            "values-es" to "desactívala",
            "values-hi" to "बंद करें",
            "values-it" to "spegnila",
            "values-th" to "ปิดมาสก์",
            "values-de" to "schalte sie aus",
            "values-fr" to "désactivez-le",
            "values-in" to "matikan",
            "values-ko" to "끄세요",
        )
        for ((folder, word) in words) {
            val text = Regex("""<string name="mask_help">(.*?)</string>""").find(File("src/main/res/$folder/strings.xml").readText())!!.groupValues[1]
            assertTrue("$folder: $text", word in text)
        }
    }
}
