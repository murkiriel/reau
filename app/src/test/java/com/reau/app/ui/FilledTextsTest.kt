package com.reau.app.ui

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** A text with fields to fill in (%1$s, %d) is read with what goes in them; read without it, the screen shows the fields themselves. */
class FilledTextsTest {

    private val field = Regex("""%(\d+\$)?[-#+0,(]*\d*(\.\d+)?[sdfxcb]""")

    /** The names of the `<string>` or `<plurals>` that have a field in any language. */
    private fun filled(tag: String): Set<String> {
        val entry = Regex("""<$tag name="(\w+)"[^>]*>(.*?)</$tag>""", RegexOption.DOT_MATCHES_ALL)
        val files = File("src/main/res").listFiles { dir -> dir.name.startsWith("values") }.orEmpty().flatMap { it.listFiles().orEmpty().toList() }
        return files.flatMap { file -> entry.findAll(file.readText()).toList() }
            .filter { field.containsMatchIn(it.groupValues[2].replace("%%", "")) }
            .map { it.groupValues[1] }.toSet()
    }

    /** What is between the parentheses that open just before [from], cut at its own commas. */
    private fun arguments(source: String, from: Int): List<String> {
        val found = mutableListOf(StringBuilder())
        var depth = 1
        var i = from
        while (depth > 0) {
            val c = source[i++]
            if (c in "([{") depth++ else if (c in ")]}") depth--
            if (depth == 1 && c == ',') found += StringBuilder() else if (depth > 0) found.last().append(c)
        }
        return found.map { it.toString().trim() }.filter { it.isNotEmpty() }
    }

    /** Each read by one of [calls] that is given [alone] arguments, the name and nothing to fill it with, of one of the [names] of [kind]. */
    private fun bare(calls: String, alone: Int, kind: String, names: Set<String>): Pair<Int, List<String>> {
        val call = Regex("""\b($calls)\(""")
        val named = Regex("""R\.$kind\.(\w+)""")
        var seen = 0
        val found = File("src/main/java/com/reau/app/ui").walk().filter { it.extension == "kt" }.flatMap { file ->
            val source = file.readText()
            call.findAll(source).flatMap { match ->
                seen++
                val given = arguments(source, match.range.last + 1)
                if (given.size != alone) emptyList() else named.findAll(given.first()).map { it.groupValues[1] }.filter { it in names }.map { "${file.name}: $it" }.toList()
            }.toList()
        }.toList()
        return seen to found
    }

    @Test
    fun `no screen reads a text with fields without what fills them`() {
        val (seen, found) = bare("stringResource|getString|getText", 1, "string", filled("string"))
        assertTrue("the screens were read", seen > 500)
        // Read as a pattern and filled in when the message is shown.
        assertEquals(listOf("JoystickScreen.kt: joystick_profile_applied"), found)
    }

    @Test
    fun `nor a counted one with the count alone`() {
        val (seen, found) = bare("pluralStringResource|getQuantityString", 2, "plurals", filled("plurals"))
        assertTrue("the screens were read", seen > 0)
        assertEquals(emptyList<String>(), found)
    }
}
