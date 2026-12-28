package com.reau.app.ui

import com.reau.app.data.LogFiles
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The part of a log around a line. There is no Compose on the JVM here, so of the screen it is the source that is read; the phone's own test is LogAroundScreenTest. */
class LogAroundTest {
    private val screen = File("src/main/java/com/reau/app/ui/LogAround.kt").readText()

    private fun lines(from: Int, to: Int) = (from..to).joinToString("") { "line $it\n" }

    @Test
    fun `the line is an item by itself, with what came before and after it in blocks`() {
        val part = LogPart(LogFiles.Around(lines(1, 45), "line 46", lines(47, 90)))
        assertEquals("line 46", part.items[part.line])
        assertEquals("the blocks before it", LogLines.items(lines(1, 45)), part.items.take(part.line))
        assertEquals("nothing is lost, and nothing comes twice", (1..90).map { "line $it" }, part.items.joinToString("\n").lines())
    }

    @Test
    fun `a line at the top of its file, or at the end, is still one item`() {
        val first = LogPart(LogFiles.Around("", "line 1", lines(2, 3)))
        assertEquals(0 to listOf("line 1", "line 2\nline 3"), first.line to first.items)
        val last = LogPart(LogFiles.Around(lines(1, 2), "line 3", ""))
        assertEquals(1 to listOf("line 1\nline 2", "line 3"), last.line to last.items)
        assertEquals(listOf("the only one"), LogPart(LogFiles.Around("", "the only one", "")).items)
    }

    @Test
    fun `it is read and cut off the main thread, once, and drawn as a lazy list that opens at the line`() {
        assertTrue("(null, spot) {\n        value = withContext(Dispatchers.IO) { runCatching { LogPart(LogFiles.around(spot, PART_BYTES)) } }\n" in screen)
        assertEquals("nothing else touches the file", 1, Regex("""LogFiles\.(around|tail|entries|list)\(""").findAll(screen).count())
        assertTrue("LaunchedEffect(part) { if (part != null) list.scrollToItem(part.line, -above) }" in screen)
        assertTrue("LazyColumn(state = list," in screen && "itemsIndexed(part.items," in screen)
        assertFalse("the list scrolls itself", "verticalScroll" in screen)
        assertTrue("only that line is framed", "if (index == part.line) framed else Modifier" in screen)
        assertTrue("as much as the end of a file has", "private const val PART_BYTES = 256 * 1024" in screen && "private const val TAIL_BYTES = 256 * 1024" in File("src/main/java/com/reau/app/ui/LogViewerScreen.kt").readText())
    }

    @Test
    fun `with no line asked for, the viewer is the one it was`() {
        val viewer = File("src/main/java/com/reau/app/ui/LogViewerScreen.kt").readText()
        assertTrue("fun LogViewerScreen(dir: File?, onBack: () -> Unit, spot: LogFiles.Spot? = null, onShare: () -> Unit = {}) {" in viewer)
        assertTrue("if (spot != null) LogAround(spot) else if (file == null) FileList(dir) { open = it } else FileEnd(file)" in viewer)
        assertTrue("stringResource(if (spot == null) title else R.string.log_viewer_part_title)" in viewer)
        assertTrue("val title = if (open == null) R.string.log_viewer_title else R.string.log_viewer_end_title" in viewer)
        val opened = File("src/main/java/com/reau/app").walkTopDown().filter { it.extension == "kt" }.flatMap { it.readLines() }.map { it.trim() }.filter { "LogViewerScreen(" in it && !it.startsWith("fun ") }.toList()
        assertEquals("a line is asked for by the trips alone", 1, opened.count { "spot" in it })
        assertEquals("$opened", 2, opened.size)
    }
}
