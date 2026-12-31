package com.reau.app.trips

import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The names of the GPX files of a zip: whatever the rider calls a trip, the file stays where it is extracted and takes no other's place. */
class TripFileNamesTest {
    private val names = TripFileNames()

    private fun of(name: String, startMs: Long = NOON, offsetMin: Int = -180) = names.of(name, startMs, offsetMin)

    @Test
    fun `the name of the trip and the day and hour it began, by the clock of where it was`() {
        assertEquals("Trabalho 2026-03-21 12h00.gpx", of("Trabalho"))
        assertEquals("2026-03-21 16h00.gpx", of("", offsetMin = 60))
        assertEquals("no clock of a damaged file breaks it", "2026-03-22 09h00.gpx", of("", offsetMin = 100_000))
    }

    @Test
    fun `no name leaves the folder, hides the file or has what a system refuses`() {
        assertEquals("etc passwd 2026-03-21 12h00.gpx", of("../../etc/passwd"))
        assertEquals("C a b c d e 2026-03-21 12h00.gpx", of("C:\\a*b?c\"d<e>|"))
        assertEquals("oculto 2026-03-21 12h00.gpx", of(" .oculto. "))
        assertEquals("a b c 2026-03-21 12h00.gpx", of("a\u0000b\n\tc"))
        assertEquals("abc 2026-03-21 12h00 (2).gpx", of("a\u202Eb\u200Bc").also { of("abc") }.let { of("abc") })
        assertEquals("2026-03-21 12h00.gpx", of("..."))
    }

    @Test
    fun `emoji stay, also alone and also made of several`() {
        assertEquals("\uD83C\uDFCD\uFE0F 2026-03-21 12h00.gpx", of("\uD83C\uDFCD\uFE0F"))
        val family = "\uD83D\uDC68\u200D\uD83D\uDC69"
        assertEquals("$family 2026-03-21 12h00.gpx", of(family))
    }

    @Test
    fun `a long one is cut between its letters, to fit a file system`() {
        for (name in listOf("x".repeat(500), "ã".repeat(500), "\uD83C\uDFCD".repeat(200))) {
            val file = TripFileNames().of(name, NOON, -180)
            assertTrue(file, file.toByteArray().size <= 200 && file.endsWith(" 2026-03-21 12h00.gpx"))
            assertTrue("no half of a letter", file.toByteArray().toString(Charsets.UTF_8) == file)
        }
    }

    @Test
    fun `two the same, also but for capitals, are two files`() {
        val both = listOf(of("Serra"), of("Serra"), of("SERRA"), of("serra"))
        assertEquals(4, both.map { it.lowercase(Locale.ROOT) }.toSet().size)
        assertEquals("Serra 2026-03-21 12h00 (2).gpx", both[1])
    }

    private companion object {
        /** 2026-03-21, 12:00 three hours behind UTC. */
        const val NOON = 1_774_105_200_000L
    }
}
