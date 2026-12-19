package com.reau.app.settings

import android.content.Context
import android.content.SharedPreferences
import androidx.annotation.StringRes
import androidx.core.content.edit
import com.reau.app.R

/**
 * The terms of use: their version, the text in each language that has one (assets/terms/) and what a screen needs to draw it.
 * The same text is the file TERMS_OF_USE.pt-br.md (and TERMS_OF_USE.md, .es.md, .it.md, .de.md, .fr.md, .hi.md, .th.md, .id.md, .ko.md) at the root of the repository (TermsTest holds them
 * together). A new version asks the rider to accept again: raise [VERSION] together with the "Versão N" and "Version N" lines of the texts.
 * A language that gets its terms is one file in assets/terms/, its four button words in strings.xml and one line in [TEXTS]. The Hindi, the Thai, the German, the French, the Indonesian and the Korean
 * texts were not read by a native speaker yet.
 */
object Terms {
    const val VERSION = 4

    /** What the screen needs of one language of the terms: its asset and the words of its buttons (each in the language of the text, not the app's). */
    class TermsText(
        val asset: String,
        @param:StringRes val decline: Int,
        @param:StringRes val accept: Int,
        @param:StringRes val scroll: Int,
        @param:StringRes val scrolling: Int,
    )

    /** The languages that have their terms, in the order the list offers them. */
    val TEXTS: Map<AppLanguage, TermsText> = linkedMapOf(
        AppLanguage.PT to TermsText(
            "terms/termos.pt.md",
            R.string.terms_decline_pt, R.string.terms_accept_pt, R.string.terms_scroll_pt, R.string.terms_scrolling_pt,
        ),
        AppLanguage.EN to TermsText(
            "terms/terms.en.md",
            R.string.terms_decline_en, R.string.terms_accept_en, R.string.terms_scroll_en, R.string.terms_scrolling_en,
        ),
        AppLanguage.ES to TermsText(
            "terms/terminos.es.md",
            R.string.terms_decline_es, R.string.terms_accept_es, R.string.terms_scroll_es, R.string.terms_scrolling_es,
        ),
        AppLanguage.IT to TermsText(
            "terms/termini.it.md",
            R.string.terms_decline_it, R.string.terms_accept_it, R.string.terms_scroll_it, R.string.terms_scrolling_it,
        ),
        AppLanguage.DE to TermsText(
            "terms/bedingungen.de.md",
            R.string.terms_decline_de, R.string.terms_accept_de, R.string.terms_scroll_de, R.string.terms_scrolling_de,
        ),
        AppLanguage.FR to TermsText(
            "terms/conditions.fr.md",
            R.string.terms_decline_fr, R.string.terms_accept_fr, R.string.terms_scroll_fr, R.string.terms_scrolling_fr,
        ),
        AppLanguage.HI to TermsText(
            "terms/sharten.hi.md",
            R.string.terms_decline_hi, R.string.terms_accept_hi, R.string.terms_scroll_hi, R.string.terms_scrolling_hi,
        ),
        AppLanguage.TH to TermsText(
            "terms/khokamnot.th.md",
            R.string.terms_decline_th, R.string.terms_accept_th, R.string.terms_scroll_th, R.string.terms_scrolling_th,
        ),
        AppLanguage.ID to TermsText(
            "terms/ketentuan.id.md",
            R.string.terms_decline_id, R.string.terms_accept_id, R.string.terms_scroll_id, R.string.terms_scrolling_id,
        ),
        AppLanguage.KO to TermsText(
            "terms/yakgwan.ko.md",
            R.string.terms_decline_ko, R.string.terms_accept_ko, R.string.terms_scroll_ko, R.string.terms_scrolling_ko,
        ),
    )

    /** The text of a language that has none: every language of the app has its own today, so this is for one still to come and for a tag the app does not know. */
    val FALLBACK = AppLanguage.EN

    /** A piece of the text, as the screen draws it. */
    sealed interface Block {
        data class Title(val text: String) : Block
        data class Heading(val text: String) : Block
        data class Paragraph(val text: String) : Block
        data class Bullet(val text: String) : Block
        data class Quote(val text: String) : Block
    }

    fun needsAcceptance(acceptedVersion: Int): Boolean = acceptedVersion < VERSION

    /** The language of the text the screen opens on: the one the app speaks if it has terms, English otherwise. */
    fun languageOf(appLanguage: String): AppLanguage =
        AppLanguages.fromTag(appLanguage).takeIf { it in TEXTS } ?: FALLBACK

    /** The asset's text: `# ` a title, `## ` a heading, `- ` a bullet, `> ` a quote; lines up to a blank one are one paragraph. */
    fun parse(markdown: String): List<Block> {
        val blocks = mutableListOf<Block>()
        val paragraph = StringBuilder()
        fun endParagraph() {
            if (paragraph.isNotEmpty()) blocks += Block.Paragraph(paragraph.toString())
            paragraph.clear()
        }
        for (raw in markdown.lines()) {
            val line = raw.trim()
            when {
                line.isEmpty() || line == "---" -> endParagraph()
                line.startsWith("## ") -> { endParagraph(); blocks += Block.Heading(line.removePrefix("## ")) }
                line.startsWith("# ") -> { endParagraph(); blocks += Block.Title(line.removePrefix("# ")) }
                line.startsWith("- ") -> { endParagraph(); blocks += Block.Bullet(line.removePrefix("- ")) }
                line.startsWith("> ") -> { endParagraph(); blocks += Block.Quote(line.removePrefix("> ")) }
                else -> {
                    if (paragraph.isNotEmpty()) paragraph.append(' ')
                    paragraph.append(line)
                }
            }
        }
        endParagraph()
        return blocks
    }

    fun load(context: Context, asset: String): List<Block> =
        parse(context.assets.open(asset).bufferedReader(Charsets.UTF_8).use { it.readText() })
}

/** The version of the terms the rider accepted, kept on the phone (0 until one was). */
class TermsStore(private val prefs: SharedPreferences) {
    fun accepted(): Int = prefs.getInt(KEY, 0)

    fun accept(version: Int = Terms.VERSION) {
        prefs.edit { putInt(KEY, version) }
    }

    companion object {
        const val NAME = "reau_terms"
        private const val KEY = "accepted_version"

        fun open(context: Context) = TermsStore((context.applicationContext ?: context).getSharedPreferences(NAME, Context.MODE_PRIVATE))
    }
}
