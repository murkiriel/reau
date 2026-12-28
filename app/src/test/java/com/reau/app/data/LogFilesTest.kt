package com.reau.app.data

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * Privacy: "Ver o registro" inside the app. The log files of the
 * diag folder, newest first, and the end of one of them (a ride file reaches 50 MB), from a whole line.
 */
class LogFilesTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test
    fun `the log files, newest first, without the marks or other files`() {
        val d = tmp.newFolder("diag")
        File(d, "ride-20261001-080000.log").apply { writeText("a"); setLastModified(1_000) }
        File(d, "logcat-20261002-080000.txt").apply { writeText("b"); setLastModified(3_000) }
        File(d, "crash-20261001-090000.txt").apply { writeText("c"); setLastModified(2_000) }
        File(d, "crash-reported").writeText("1")
        File(d, "notes.txt").writeText("x")
        assertEquals(
            listOf("logcat-20261002-080000.txt", "crash-20261001-090000.txt", "ride-20261001-080000.log"),
            LogFiles.list(d).map { it.name },
        )
    }

    @Test
    fun `the entries carry each file's name, time and size, read once, newest first, so the screen draws without touching a file`() {
        val d = tmp.newFolder("diag-entries")
        File(d, "ride-20261001-080000.log").apply { writeText("abc"); setLastModified(1_000) }
        File(d, "crash-20261001-090000.txt").apply { writeText("0123456789"); setLastModified(2_000) }
        File(d, "notes.txt").writeText("x")
        val entries = LogFiles.entries(d)
        assertEquals(listOf("crash-20261001-090000.txt", "ride-20261001-080000.log"), entries.map { it.name })
        assertEquals(listOf(2_000L, 1_000L), entries.map { it.lastModifiedMs })
        assertEquals(listOf(10L, 3L), entries.map { it.lengthBytes })
        assertEquals(LogFiles.list(d), entries.map { it.file })
        // What was read stays as it was read: the file grows afterwards and the entry does not change under the screen.
        entries[1].file.appendText("more")
        assertEquals(3L, entries[1].lengthBytes)
    }

    @Test
    fun `no folder files, or a folder that is not one, is an empty list`() {
        assertEquals(emptyList<LogFiles.Entry>(), LogFiles.entries(tmp.newFolder("empty")))
        assertEquals(emptyList<LogFiles.Entry>(), LogFiles.entries(File(tmp.root, "missing")))
    }

    @Test
    fun `a small file is read whole`() {
        val f = tmp.newFile("ride-a.log").apply { writeText("one\ntwo\n") }
        val tail = LogFiles.tail(f, maxBytes = 1_000)
        assertEquals("one\ntwo\n", tail.text)
        assertEquals(0L, tail.skippedBytes)
    }

    @Test
    fun `a large file is read from its end, starting at a whole line, and says how much was left out`() {
        val lines = (1..1_000).joinToString("") { "line $it of the ride\n" }
        val f = tmp.newFile("ride-b.log").apply { writeText(lines) }
        val tail = LogFiles.tail(f, maxBytes = 500)
        assertTrue("from a whole line: ${tail.text.take(30)}", tail.text.startsWith("line "))
        assertTrue("to the end", tail.text.endsWith("line 1000 of the ride\n"))
        assertTrue("within the bytes asked", tail.text.length <= 500)
        assertEquals(f.length() - tail.text.toByteArray().size, tail.skippedBytes)
    }

    @Test
    fun `accents and other multi-byte characters stay whole`() {
        val f = tmp.newFile("ride-c.log").apply { writeText("projeção ligada\n".repeat(100)) }
        val tail = LogFiles.tail(f, maxBytes = 300)
        assertTrue(tail.text, tail.text.lines().filter { it.isNotEmpty() }.all { it == "projeção ligada" })
    }

    /** Where the line [number] of [file], from 1 on, begins. */
    private fun spot(file: File, number: Int) = LogFiles.Spot(file, file.readLines().take(number - 1).sumOf { it.toByteArray().size + 1L })

    @Test
    fun `around a line, whole lines - more of what came after it than before it - within the bytes asked`() {
        val f = tmp.newFile("ride-d.log").apply { writeText((1..1_000).joinToString("") { "linha nº $it da viagem\n" }) }
        val around = LogFiles.around(spot(f, 500), maxBytes = 1_000)
        assertEquals("linha nº 500 da viagem", around.line)
        assertTrue("from a whole line: ${around.before.take(30)}", around.before.startsWith("linha nº 49"))
        assertTrue("up to the line", around.before.endsWith("linha nº 499 da viagem\n"))
        assertTrue(around.after, around.after.startsWith("linha nº 501 da viagem\n") && around.after.endsWith("da viagem"))
        val (before, after) = listOf(around.before, around.after).map { it.toByteArray().size }
        assertTrue("$before $after", before in 200..250 && after in 650..750)
    }

    @Test
    fun `around a line near the start or the end of its file there is what there is`() {
        val f = tmp.newFile("ride-e.log").apply { writeText("one\ntwo\nthree\n") }
        fun around(line: Int, maxBytes: Int = 1_000) = LogFiles.around(spot(f, line), maxBytes).let { listOf(it.before, it.line, it.after) }
        assertEquals(listOf("", "one", "two\nthree\n"), around(1))
        assertEquals(listOf("one\n", "two", "three\n"), around(2))
        assertEquals(listOf("one\ntwo\n", "three", ""), around(3))
        f.appendText("being wri")
        assertEquals("the last one, not whole yet", listOf("one\ntwo\nthree\n", "being wri", ""), around(4))
        assertEquals("a line longer than all that is read of it", listOf("", "th", ""), around(3, maxBytes = 2))
        assertTrue("the file is another now", runCatching { LogFiles.around(LogFiles.Spot(f, 9_999), 100) }.isFailure)
    }
}
