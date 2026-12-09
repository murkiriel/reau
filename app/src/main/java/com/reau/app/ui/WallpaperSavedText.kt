package com.reau.app.ui

import androidx.annotation.StringRes
import com.reau.app.R
import com.reau.app.card.WallpaperEditing

/** What the rider is told after the editor's "Salvar", in the four languages: only what is true of the dash for the picture that was saved. */
object WallpaperSavedText {
    /** The note for a picture saved with this [reach]; null for a picture the dash does not show (not marked): nothing is said of the dash. */
    @StringRes
    fun of(reach: WallpaperEditing.Reach): Int? = when (reach) {
        WallpaperEditing.Reach.DASH_NOW -> R.string.wallpaper_saved_live
        WallpaperEditing.Reach.DASH_LATER -> R.string.wallpaper_saved_later
        WallpaperEditing.Reach.NOT_SHOWN -> null
    }
}
