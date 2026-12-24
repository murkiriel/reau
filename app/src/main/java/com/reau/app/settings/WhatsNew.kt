package com.reau.app.settings

import android.content.Context
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext

/**
 * "What's new" (R31, 08/12/2026): after an update, the home screen tells once what changed in the version, from a text that is inside the app (`assets/novidades/<language>.md`, one
 * file per language, the section of the version only, 5 to 8 short lines, written from the CHANGELOGs by `scripts/novidades.py`). Nothing is read from the network. The decisions
 * are here, with no Android in them:
 *  - [baseVersion]: what counts as "the version". The REau Dev's name is `0.5.0-dev+26.12.08-09.37`, a new one for each build; only the `0.5.0` is compared, so the Dev shows the
 *    news of a version once, not once per build.
 *  - [seenAtOpen]: the version the rider is held to have seen when the app opens. The record ([HomeCardsStore.lastSeenVersion]) is empty on a new install and also, once, on an
 *    update from a version that did not write it; they are told apart by [hadBefore]: a new install has nothing yet (no terms accepted, no dash paired), so it starts "up to date"
 *    and sees nothing; an update has them, so it sees the news.
 *  - [shown]: the card is there when the seen version is not this one, and never together with the "First steps" card (it waits for that one to go away).
 *  - [cardDrawn]: the same, with the first look still being read off the main thread (B4): until it is in, nothing is drawn, so the card can come a moment after the opening but
 *    never flashes (drawn and gone).
 */
object WhatsNew {
    const val ASSET_DIR = "novidades"

    /** The languages that have a text of their own; the others read the English one. */
    val LANGUAGES = listOf("pt", "en", "es", "hi", "it", "th", "de", "fr", "id", "ko")

    /** `0.5.0` for `0.5.0` and for `0.5.0-dev+26.12.08-09.37`. */
    fun baseVersion(versionName: String): String = versionName.trim().substringBefore('-').substringBefore('+')

    /** The asset of [appLanguage] (`pt`, `pt-BR`, `es`, `hi`, `it`, `th`, `de`, `fr`, `id`, `ko`...); anything else is English. Android's own `Locale.language` answers `in` for Indonesian (the old code), which is the `id` text. */
    fun asset(appLanguage: String): String {
        val lang = appLanguage.substringBefore('-').substringBefore('_').lowercase().let { if (it == "in") "id" else it }
        return "$ASSET_DIR/${if (lang in LANGUAGES) lang else "en"}.md"
    }

    /** A rider who used the app before this update: the terms of use were accepted, or a dash name is paired or was joined. */
    fun hadBefore(termsAcceptedVersion: Int, pairedSsid: String, joinedSsid: String): Boolean =
        termsAcceptedVersion > 0 || pairedSsid.isNotEmpty() || joinedSsid.isNotEmpty()

    /**
     * The version held as seen when the app opens, from the [stored] record: what was kept; or, with none kept, [current] for a new install ([hadBefore] false: nothing to tell) and
     * null (never seen) for an update from a version that kept none.
     */
    fun seenAtOpen(stored: String?, current: String, hadBefore: Boolean): String? = stored?.takeIf { it.isNotBlank() } ?: current.takeIf { !hadBefore }

    /** What the first look at the app decides: the version [seen] to hold, and the [record] to keep at once (null: nothing to write). */
    data class FirstLook(val seen: String?, val record: String?)

    /**
     * The first look, as the app opens: [seenAtOpen] for the version held as seen, and the version to write down right away for a new install (nothing stored, nothing used
     * before), so that the terms of use accepted a moment later cannot make it look like an update. An update keeps its record empty: it must still see the news.
     */
    fun firstLook(stored: String?, current: String, hadBefore: Boolean): FirstLook {
        val seen = seenAtOpen(stored, current, hadBefore)
        return FirstLook(seen, current.takeIf { stored.isNullOrBlank() && seen == current })
    }

    /** Whether the card is drawn: the version [seen] is not [current], and the "First steps" card is not on the screen. */
    fun shown(seen: String?, current: String, firstStepsShown: Boolean): Boolean = seen != current && !firstStepsShown

    /**
     * Whether the card is drawn while the first look may not be in yet (B4: it is read off the main thread): nothing until [look] is in (null); then [shown] of the version the rider
     * kept since ([kept], by "See" or "Dismiss") or, with none, the one the look holds as seen.
     */
    fun cardDrawn(look: FirstLook?, kept: String?, current: String, firstStepsShown: Boolean): Boolean =
        look != null && shown(kept ?: look.seen, current, firstStepsShown)

    /**
     * Reads the first look with [read] on [dispatcher] (the I/O one in the app), not on the thread that asks (B4: [read] opens three stores of the preferences, the terms, the
     * pairing and the home cards, which is a read of the disk), and keeps the [FirstLook.record] there too, right after it, so that it is kept at once as the app opens.
     */
    suspend fun readFirstLook(dispatcher: CoroutineDispatcher, read: () -> FirstLook, keep: (String) -> Unit): FirstLook = withContext(dispatcher) {
        read().also { look -> look.record?.let(keep) }
    }

    /** What the asset says: the version of its title and its lines. */
    data class Text(val version: String, val lines: List<String>)

    /** The asset's text as [Terms.parse] reads it: `# ` the version, `- ` each line. */
    fun parse(markdown: String): Text {
        val blocks = Terms.parse(markdown)
        return Text(
            blocks.filterIsInstance<Terms.Block.Title>().firstOrNull()?.text.orEmpty(),
            blocks.filterIsInstance<Terms.Block.Bullet>().map { it.text },
        )
    }

    /** The text for [appLanguage]; the English one when its own is missing (never in a build that passes its tests). */
    fun load(context: Context, appLanguage: String): Text {
        val read = { path: String -> runCatching { context.assets.open(path).bufferedReader(Charsets.UTF_8).use { it.readText() } }.getOrNull() }
        return parse(read(asset(appLanguage)) ?: read(asset("en")).orEmpty())
    }
}
