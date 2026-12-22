package com.reau.app.ui

import com.reau.app.settings.REauSettings
import com.reau.app.video.PodOrientation

/**
 * Whether the system is giving the Pod's full screen the position chosen, and what to do when it is not (a maker that ignores it, split screen, a floating window): the lock is asked again at most
 * [MAX_ASKS] times in the life of the screen, and then left alone (no loop of requests); the rider is told while it is not obeyed. No Android in it.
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

    /** One look: the display's [rotation] (null: not known) and whether the activity shares the screen ([multiWindow]), where the system ignores the request. */
    fun look(asked: PodOrientation, rotation: Int?, multiWindow: Boolean): Verdict = when {
        !multiWindow && (rotation == null || rotation == asked.displayRotation) -> Verdict.OBEYED
        asks < limit -> Verdict.ASK_AGAIN.also { asks++ }
        else -> Verdict.GIVE_UP
    }

    companion object {
        const val MAX_ASKS = 2
    }
}

/** The position cannot change while the projection is on, whatever asks for it: [after] keeps [before]'s then. */
internal fun keepPodOrientation(before: REauSettings, after: REauSettings, projectionOn: Boolean): REauSettings =
    if (projectionOn) after.copy(podOrientation = before.podOrientation) else after
