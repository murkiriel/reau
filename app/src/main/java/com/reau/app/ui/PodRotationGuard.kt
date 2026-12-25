package com.reau.app.ui

import android.view.Surface
import com.reau.app.settings.REauSettings
import com.reau.app.video.PodOrientation

/**
 * Whether the system is giving the Pod's full screen the position chosen, and what to do when it is not (a maker that ignores it, split screen, a floating window): the lock is asked again at most
 * [MAX_ASKS] times in the life of the screen, and then left alone (no loop of requests); the rider is told while it is not obeyed. No Android in it.
 *
 * What is compared is the SHAPE the display really shows (wider than tall or not) with the position's, not the rotation's number: on a display whose natural position is on its side the numbers mean
 * other things, and a phone that only inverts the sense asked (270 for 90, or upright for upside down) gives the same full picture, which the rider cannot set right from here: nothing is said of it
 * (the ride log has the rotation).
 */
internal class PodRotationGuard(private val limit: Int = MAX_ASKS) {
    enum class Verdict {
        /** The display is as chosen, or nothing says it is not. */
        OBEYED,

        /** Not as chosen: ask for the lock again. */
        ASK_AGAIN,

        /** Not as chosen, and it was asked [limit] times: only tell the rider. */
        GIVE_UP,
    }

    var asks = 0
        private set

    /** One look: whether the display is shown on its side ([landscape], null: not known) and whether the activity shares the screen ([multiWindow]), where the system ignores the request. */
    fun look(asked: PodOrientation, landscape: Boolean?, multiWindow: Boolean): Verdict = when {
        agrees(asked, landscape, multiWindow) -> Verdict.OBEYED
        asks < limit -> Verdict.ASK_AGAIN.also { asks++ }
        else -> Verdict.GIVE_UP
    }

    companion object {
        const val MAX_ASKS = 2

        fun agrees(asked: PodOrientation, landscape: Boolean?, multiWindow: Boolean): Boolean =
            !multiWindow && (landscape == null || landscape == asked.landscape)

        /** Whether a display of [width]x[height] pixels, as it is shown now, is on its side; null when the size says nothing. */
        fun landscapeOf(width: Int, height: Int): Boolean? = if (width <= 0 || height <= 0 || width == height) null else width > height

        /** Whether the display's natural position (rotation 0) is on its side, from how it is shown now ([shownLandscape]) at [rotation]; false, a phone's, when either says nothing. */
        fun naturalLandscapeOf(shownLandscape: Boolean?, rotation: Int?): Boolean =
            shownLandscape != null && rotation != null && shownLandscape != (rotation == Surface.ROTATION_90 || rotation == Surface.ROTATION_270)
    }
}

/**
 * When to believe what a look says ([PodRotationGuard]), with the clock handed in: nothing is judged for [SETTLE_MS] after the lock is put ([locked]: the screen coming to the front, or the lock asked
 * again), for the display is still turning, and a disagreement is acted on only when two looks in a row say it. So coming back from another screen, or from the phone's keyboard, spends no request.
 */
internal class PodRotationWatcher(private val now: () -> Long, private val guard: PodRotationGuard = PodRotationGuard()) {
    private var settledAtMs = 0L
    private var disagreed = false

    val asks: Int get() = guard.asks

    /** The lock was just put on the activity. */
    fun locked() {
        settledAtMs = now() + SETTLE_MS
        disagreed = false
    }

    /** One look: the verdict to act on, or null while there is nothing to act on yet. */
    fun look(asked: PodOrientation, landscape: Boolean?, multiWindow: Boolean): PodRotationGuard.Verdict? {
        if (now() < settledAtMs) return null
        if (PodRotationGuard.agrees(asked, landscape, multiWindow)) {
            disagreed = false
            return PodRotationGuard.Verdict.OBEYED
        }
        if (!disagreed) {
            disagreed = true
            return null
        }
        disagreed = false
        return guard.look(asked, landscape, multiWindow).also { if (it == PodRotationGuard.Verdict.ASK_AGAIN) locked() }
    }

    companion object {
        /** How long the display is given to turn after the lock is put. */
        const val SETTLE_MS = PodOrientation.IGNORED_MS

        /** How often the display is looked at. */
        const val LOOK_MS = 1_500L
    }
}

/** The position cannot change while the projection is on, whatever asks for it: [after] keeps [before]'s then. */
internal fun keepPodOrientation(before: REauSettings, after: REauSettings, projectionOn: Boolean): REauSettings =
    if (projectionOn) after.copy(podOrientation = before.podOrientation) else after
