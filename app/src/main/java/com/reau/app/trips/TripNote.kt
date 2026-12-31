package com.reau.app.trips

import kotlin.math.max

/** What the rider calls a trip ([name], in one line) and wrote of it ([text]). They are the rider's own words: no text of this class has them. */
internal data class TripNote(val name: String = "", val text: String = "") {
    val isEmpty: Boolean get() = name.isEmpty() && text.isEmpty()

    /** How long each of the two may get where it is typed: enough for a trip or, in one made of two that had more together, as long as it is already. */
    val nameMost: Int get() = max(NAME_MOST, name.length)
    val textMost: Int get() = max(TEXT_MOST, text.length)

    /** Whether it can be kept ([TripNotes]) and brought back from a copy ([TripCopy]): it is no longer than those of some twenty trips together. */
    val fits: Boolean get() = name.length <= NAME_KEPT && text.length <= TEXT_KEPT

    /** This one, with what [under] has where it has nothing: the name and the note each on its own. */
    fun over(under: TripNote): TripNote = TripNote(name.ifEmpty { under.name }, text.ifEmpty { under.text })

    /** As it is kept: the name is the first line, and the note all that comes after it. */
    fun content(): String = "$name\n$text"

    override fun toString(): String = "TripNote"

    companion object {
        /** What can be typed: enough for a short sentence, and still no more than two lines of the list. */
        const val NAME_MOST = 60
        const val TEXT_MOST = 1_000
        private const val NAME_KEPT = 1_500
        private const val TEXT_KEPT = 20_000

        /** What a file with one that [fits] takes at the most, at three bytes for a character. */
        const val BYTES_KEPT = 64 * 1024
        private val BLANKS = Regex("""\s+""")

        /** What was typed in the two fields as it is kept: with no blanks around either and none of the characters that show nothing, the name in one line. Nothing else of it goes, however long it is: it is the rider's. */
        fun of(name: String, text: String): TripNote = TripNote(
            seen(name.replace(BLANKS, " ")).trim(),
            seen(text.replace("\r\n", "\n").replace('\t', ' ')).trim(),
        )

        /** What a trip made of two is called and has written of it: all that both had, once when it is the same. */
        fun both(first: TripNote?, second: TripNote?): TripNote {
            fun all(by: String, words: (TripNote) -> String) = listOfNotNull(first, second).map(words).filter { it.isNotEmpty() }.distinct().joinToString(by)
            return of(all(" + ") { it.name }, all("\n") { it.text })
        }

        fun read(content: String): TripNote = of(content.substringBefore('\n'), content.substringAfter('\n', ""))

        /** What a field that had [was] has once [now] is typed, with room for [most] characters: what does not fit is left out where it was typed, and nothing that was there falls off the end for it. */
        fun typed(was: String, now: String, most: Int): String {
            if (now.length <= most) return now
            val before = was.commonPrefixWith(now)
            val after = was.drop(before.length).commonSuffixWith(now.drop(before.length))
            val new = now.substring(before.length, now.length - after.length)
            return before + cut(new, max(0, most - before.length - after.length)) + after
        }

        /** The first [most] characters of [text], or one fewer where the last would be half of a pair, as an emoji is. */
        fun cut(text: String, most: Int): String =
            if (text.length <= most) text else text.take(if (most > 0 && text[most - 1].isHighSurrogate()) most - 1 else most)

        private fun seen(text: String): String = text.filter { it == '\n' || !it.isISOControl() }
    }
}
