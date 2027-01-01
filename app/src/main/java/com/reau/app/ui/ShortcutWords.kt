package com.reau.app.ui

import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
import java.util.Locale

/** The words of the main screen's shortcuts, and how wide the widest one is as the tiles draw it ([MainLook.tilesInOneColumn] decides with it). */
object ShortcutWords {
    /**
     * The words of a tile's text, as the line breaker sees them (a break falls on a space); each is measured alone. Thai is written without spaces between its words
     * (only between clauses), so a Thai run is cut where the system's dictionary cuts it ([thaiWords]): measured whole, a clause would count as one enormous word, and the
     * screens would decide for the widest room (one column, the smallest font) over a word that the line breaker never has to cut.
     */
    fun words(text: String): List<String> = text.split(Regex("\\s+")).filter { it.isNotEmpty() }.flatMap { thaiWords(it) }

    /** [piece] (no space in it) as it is, or, when it has Thai letters, cut in the words the dictionary of the Thai locale finds (every other language is left as it was). */
    fun thaiWords(piece: String): List<String> {
        if (piece.none { it in THAI_LETTERS }) return listOf(piece)
        val breaks = java.text.BreakIterator.getWordInstance(Locale.forLanguageTag("th"))
        breaks.setText(piece)
        val words = mutableListOf<String>()
        var start = breaks.first()
        var end = breaks.next()
        while (end != java.text.BreakIterator.DONE) {
            if (end > start) words += piece.substring(start, end)
            start = end
            end = breaks.next()
        }
        return words
    }

    private val THAI_LETTERS = '\u0E01'..'\u0E5B'

    /**
     * The width of the widest word among some texts, at one style, with every word measured only once for as long as this object lives. The profile of the cold start of 10/12/2026 showed
     * the main screen measuring about thirty words four times in 2.5 s (the first look and three recompositions, 350 ms in a debug build), because the text measurer's own cache holds
     * 8 entries and each pass started over. What the width of a word depends on (the style, the density with the font scale, the locale) is the key of the object's `remember`
     * ([longestPx]), so a change of any of them starts a new one; here only the word is the key. The words that change later (the weather, the permissions' count) cost only themselves.
     */
    internal class WordWidths(private val measure: (String) -> Int) {
        private val widths = HashMap<String, Int>()

        /** The widest of the words of [texts], 0 when there is none. */
        fun widest(texts: List<String>): Int {
            // The words seen here since the last clearing: the weather's and the SSID's words come and go, so the memory is kept to a size a main screen never reaches.
            if (widths.size > MAX_WORDS) widths.clear()
            var widest = 0
            for (text in texts) for (word in words(text)) widest = maxOf(widest, widths.getOrPut(word) { measure(word) })
            return widest
        }

        private companion object {
            const val MAX_WORDS = 256
        }
    }

    /** The [texts] whose words say how many shortcuts go to a line: all but the motorcycle's [nickname], which its tile cuts with an ellipsis whatever its length. */
    fun measured(texts: List<String>, nickname: String?): List<String> = texts.filterNot { it == nickname }

    /** The width in px, at the tiles' text styles and the system's font scale, of the widest word among the [titles] and the [subtitles]. */
    @Composable
    fun longestPx(titles: List<String>, subtitles: List<String>): Int {
        val measurer = rememberTextMeasurer()
        val base = LocalTextStyle.current
        val titleStyle = base.merge(MaterialTheme.typography.titleMedium)
        val subtitleStyle = base.merge(MaterialTheme.typography.bodySmall)
        val density = LocalDensity.current
        val locales = LocalConfiguration.current.locales.toLanguageTags()
        val titleWidths = remember(measurer, titleStyle, density, locales) {
            WordWidths { measurer.measure(it, titleStyle, softWrap = false, maxLines = 1).size.width }
        }
        val subtitleWidths = remember(measurer, subtitleStyle, density, locales) {
            WordWidths { measurer.measure(it, subtitleStyle, softWrap = false, maxLines = 1).size.width }
        }
        return maxOf(titleWidths.widest(titles), subtitleWidths.widest(subtitles))
    }
}
