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
