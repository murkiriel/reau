package com.reau.app.trips

import java.io.File

/**
 * A line of the ride log: the byte of its file where it begins, the hour it was written at, by the clock of the phone ([hourMs], from midnight), how long after the projection's start that was ([sinceMs], null outside
 * one), and what it says from its tag on. The [text] of a line of "detail" is empty.
 */
internal class TripLogLine(val at: Long, val hourMs: Int, val sinceMs: Long?, val text: String)

/** Reads the ride log a block at a time: a file of it may have 50 MB, and REau may be projecting meanwhile. */
internal object TripLogReader {
    private const val BLOCK = 64 * 1024

    /** Gives [each] the lines of [file] that begin from the byte [from] up to the byte [to], in order, until [goOn], asked at each block, says no. What has no hour in front of it, or no end yet, is no line. */
    fun read(file: File, from: Long = 0, to: Long = Long.MAX_VALUE, goOn: () -> Boolean = { true }, each: (TripLogLine) -> Unit) {
        val lines = TripLogLines(from, to, each)
        val block = ByteArray(BLOCK)
        file.inputStream().use { input ->
            input.channel.position(from)
            while (goOn()) {
                val had = input.read(block)
                if (had < 0 || !lines.take(block, had)) return
            }
        }
    }
}

/** Cuts what is read into lines. Nine in ten are of "detail", one for each frame and packet: no text is made of them. */
private class TripLogLines(private var at: Long, private val to: Long, private val each: (TripLogLine) -> Unit) {
    private val kept = ByteArray(MOST)
    private var length = 0

    /** The next [had] bytes; false once the last line wanted is past. */
    fun take(block: ByteArray, had: Int): Boolean {
        for (i in 0 until had) {
            if (at >= to) return false
            if (block[i] == NEWLINE) {
                line()?.let(each)
                at += length + 1
                length = 0
            } else {
                if (length < MOST) kept[length] = block[i]
                length++
            }
        }
        return true
    }

    /** "08:15:30.123  +   456ms  [tag] what it says"; outside a projection there are spaces in place of the offset. */
    private fun line(): TripLogLine? {
        val end = minOf(length, MOST)
        val hourMs = if (end > HOUR) hour() else NONE
        if (hourMs < 0) return null
        var text = HOUR
        while (text < end && kept[text] == SPACE) text++
        var since = NONE
        if (text < end && kept[text] == PLUS) {
            val from = text + 1
            while (text < end && kept[text] != UNIT) text++
            // "+-12345ms" when the clock was set back to before the start.
            since = number(from, text)
            text += OFFSET_END
        }
        val said = if (text >= end || isDetail(text)) "" else String(kept, text, end - text, Charsets.UTF_8)
        return TripLogLine(at, hourMs.toInt(), since.takeIf { it != NONE }, said)
    }

    private fun isDetail(from: Int) = DETAIL.indices.all { from + it < MOST && kept[from + it] == DETAIL[it] }

    private fun hour(): Long {
        val hours = number(0, 2)
        val minutes = number(3, 5)
        val seconds = number(6, 8)
        val millis = number(9, HOUR)
        return if (minOf(minOf(hours, minutes), minOf(seconds, millis)) < 0) NONE else ((hours * 60 + minutes) * 60 + seconds) * 1_000 + millis
    }

    /** The number from [from] up to [to], with the spaces before it; [NONE] when there is anything else, or nothing. */
    private fun number(from: Int, to: Int): Long {
        val first = (from until to).firstOrNull { kept[it] != SPACE && kept[it] != MINUS } ?: return NONE
        var sum = 0L
        for (i in first until to) {
            val digit = kept[i] - ZERO
            if (digit !in 0..9) return NONE
            sum = sum * 10 + digit
        }
        return if (first > from && kept[first - 1] == MINUS) -sum else sum
    }

    private companion object {
        /** What is kept of a line: all that is looked for is near its start. */
        const val MOST = 1_000

        /** The length of "08:15:30.123". */
        const val HOUR = 12

        /** The length of "ms  ", between the offset and the tag. */
        const val OFFSET_END = 4

        /** No number there. */
        const val NONE = Long.MIN_VALUE
        const val NEWLINE = '\n'.code.toByte()
        const val SPACE = ' '.code.toByte()
        const val PLUS = '+'.code.toByte()
        const val MINUS = '-'.code.toByte()
        const val UNIT = 'm'.code.toByte()
        const val ZERO = '0'.code.toByte()
        val DETAIL = "[detail]".toByteArray()
    }
}
