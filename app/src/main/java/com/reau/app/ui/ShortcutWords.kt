package com.reau.app.ui

import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer

/** The words of the main screen's shortcuts, and how wide the widest one is as the tiles draw it ([MainLook.tilesInOneColumn] decides with it). */
object ShortcutWords {
    /** The words of a tile's text, as the line breaker sees them (a break falls on a space); each is measured alone. */
    fun words(text: String): List<String> = text.split(Regex("\\s+")).filter { it.isNotEmpty() }

    /** The width in px, at the tiles' text styles and the system's font scale, of the widest word among the [titles] and the [subtitles]. */
    @Composable
    fun longestPx(titles: List<String>, subtitles: List<String>): Int {
        val measurer = rememberTextMeasurer()
        val base = LocalTextStyle.current
        val titleStyle = base.merge(MaterialTheme.typography.titleMedium)
        val subtitleStyle = base.merge(MaterialTheme.typography.bodySmall)
        fun widest(texts: List<String>, style: TextStyle) =
            texts.flatMap { words(it) }.maxOfOrNull { measurer.measure(it, style, softWrap = false, maxLines = 1).size.width } ?: 0
        return maxOf(widest(titles, titleStyle), widest(subtitles, subtitleStyle))
    }
}
