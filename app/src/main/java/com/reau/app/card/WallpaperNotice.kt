package com.reau.app.card

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * The problem with the wallpaper's picture the rider has not seen yet, for the screens to say in words (the warning on the main screen, the line under
 * the picture in the settings): set when choosing the picture fails, when the picture of an earlier version cannot be carried over and when the wallpaper
 * had to show the default one. It lasts for the life of the process, until the rider dismisses it or the picture is chosen again; nothing of it is kept on disk.
 */
object WallpaperNotice {
    private val now = MutableStateFlow<WallpaperProblem?>(null)

    val problem: StateFlow<WallpaperProblem?> get() = now

    fun raise(problem: WallpaperProblem) {
        now.value = problem
    }

    fun clear() {
        now.value = null
    }
}

/**
 * The notices of a loop that draws again and again (the slides' clock): a problem is told once for as long as it lasts, however many times the loop meets it, and told again only after a drawing
 * that went well ended it (another problem, meanwhile, is told too). Without it a rider who dismissed the notice would be given the same one at every change of slide. Safe from several threads.
 */
class WallpaperNoticeEpisode {
    private var told: WallpaperProblem? = null

    /** The problem to tell now for a drawing that came with [problem] (null: it went well), or null when there is nothing to tell: none, or the one that was told already in this episode. */
    @Synchronized
    fun after(problem: WallpaperProblem?): WallpaperProblem? {
        if (problem == null) {
            told = null
            return null
        }
        if (told == problem) return null
        told = problem
        return problem
    }
}
