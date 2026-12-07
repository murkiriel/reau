package com.reau.app.card

import com.reau.app.settings.REauSettings

/** What the settings and the screen become after the rider chose a picture for the wallpaper. */
object WallpaperPick {
    /** The [cardImage] to keep and the [problem] to say (null: clear what was said before). */
    data class Applied(val cardImage: String?, val problem: WallpaperProblem?)

    /**
     * A picture taken is the rider's own ([REauSettings.OWN_CARD]); one that was not leaves the settings as they were ([current]) and says why: a failed choice never takes away the picture
     * that was there, nor leaves the wallpaper waiting for one that did not come.
     */
    fun applied(outcome: WallpaperStore.Outcome, current: String?): Applied = when (outcome) {
        WallpaperStore.Outcome.Done -> Applied(REauSettings.OWN_CARD, null)
        is WallpaperStore.Outcome.Failed -> Applied(current, outcome.problem)
        WallpaperStore.Outcome.Superseded -> Applied(current, null)
    }

    /** [import] bounded to [timeoutMs]: a provider that stalls ends in [WallpaperProblem.CHOICE_TOO_SLOW], any failure it throws in its own problem. */
    fun bounded(timeoutMs: Long, import: () -> WallpaperStore.Outcome): WallpaperStore.Outcome =
        when (val result = BoundedCall.run(timeoutMs, "wallpaper-import", import)) {
            is BoundedCall.Result.Value -> result.value
            BoundedCall.Result.TimedOut -> WallpaperStore.Outcome.Failed(WallpaperProblem.CHOICE_TOO_SLOW)
            is BoundedCall.Result.Failed -> WallpaperStore.Outcome.Failed(WallpaperProblems.ofChoosing(result.error))
        }
}
