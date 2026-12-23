package com.reau.app.card

import com.reau.app.settings.REauSettings

/**
 * A rider who chose a wallpaper picture in an earlier version has only its content address in the settings. At the first opening of the app with it, the picture is taken once into the
 * copy REau keeps ([WallpaperStore.import]) if the address still opens; if it does not, the default picture goes back and the rider is told, once.
 * A phone with no room for the copy keeps the address, so the next opening tries again.
 */
object WallpaperMigration {
    /** What the settings' picture is after the migration, and the [problem] to tell the rider (null when there is nothing to tell). */
    data class Result(val cardImage: String?, val problem: WallpaperProblem?)

    /** [cardImage] as it is when it needs no migration (null result), else the migration's result: [import] takes the picture at the old address into the store. */
    fun run(cardImage: String?, import: (address: String) -> WallpaperStore.Outcome): Result? {
        if (!CardChoice.isOldAddress(cardImage)) return null
        return when (val outcome = import(cardImage!!)) {
            // The rider chose a picture meanwhile: nothing to carry over, nothing to tell.
            WallpaperStore.Outcome.Superseded -> null
            WallpaperStore.Outcome.Replaced -> null
            WallpaperStore.Outcome.Done -> Result(REauSettings.OWN_CARD, null)
            is WallpaperStore.Outcome.Failed -> when (outcome.problem) {
                WallpaperProblem.NO_ROOM -> Result(cardImage, outcome.problem)
                else -> Result(REauSettings.DEFAULT_CARD, WallpaperProblem.OLD_PICTURE)
            }
        }
    }
}
