package com.reau.app.card

import android.content.Context
import com.reau.app.data.RideDiagnostics
import com.reau.app.service.ProjectionService

/**
 * What the editor's "Salvar" does, off the main thread: the photo kept for the picture being adjusted is drawn again as the parameters say ([WallpaperStore.edit]) and, when the wallpaper is on the dash, the new frame is
 * sent at once ([ProjectionService.redrawCard]: the same picture surface the first frame went on, the session untouched). The log says it with the numbers, never a name.
 */
object WallpaperEditing {
    sealed interface Result {
        /** Saved; [live] is whether the dash is being sent the new frame now (else it is the one the next "Mandar o wallpaper" sends). */
        data class Saved(val live: Boolean) : Result

        data class Failed(val problem: WallpaperProblem) : Result
    }

    /** Saves [params] as the framing of the gallery's picture [id] (each picture has its own). */
    fun save(context: Context, id: String, params: WallpaperParams): Result {
        val store = WallpaperImaging.galleryOf(context).store(id)
        return when (val outcome = store.edit(params)) {
            WallpaperStore.Outcome.Done -> {
                val live = ProjectionService.redrawCard(context)
                val where = if (live) "sent to the dash at once" else "for the next wallpaper"
                RideDiagnostics.log("wallpaper", "the editor saved the frame, $where")
                Result.Saved(live)
            }
            // A picture chosen meanwhile has its own frame: this edit is not for it.
            WallpaperStore.Outcome.Superseded -> Result.Failed(WallpaperProblem.MISSING)
            is WallpaperStore.Outcome.Failed -> Result.Failed(outcome.problem)
        }
    }
}
