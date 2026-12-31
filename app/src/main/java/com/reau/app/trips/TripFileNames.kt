package com.reau.app.trips

import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * The names of the GPX files inside one zip, "Trabalho 2026-12-29 07h10.gpx": what the rider calls the trip and the day and hour it began, or those alone. No name leaves the folder it is extracted to, has a mark that
 * some system refuses, is too long for a file system, or is that of another file of the same zip, also where capitals count for nothing.
 */
internal class TripFileNames {
    private val taken = HashSet<String>()

    /** The name for the file of the trip called [name] (which may be empty) that began at [startMs], by a clock [offsetMin] ahead of UTC; of one that is not [timed], with the day alone. */
    fun of(name: String, startMs: Long, offsetMin: Int, timed: Boolean = true): String {
        val clock = ZoneOffset.ofTotalSeconds(offsetMin.coerceIn(-MOST_OFFSET, MOST_OFFSET) * SECONDS)
        val began = (if (timed) DAY_AND_HOUR else DateTimeFormatter.ISO_LOCAL_DATE).format(Instant.ofEpochMilli(startMs).atOffset(clock))
        val base = listOf(clean(name), began).filter { it.isNotEmpty() }.joinToString(" ")
        var file = "$base$EXTENSION"
        var other = 2
        while (!taken.add(file.lowercase(Locale.ROOT))) file = "$base (${other++})$EXTENSION"
        return file
    }

    private fun clean(name: String): String {
        val kept = StringBuilder()
        var bytes = 0
        for (code in name.codePoints()) {
            val mark = if (isRefused(code)) ' '.code else code
            bytes += String(Character.toChars(mark)).toByteArray().size
            if (bytes > MOST_BYTES) break
            kept.appendCodePoint(mark)
        }
        // A dot or a blank at either end hides a file, names the folder above, or is dropped by some system.
        return kept.toString().replace(BLANKS, " ").trim(' ', '.')
    }

    private fun isRefused(code: Int): Boolean = when {
        code < ' '.code || code in REFUSED || Character.isISOControl(code) || Character.isWhitespace(code) -> true
        // The joiner of an emoji made of several stays; the marks that turn the reading of a name around go.
        Character.getType(code) == Character.FORMAT.toInt() -> code != JOINER
        else -> Character.getType(code) == Character.SURROGATE.toInt()
    }

    private companion object {
        const val EXTENSION = ".gpx"

        /** A name may take 255 bytes on a file system: the day, the hour and the rest fit after this. */
        const val MOST_BYTES = 120
        const val MOST_OFFSET = 18 * 60
        const val SECONDS = 60
        const val JOINER = 0x200D
        val REFUSED = "\\/:*?\"<>|".map { it.code }.toSet()
        val BLANKS = Regex(""" +""")
        val DAY_AND_HOUR: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH'h'mm", Locale.ROOT)
    }
}
