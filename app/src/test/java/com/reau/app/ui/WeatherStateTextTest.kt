package com.reau.app.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import java.io.File

/**
 * The weather screen's state line, "Updated on 12/1, 21:57": what goes into it ([dayAndTime], which only the phone can make) is a day and month then a time, so the words before it are
 * the ones that go before a date ("on", "el", "em"), not before a clock time ("at", "a las"): the banca of 01/12/2026 read "Actualizado a las 1/12, 21:57".
 */
class WeatherStateTextTest {
    private fun text(dir: String) =
        Regex("""<string name="weather_state_ok">(.*?)</string>""").find(File("src/main/res/$dir/strings.xml").readText())!!.groupValues[1]

    @Test
    fun `the line has one place for the day and the time, and no word that goes before a clock time`() {
        for (dir in listOf("values", "values-pt", "values-es", "values-hi", "values-it", "values-th", "values-de", "values-fr", "values-in", "values-ko")) {
            assertEquals("$dir: one place", 1, text(dir).split("%1\$s").size - 1)
        }
        assertFalse("not 'a las' before a date", text("values-es").contains("a las"))
        assertFalse("not 'at' before a date", Regex("""\bat\b""").containsMatchIn(text("values")))
        assertEquals("Actualizado el %1\$s", text("values-es"))
        assertEquals("Updated on %1\$s", text("values"))
        assertEquals("Atualizado em %1\$s", text("values-pt"))
    }
}
