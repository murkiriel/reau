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

    /** Takes [problem] down if it is the one up; any other stays. */
    fun withdraw(problem: WallpaperProblem) {
        now.compareAndSet(problem, null)
    }
}

/**
 * The notices of a loop that draws again and again (the slides' clock): a problem of a slide is told once for as long as that slide keeps failing with it, however many rounds the loop meets it
 * in, and told again only after that same slide drew well or left the list. Another slide drawing well does not end it (with a broken slide and a good one, the broken one is told once, not at
 * every round). Without it a rider who dismissed the notice would be given the same one at every change of slide. Safe from several threads.
 */
class WallpaperNoticeEpisode {
    private val told = HashMap<String, WallpaperProblem>()

    /**
     * The problem to tell now for [slide] drawn with [problem] (null: it went well) while [playlist] are the slides in play, or null when there is nothing to tell: no problem, or the same one
     * already told for this slide.
     */
    @Synchronized
    fun after(slide: String, problem: WallpaperProblem?, playlist: List<String>): WallpaperProblem? {
        told.keys.retainAll(playlist.toSet())
        return when {
            problem == null -> null.also { told.remove(slide) }
            told[slide] == problem -> null
            else -> problem.also { told[slide] = it }
        }
    }

    /**
     * [slide] was drawn with [problem] for the rider's own act (the first picture, or the redraw after a change of theirs), which tells the problem itself whatever came before: this only notes it, as
     * [after] does when it tells, so the clock coming round to the same slide with the same problem does not tell it a second time. The same end of the episode as in [after]: a drawing that went well.
     */
    @Synchronized
    fun noted(slide: String, problem: WallpaperProblem?, playlist: List<String>) {
        told.keys.retainAll(playlist.toSet())
        if (problem == null) told.remove(slide) else told[slide] = problem
    }
}
