package com.reau.app.ui

import com.reau.app.ui.theme.REauDark
import com.reau.app.ui.theme.REauLight
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Ouro is only a fill in the light theme: a button that is a word alone says its colour, and a progress bar has no lilac of Android's under it. */
class GoldWordTest {
    private val ui = File(File("src").takeIf { it.isDirectory } ?: File("app/src"), "main/java/com/reau/app/ui")

    @Test
    fun `a button that is a word alone has a colour of its own`() {
        val bare = ui.walk().filter { it.extension == "kt" }.flatMap { file ->
            val text = file.readText()
            Regex("""(?<![A-Za-z"])TextButton\(""").findAll(text).map { file.name to text.substring(it.range.first, minOf(text.length, it.range.first + REACH)) }
        }.toList()
        assertTrue("the buttons are found", bare.size > 15)
        assertEquals(emptyList<String>(), bare.filterNot { (_, near) -> "color = " in near.substringAfter(" Text(").substringBefore("\n") }.map { it.first })
        assertTrue("REauDark.current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface" in File(ui, "components/Sheets.kt").readText())
    }

    @Test
    fun `the track of a progress bar is one of REau's colours`() {
        val android = androidx.compose.material3.lightColorScheme().secondaryContainer
        for (scheme in listOf(REauDark, REauLight)) {
            assertNotEquals(android, scheme.secondaryContainer)
            assertTrue("warm, not lilac", scheme.secondaryContainer.red > scheme.secondaryContainer.blue)
        }
    }

    @Test
    fun `the two buttons go one over the other only where the longer word would break`() {
        assertFalse("a common phone", outStacked(369f, 1f))
        assertFalse("a common phone, large letters", outStacked(369f, 1.3f))
        assertTrue("the largest letters", outStacked(369f, 1.8f))
        assertFalse("a small phone", outStacked(278f, 1f))
        assertTrue("a small phone, large letters", outStacked(278f, 1.3f))
    }

    private companion object {
        const val REACH = 420
    }
}
