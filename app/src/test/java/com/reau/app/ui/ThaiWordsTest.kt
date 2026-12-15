package com.reau.app.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Thai has no spaces between its words (only between clauses), so the screens that measure "the widest word" before they decide a layout (the tiles' one or two columns,
 * the tab rail, the joystick pad's labels) must cut a Thai run where the line breaker cuts it, not count a whole clause as one word. Every other language is split as it was.
 */
class ThaiWordsTest {
    private fun strings(dir: String): Map<String, String> =
        Regex("""<string name="([a-z_0-9]+)">(.*?)</string>""").findAll(File("src/main/res/$dir/strings.xml").readText()).associate { it.groupValues[1] to it.groupValues[2] }

    private fun spaced(text: String) = text.split(Regex("\\s+")).filter { it.isNotEmpty() }

    @Test
    fun `a Thai run is cut into the words of the dictionary, and what is joined again is the same text`() {
        val text = "การตั้งค่าหน้าปัดมอเตอร์ไซค์"
        val words = ShortcutWords.words(text)
        assertTrue("$words", words.size >= 4)
        assertEquals(text, words.joinToString(""))
        // The clauses are still apart at their spaces, and a Latin name inside a Thai clause stays whole.
        assertEquals(listOf("REau"), ShortcutWords.words("REau"))
        assertTrue(ShortcutWords.words("ตั้งค่า Android Auto").containsAll(listOf("Android", "Auto")))
    }

    @Test
    fun `no word of the Thai texts of the shortcuts, the tabs and the joystick pad is longer than a few syllables, so no clause counts as one word`() {
        val s = strings("values-th")
        val names = s.keys.filter { it.startsWith("tile_") || it.startsWith("joystick_") || it.startsWith("action_") || it.startsWith("group_") }
        assertTrue(names.size > 40)
        for (name in names) {
            val value = s.getValue(name)
            val whole = spaced(value).maxOfOrNull { it.length } ?: 0
            val cut = ShortcutWords.words(value).maxOfOrNull { it.length } ?: 0
            assertTrue("$name: '$value' cut word $cut > $whole", cut <= whole)
            assertTrue("$name: '$value' still has a word of $cut letters (the dictionary does not know a loanword, so it stays whole)", cut <= 16)
        }
    }

    @Test
    fun `every other language is split on its spaces exactly as before`() {
        for (dir in listOf("values", "values-pt", "values-es", "values-hi", "values-it")) for ((name, value) in strings(dir)) {
            assertEquals("$dir/$name", spaced(value), ShortcutWords.words(value))
        }
    }

    @Test
    fun `the screens that measure words use the Thai cut`() {
        val tabs = File("src/main/java/com/reau/app/ui/components/Sheets.kt").readText()
        assertTrue("the tab rail", "fun words(text: String) = com.reau.app.ui.ShortcutWords.words(text)" in tabs)
        val pad = File("src/main/java/com/reau/app/ui/components/DPad.kt").readText()
        assertTrue("the pad's label", ".flatMap { com.reau.app.ui.ShortcutWords.thaiWords(it) }" in pad)
        val words = File("src/main/java/com/reau/app/ui/ShortcutWords.kt").readText()
        assertTrue("the tiles", ".filter { it.isNotEmpty() }.flatMap { thaiWords(it) }" in words)
        assertTrue("only a piece with Thai letters is cut", "if (piece.none { it in THAI_LETTERS }) return listOf(piece)" in words)
    }
}
