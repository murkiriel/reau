package com.reau.app.ui

import java.text.BreakIterator
import java.util.Locale

/** Breaks the texts of a [TripCard] into lines as [locale] does, and keeps what came of each in [kept]. */
internal class TripBreaks(private val locale: Locale, private val kept: HashMap<String, TripLines>) {
    /** [text] in up to [most] lines of [wide] pixels, broken between words; what does not fit ends in "…". */
    fun lines(brush: TripBrush, text: String, type: TripType, wide: Float, most: Int = 2): List<String> =
        kept.getOrPut("$type $most $wide $text") { TripLines(broken(brush, text, type, wide, most)) }.lines

    private fun broken(brush: TripBrush, text: String, type: TripType, wide: Float, most: Int): List<String> {
        val lines = ArrayList<String>()
        var rest = text
        while (lines.size < most - 1 && brush.width(rest, type) > wide) {
            val at = breakOf(rest, BreakIterator.getLineInstance(locale)) { brush.width(it.trimEnd(), type) <= wide } ?: break
            lines += rest.take(at).trimEnd()
            rest = rest.drop(at)
        }
        if (brush.width(rest, type) > wide) {
            val at = breakOf(rest, BreakIterator.getCharacterInstance(locale)) { brush.width("${it.trimEnd()}…", type) <= wide } ?: 0
            rest = "${rest.take(at).trimEnd()}…"
        }
        return lines + rest
    }

    /** The last place where [text] may be broken with what is before it still fitting; null when there is none. */
    private fun breakOf(text: String, breaks: BreakIterator, fits: (String) -> Boolean): Int? {
        breaks.setText(text)
        return generateSequence(breaks.first()) { breaks.next().takeIf { it != BreakIterator.DONE } }.drop(1).takeWhile { fits(text.take(it)) }.lastOrNull()
    }
}
