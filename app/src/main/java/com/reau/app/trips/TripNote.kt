package com.reau.app.trips

/** What the rider calls a trip ([name], in one line) and wrote of it ([text]). They are the rider's own words: no text of this class has them. */
internal data class TripNote(val name: String = "", val text: String = "") {
    val isEmpty: Boolean get() = name.isEmpty() && text.isEmpty()

    /** As it is kept: the name is the first line, and the note all that comes after it. */
    fun content(): String = "$name\n$text"

    override fun toString(): String = "TripNote"

    companion object {
        /** Enough for a short sentence, and still no more than two lines of the list. */
        const val NAME_MOST = 60
        const val TEXT_MOST = 1_000
        private val BLANKS = Regex("""\s+""")

        /** What was typed in the two fields as it is kept: with no blanks around either and none of the characters that show nothing, the name in one line, and neither longer than it may be. */
        fun of(name: String, text: String): TripNote = TripNote(
            cut(seen(name.replace(BLANKS, " ")).trim(), NAME_MOST).trim(),
            cut(seen(text.replace("\r\n", "\n").replace('\t', ' ')).trim(), TEXT_MOST).trim(),
        )

        /** What a trip made of two is called and has written of it: all that both had, once when it is the same. */
        fun both(first: TripNote?, second: TripNote?): TripNote {
            fun all(by: String, words: (TripNote) -> String) = listOfNotNull(first, second).map(words).filter { it.isNotEmpty() }.distinct().joinToString(by)
            return of(all(" + ") { it.name }, all("\n") { it.text })
        }

        fun read(content: String): TripNote = of(content.substringBefore('\n'), content.substringAfter('\n', ""))

        /** The first [most] characters of [text], or one fewer where the last would be half of a pair, as an emoji is. */
        fun cut(text: String, most: Int): String = if (text.length <= most) text else text.take(if (text[most - 1].isHighSurrogate()) most - 1 else most)

        private fun seen(text: String): String = text.filter { it == '\n' || !it.isISOControl() }
    }
}
