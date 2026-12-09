package com.reau.app.card

import android.content.Context
import com.reau.app.data.RideDiagnostics
import com.reau.app.service.ProjectionService

/**
 * What the editor's "Salvar" does, off the main thread: the photo kept for the picture being adjusted is drawn again as the parameters say ([WallpaperStore.edit]) and, when the wallpaper is on the dash, the new frame is
 * sent at once ([ProjectionService.redrawCard]: the same picture surface the first frame went on, the session untouched). The log says it with the numbers, never a name.
 */
object WallpaperEditing {
    /** Where a saved picture is, for what the rider is told. */
    enum class Reach {
        /** Marked, and the wallpaper is on the dash: the new frame is being sent now. */
        DASH_NOW,

        /** Marked, and the wallpaper is not on the dash now: the dash shows it the next time the wallpaper is turned on. */
        DASH_LATER,

        /** Not marked: the dash does not show this picture, so there is nothing to say of the dash. */
        NOT_SHOWN,
    }

    sealed interface Result {
        /** Saved; [reach] says whether, and when, the dash shows the new frame. */
        data class Saved(val reach: Reach) : Result

        data class Failed(val problem: WallpaperProblem) : Result
    }

    /** Saves [params] as the framing of the gallery's picture [id] (each picture has its own). */
    fun save(context: Context, id: String, params: WallpaperParams): Result {
        val gallery = WallpaperImaging.galleryOf(context)
        return when (val outcome = gallery.store(id).edit(params)) {
            WallpaperStore.Outcome.Done -> {
                val reach = reachOf(id in gallery.state().marked) { ProjectionService.redrawCard(context) }
                val where = when (reach) {
                    Reach.DASH_NOW -> "sent to the dash at once"
                    Reach.DASH_LATER -> "for the next wallpaper"
                    Reach.NOT_SHOWN -> "the picture is not marked"
                }
                RideDiagnostics.log("wallpaper", "the editor saved the frame, $where")
                Result.Saved(reach)
            }
            // A picture chosen meanwhile has its own frame: this edit is not for it.
            WallpaperStore.Outcome.Superseded -> Result.Failed(WallpaperProblem.MISSING)
            is WallpaperStore.Outcome.Failed -> Result.Failed(outcome.problem)
        }
    }

    /**
     * Where a saved picture is: only a marked picture is shown by the dash, so one that is not marked is [Reach.NOT_SHOWN] and the dash is not asked to draw anything; a marked one is
     * [Reach.DASH_NOW] when [redraw] (the new frame sent to a wallpaper that is on the dash) says it was, else [Reach.DASH_LATER].
     */
    fun reachOf(marked: Boolean, redraw: () -> Boolean): Reach = when {
        !marked -> Reach.NOT_SHOWN
        redraw() -> Reach.DASH_NOW
        else -> Reach.DASH_LATER
    }
}
