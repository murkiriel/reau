package com.reau.app.card

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

/**
 * A number that goes up every time something the wallpaper shows changes in the app's folder (a picture kept, edited or gone, a mark, the focus, the interval). The screens that draw the
 * wallpaper (the preview, the gallery) observe it, so they are drawn again at once instead of waiting for something else to make them look at the files. Nothing of it is kept on disk.
 */
object WallpaperChanges {
    private val now = MutableStateFlow(0L)

    val version: StateFlow<Long> get() = now

    fun bump() {
        now.update { it + 1 }
    }
}
