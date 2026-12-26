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

        /**
         * Marked, among two or more slides, and the wallpaper is on the dash: the dash shows the slide that is on now, which may be another one, so nothing is said of "now" (the redraw sent
         * shows this picture at once only if it is the one on; otherwise the dash shows it whenever its slide comes round).
         */
        DASH_IN_SLIDES,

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
        val outcome = gallery.store(id).edit(params)
        val result = resultOf(outcome) {
            val state = gallery.state()
            reachOf(id in state.marked, state.playlist(WallpaperExamples.entryIds).size) { ProjectionService.redrawCard(context) }
        }
        if (result is Result.Saved) {
            val where = when {
                outcome == WallpaperStore.Outcome.Replaced -> "a later save of the same picture stands"
                result.reach == Reach.DASH_NOW -> "sent to the dash at once"
                result.reach == Reach.DASH_IN_SLIDES -> "for the dash whenever its slide is on"
                result.reach == Reach.DASH_LATER -> "for the next wallpaper"
                else -> "the picture is not marked"
            }
            RideDiagnostics.log("wallpaper", "the editor saved the frame, $where")
        }
        return result
    }

    /**
     * What the editor is told of [outcome]: saved when it is [WallpaperStore.Outcome.Done], and also when a later save of the same picture took its place ([WallpaperStore.Outcome.Replaced]: that
     * one stands and is what the rider wants). A picture chosen again, removed or cleared meanwhile ([WallpaperStore.Outcome.Superseded]) kept nothing of this save, so it is not "saved": it is
     * the picture missing. [reach] is asked only for a save. A failure is said.
     */
    fun resultOf(outcome: WallpaperStore.Outcome, reach: () -> Reach): Result = when (outcome) {
        WallpaperStore.Outcome.Done, WallpaperStore.Outcome.Replaced -> Result.Saved(reach())
        // A save is never of a picture that still waits for its cut.
        WallpaperStore.Outcome.Superseded, is WallpaperStore.Outcome.NeedsCut -> Result.Failed(WallpaperProblem.MISSING)
        is WallpaperStore.Outcome.Failed -> Result.Failed(outcome.problem)
    }

    /**
     * Where a saved picture is: only a marked picture is shown by the dash, so one that is not marked is [Reach.NOT_SHOWN] and the dash is not asked to draw anything; a marked one is
     * [Reach.DASH_LATER] when [redraw] (the new frame sent to a wallpaper that is on the dash) says it was not. When it was, with one marked picture it is [Reach.DASH_NOW] (that picture is the
     * one on the dash), and with two or more [slides] it is [Reach.DASH_IN_SLIDES]: the picture on the dash may be another one of them.
     */
    fun reachOf(marked: Boolean, slides: Int, redraw: () -> Boolean): Reach = when {
        !marked -> Reach.NOT_SHOWN
        !redraw() -> Reach.DASH_LATER
        slides >= 2 -> Reach.DASH_IN_SLIDES
        else -> Reach.DASH_NOW
    }
}
