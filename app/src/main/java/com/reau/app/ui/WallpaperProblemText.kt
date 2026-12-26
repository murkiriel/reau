package com.reau.app.ui

import androidx.annotation.StringRes
import com.reau.app.R
import com.reau.app.card.WallpaperProblem

/** The words that say a [WallpaperProblem] to the rider, in every language (what the line under the picture on the wallpaper screen and the warning on the main screen show). */
object WallpaperProblemText {
    /** The card for a wallpaper picture that was not taken, or not drawn and replaced by the default one ([com.reau.app.card.WallpaperNotice]), until the rider says it understood. */
    fun warnings(problem: WallpaperProblem?): List<MainLook.Warning> = listOfNotNull(MainLook.Warning.WALLPAPER.takeIf { problem != null })


    @StringRes
    fun of(problem: WallpaperProblem): Int = when (problem) {
        WallpaperProblem.NO_ACCESS -> R.string.wallpaper_problem_no_access
        WallpaperProblem.NOT_READABLE -> R.string.wallpaper_problem_not_readable
        WallpaperProblem.UNSUPPORTED -> R.string.wallpaper_problem_unsupported
        WallpaperProblem.TOO_BIG -> R.string.wallpaper_problem_too_big
        WallpaperProblem.NO_ROOM -> R.string.wallpaper_problem_no_room
        WallpaperProblem.CHANGE_NOT_SAVED -> R.string.wallpaper_problem_change_not_saved
        WallpaperProblem.MISSING -> R.string.wallpaper_problem_missing
        WallpaperProblem.OLD_PICTURE -> R.string.wallpaper_problem_old_picture
        WallpaperProblem.OLD_PICTURE_PENDING -> R.string.wallpaper_problem_old_picture_pending
        WallpaperProblem.DRAW_FAILED -> R.string.wallpaper_problem_draw_failed
        WallpaperProblem.TOO_SLOW -> R.string.wallpaper_problem_too_slow
        WallpaperProblem.CHOICE_TOO_SLOW -> R.string.wallpaper_problem_choice_too_slow
        WallpaperProblem.ORIGINAL_GONE -> R.string.wallpaper_problem_original_gone
        WallpaperProblem.CUT_SHORTER -> R.string.wallpaper_cut_shorter
    }
}
