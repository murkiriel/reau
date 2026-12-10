package com.reau.app.ui

import androidx.annotation.StringRes
import com.reau.app.R
import com.reau.app.card.WallpaperEditing

/** What the rider is told after the editor's "Salvar", in the four languages: only what is true of the dash for the picture that was saved (a plain "Saved." for one the dash does not show; with slides, that it shows whenever its slide is on, not that it is being sent). */
object WallpaperSavedText {
    /** The note for a picture saved with this [reach]; for a picture the dash does not show (not marked) it is the plain "Saved.", with nothing said of the dash. */
    @StringRes
    fun of(reach: WallpaperEditing.Reach): Int = when (reach) {
        WallpaperEditing.Reach.DASH_NOW -> R.string.wallpaper_saved_live
        WallpaperEditing.Reach.DASH_LATER -> R.string.wallpaper_saved_later
        WallpaperEditing.Reach.DASH_IN_SLIDES -> R.string.wallpaper_saved_slides
        WallpaperEditing.Reach.NOT_SHOWN -> R.string.wallpaper_saved_plain
    }
}
