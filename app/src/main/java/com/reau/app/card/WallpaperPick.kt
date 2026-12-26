package com.reau.app.card

import com.reau.app.card.motion.MotionCut
import com.reau.app.settings.REauSettings
import java.io.InputStream
import java.util.concurrent.atomic.AtomicBoolean

/** What the settings and the screen become after the rider chose a picture for the wallpaper. */
object WallpaperPick {
    /** What the system's file picker offers: pictures and videos, and the kinds Android often does not know as a video. */
    val FILE_TYPES = arrayOf(
        "image/*", "video/*", "application/x-matroska", "video/x-msvideo", "application/ogg", "application/mxf", "application/vnd.rn-realmedia",
        "application/octet-stream",
    )

    /** The longest a moving picture's copy is waited for. */
    const val MOVING_TIMEOUT_MS = 5 * 60_000L

    /** The longest the conversion of a minute of video is waited for. */
    const val CONVERT_TIMEOUT_MS = 10 * 60_000L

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
        WallpaperStore.Outcome.Replaced -> Applied(current, null)
        is WallpaperStore.Outcome.NeedsCut -> Applied(current, null)
    }

    /**
     * The picture [open] gives, taken into [store] in no more than [timeoutMs]: a provider that stalls ends in [WallpaperProblem.CHOICE_TOO_SLOW] and that choice, and only it, is given up
     * in the store, so that if the provider wakes up later its picture does not take the place of the rider's. The choice of a picture and the carrying over of an old one both go by here.
     */
    fun importBounded(store: WallpaperStore, timeoutMs: Long, open: () -> InputStream?): WallpaperStore.Outcome =
        importBounded(store, timeoutMs, ImportWatch.NONE, open = open)

    /** [importBounded] for a choice that [watch] follows: what may move is waited for up to [movingTimeoutMs]. */
    @Suppress("LongParameterList") // the choice's own arguments, how long to wait for it and how it is taken
    fun importBounded(
        store: WallpaperStore, timeoutMs: Long, watch: ImportWatch = ImportWatch.NONE, movingTimeoutMs: Long = MOVING_TIMEOUT_MS,
        animatedAsStill: Boolean = false, open: () -> InputStream?,
    ): WallpaperStore.Outcome {
        val choice = store.beginChoice()
        val moving = AtomicBoolean()
        val seen = object : ImportWatch by watch {
            override fun moving() {
                moving.set(true)
                watch.moving()
            }
        }
        // A moving picture is converted, which takes longer than reading a photo; a choice given up is superseded in the store, which is what stops its conversion.
        val outcome = bounded(timeoutMs, { if (moving.get()) movingTimeoutMs else timeoutMs }) { store.import(open, choice, seen, animatedAsStill) }
        if (outcome == WallpaperStore.Outcome.Failed(WallpaperProblem.CHOICE_TOO_SLOW)) store.supersede(choice)
        return outcome
    }

    /** [WallpaperStore.convert], waited for no longer than [timeoutMs]; a conversion given up for it is superseded in the store, which stops it. */
    @Suppress("LongParameterList") // the conversion's own arguments and how long to wait for it
    fun convertBounded(
        store: WallpaperStore, cut: MotionCut, params: WallpaperParams, watch: ImportWatch, timeoutMs: Long = CONVERT_TIMEOUT_MS, address: String? = null,
    ): WallpaperStore.Outcome {
        val choice = store.beginChoice()
        val outcome = bounded(timeoutMs) { store.convert(cut, params, choice, watch, address) }
        if (outcome == WallpaperStore.Outcome.Failed(WallpaperProblem.CHOICE_TOO_SLOW)) store.supersede(choice)
        return outcome
    }

    /** [import] bounded to [timeoutMs]: a provider that stalls ends in [WallpaperProblem.CHOICE_TOO_SLOW], any failure it throws in its own problem. */
    fun bounded(timeoutMs: Long, longest: () -> Long = { timeoutMs }, import: () -> WallpaperStore.Outcome): WallpaperStore.Outcome =
        when (val result = BoundedCall.run(timeoutMs, "wallpaper-import", longest, import)) {
            is BoundedCall.Result.Value -> result.value
            BoundedCall.Result.TimedOut -> WallpaperStore.Outcome.Failed(WallpaperProblem.CHOICE_TOO_SLOW)
            is BoundedCall.Result.Failed -> WallpaperStore.Outcome.Failed(WallpaperProblems.ofChoosing(result.error))
        }
}
