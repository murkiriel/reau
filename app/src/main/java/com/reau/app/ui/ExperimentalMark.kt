package com.reau.app.ui

/**
 * Every setting that is "experimental" (in Hindi "prayogik", written as \\u escapes in the pattern; in Italian "sperimentale"; in Thai "thodlong", written as \\u escapes in the pattern; in German "experimentell", in French "expérimental", in Indonesian "eksperimental", in Korean "silheom", written as \\u escapes in the pattern) or "de teste" has its letters in red, to say it is not yet the app's standard
 * and may be removed. A row is marked by what its own title and line say: writing "Experimental" or "(teste)" in the
 * text is all it takes for a new experiment to turn red.
 */
object ExperimentalMark {
    /**
     * "experimental", "teste", the Hindi "prayogik" (26/11/2026: the options of 0.4.0 not yet tried on the bike are marked in four languages) the Italian "sperimentale", the Thai "thodlong", the German "experimentell" (and "experimentelle" for a feminine title), the French "expérimental" (and "expérimentale", "expérimentaux") the Indonesian "eksperimental" and the Korean "silheom" (the noun, as the titles write it in brackets: with a particle or a suffix after it, it is another word and is not marked). A plain `\b` cannot
     * be used: the Devanagari vowel signs are combining marks (\p{M}), not word characters, so `\b` would cut that word in the middle of a syllable or
     * miss it next to a sign. The word must instead stand between characters that are not a letter, a mark, a digit or an underscore, which keeps "Testes"
     * (plural, a section's line) unmarked as before. Thai has no spaces between words, so there the word is marked only when it stands alone, between spaces or brackets, as the titles write it "(ทดลอง)".
     */
    private val WORDS = Regex(
        """(?<![\p{L}\p{M}\p{N}_])(experimental|sperimentale|experimentell|experimentelle|""" +
            """expérimental|expérimentale|expérimentaux|eksperimental|teste|\u092A\u094D\u0930\u093E\u092F\u094B\u0917\u093F\u0915""" +
            """|\u0E17\u0E14\u0E25\u0E2D\u0E07|\uC2E4\uD5D8)(?![\p{L}\p{M}\p{N}_])""",
        RegexOption.IGNORE_CASE,
    )

    /** Whether any of [texts] (a row's title, its line) says experimental or test. */
    fun marks(vararg texts: String?): Boolean = texts.any { it != null && WORDS.containsMatchIn(it) }
}
