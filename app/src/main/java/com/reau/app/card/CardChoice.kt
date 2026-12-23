package com.reau.app.card

import com.reau.app.settings.REauSettings

/**
 * Which picture the card mode ([REauSettings.cardImage]) is to send, and what is tried, in order, until one is drawn. The wallpaper never reads an address of the rider's
 * (a picture chosen in an earlier version is carried over at the opening of the app, [WallpaperMigration]): its own is the copy kept by [WallpaperStore].
 */
enum class CardKind { OWN, DEFAULT, LEGIBILITY }

/** One picture to try: the [kind], or a [lost] one, which is not tried but said ([problem]) before the next goes. */
data class CardTry(val kind: CardKind?, val problem: WallpaperProblem? = null)

object CardChoice {
    /** Whether [cardImage] is an address of a picture chosen in an earlier version, not yet carried over. */
    fun isOldAddress(cardImage: String?): Boolean =
        cardImage != null && cardImage != REauSettings.DEFAULT_CARD && cardImage != REauSettings.OWN_CARD

    /**
     * The pictures to try for [cardImage], in order, [ownKept] saying whether the kept copy is there (or can be drawn again): the rider's own, else the default wallpaper, else the legibility
     * card, which is only a drawing and needs nothing. The rider's own that cannot be had is the first entry, with its reason, so that it is said and the next one is sent.
     */
    fun tries(cardImage: String?, ownKept: Boolean): List<CardTry> {
        val fallbacks = listOf(CardTry(CardKind.DEFAULT), CardTry(CardKind.LEGIBILITY))
        return when {
            cardImage == null -> listOf(CardTry(CardKind.LEGIBILITY))
            cardImage == REauSettings.DEFAULT_CARD -> fallbacks
            cardImage == REauSettings.OWN_CARD -> (if (ownKept) listOf(CardTry(CardKind.OWN)) else listOf(CardTry(null, WallpaperProblem.MISSING))) + fallbacks
            // An address still to be carried over: the opening of the app tries it, again if need be, and is what tells the rider ([WallpaperMigration]); here there is nothing to choose again.
            else -> fallbacks
        }
    }
}
