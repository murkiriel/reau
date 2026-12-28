package com.reau.app.trips

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** The lines of the ride log as [TripLogReader] gives them: each with its place in the file, its time and what it says, a block at a time. */
class TripLogReaderTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun file(text: String): File = tmp.newFile().apply { writeText(text) }

    private fun read(file: File, from: Long = 0, to: Long = Long.MAX_VALUE) = ArrayList<TripLogLine>().also { all -> TripLogReader.read(file, from, to) { all += it } }

    @Test
    fun `a line has its hour, how long after the start it was, and what it says from its tag on`() {
        val (outside, first, late, raw) = read(
            file("08:15:30.123             [ui] REau opened\n08:15:31.000  +     0ms  [aa] [AA] a — b\n23:59:59.999  +12345678ms  [wifi] W: x\n00:00:00.001  ---- projeção ligada: y ----\n"),
        )
        assertEquals(((8 * 60 + 15) * 60 + 30) * 1_000 + 123, outside.hourMs)
        assertNull("outside a projection", outside.sinceMs)
        assertEquals("[ui] REau opened", outside.text)
        assertEquals(0L to "[aa] [AA] a — b", first.sinceMs to first.text)
        assertEquals(12_345_678L to "[wifi] W: x", late.sinceMs to late.text)
        assertEquals(86_399_999, late.hourMs)
        assertNull(raw.sinceMs)
        assertEquals(1 to "---- projeção ligada: y ----", raw.hourMs to raw.text)
    }

    @Test
    fun `the details are not read, but they count for the time`() {
        val lines = read(file("08:15:30.123  +   456ms  [detail] aa rx ch=10\n08:15:30.124  +   457ms  [details] x\n"))
        assertEquals(listOf("", "[details] x"), lines.map { it.text })
        assertEquals(listOf(456L, 457L), lines.map { it.sinceMs })
    }

    @Test
    fun `what has no hour is no line, and spoils none`() {
        val dirt = listOf("", "x", "\tat com.reau.app.Foo", "08:15", "8:15:30.123  [ui] short", "aa:15:30.123  [ui] letters", "08:15:30.12x  [ui] y", "🏍".repeat(9))
        val lines = read(file(dirt.joinToString("\n") + "\n08:15:30.123             [ui] after\n"))
        assertEquals(listOf("[ui] after"), lines.map { it.text })
        for (offset in listOf("  x6", "", "   -", "  4 6")) assertNull("an offset that is no number is not one", read(file("08:15:30.123  +${offset}ms  [ui] y\n")).single().sinceMs)
        assertEquals("the clock was set back to before the start", -3_300_000L, read(file("08:15:30.123  +-3300000ms  [ui] y\n")).single().sinceMs)
    }

    @Test
    fun `the last line is one only when it is whole - REau may be writing it`() {
        val file = file("08:15:30.123             [ui] one\n08:15:31.123             [ui] tw")
        assertEquals(listOf("[ui] one"), read(file).map { it.text })
        file.appendText("o\n")
        assertEquals(listOf("[ui] one", "[ui] two"), read(file).map { it.text })
    }

    /** A log of many blocks, with letters of more than one byte and lines longer than what is kept of one. */
    private fun long() = List(4_000) { i ->
        "08:%02d:%02d.%03d  +%6dms  [ui] nº $i — ".format(i / 60 % 60, i % 60, i % 1_000, i * 250) + if (i % 50 == 0) "é→".repeat(1_500) else "é→".repeat(i % 20)
    }

    @Test
    fun `each line is where the file has it, across the blocks it is read in, however long the ones before`() {
        val texts = long()
        val file = file(texts.joinToString("") { it + "\n" })
        assertTrue(file.length() > 5 * 64 * 1024)
        val lines = read(file)
        assertEquals(texts.size, lines.size)
        var at = 0L
        for ((text, line) in texts.zip(lines)) {
            assertEquals(at, line.at)
            assertEquals("the start of it", text.substringAfter("ms  ").take(300), line.text.take(300))
            at += text.toByteArray().size + 1
        }
    }

    @Test
    fun `only the lines that begin in the stretch asked for`() {
        val file = file(long().joinToString("") { it + "\n" })
        val all = read(file)
        assertEquals(all.subList(1_000, 2_500).map { it.at to it.text }, read(file, all[1_000].at, all[2_500].at).map { it.at to it.text })
        assertEquals("one line, up to the byte after its first", listOf(all[7].at), read(file, all[7].at, all[7].at + 1).map { it.at })
        assertEquals(emptyList<TripLogLine>(), read(file, all[7].at, all[7].at))
    }

    @Test
    fun `it stops at the next block once nobody waits`() {
        val file = file(long().joinToString("") { it + "\n" })
        var asked = 0
        var last = 0L
        TripLogReader.read(file, goOn = { ++asked <= 2 }) { last = it.at }
        assertEquals(3, asked)
        assertTrue("$last", last in 64 * 1024 until 2 * 64 * 1024)
    }
}
