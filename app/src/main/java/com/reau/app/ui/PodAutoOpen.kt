package com.reau.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import com.reau.app.data.RideDiagnostics
import com.reau.app.service.PodLink
import com.reau.app.service.Projection

/**
 * When the Tripper Pod's full screen opens by itself: once for each run of the projection (the owner's decision of 12/12/2026), at the moment the pod first is ready, if REau is on its main screen. It never
 * opens again in the same run (the pod may blink: "at rest" counts as ready too), not after the rider left it, and not over a screen the rider is on (settings, the Android Auto screen itself): then the run
 * is done with it all the same, so the screen never pops up later over something else. REau does not start an activity from its service (Android 10 and later refuse it): this is the screen's own
 * decision, taken when the screen is in front; with REau behind, it is taken when the rider comes back and the state is read. No Android in the decision: tested on the JVM.
 */
internal object PodAutoOpen {
    enum class Decision {
        /** Nothing to do now. */
        NONE,

        /** Open the full screen, and the run is done with it. */
        OPEN,

        /** The pod is ready but the rider is somewhere else: the run is done with it, nothing opens. */
        SKIP,
    }

    /**
     * [podMode] and [ready] say the pod side is running and the pod is ready; [startedAt] is the run; [doneFor] the run already decided (or null); [free] whether the main screen is the one on
     * show with nothing open over it.
     */
    fun decide(podMode: Boolean, ready: Boolean, startedAt: Long?, doneFor: Long?, free: Boolean): Decision = when {
        !podMode || !ready || startedAt == null -> Decision.NONE
        doneFor == startedAt -> Decision.NONE
        free -> Decision.OPEN
        else -> Decision.SKIP
    }

    /**
     * Whether REau is free for the screen to open over it: the main screen is the one on show with nothing open over it ([mainScreen]), the question of the first Ligar is not up ([panelAsking]), no notice of
     * the lock mode is waiting ([lockNotice]) and the window has the focus ([windowFocused]), which a dialog or a sheet of the main screen (a window of its own) takes away from it.
     */
    fun free(mainScreen: Boolean, panelAsking: Boolean, lockNotice: Boolean, windowFocused: Boolean): Boolean =
        mainScreen && !panelAsking && !lockNotice && windowFocused

    /** How long the window is waited for to have the focus before the screen is taken as covered (coming back from another app, the focus comes a moment after the screen). */
    const val FOCUS_WAIT_MS = 1_500L

    /** The run that was decided last in this process. */
    @Volatile internal var doneFor: Long? = null
}

/** The decision, taken as the pod becomes ready (the effect starts again with the projection's pod state and run). [free] is read at that moment. */
@Composable
internal fun PodAutoOpenEffect(projection: Projection, startedAt: Long?, free: suspend () -> Boolean, open: () -> Unit) {
    LaunchedEffect(projection.podMode, projection.pod, startedAt) {
        val decision = PodAutoOpen.decide(projection.podMode, projection.pod == PodLink.READY, startedAt, PodAutoOpen.doneFor, free())
        if (decision == PodAutoOpen.Decision.NONE) return@LaunchedEffect
        PodAutoOpen.doneFor = startedAt
        if (decision == PodAutoOpen.Decision.OPEN) {
            RideDiagnostics.log("ui", "the pod is ready: the Android Auto screen opens by itself, once for this run")
            open()
        } else {
            RideDiagnostics.log("ui", "the pod is ready, the rider is on another screen: the Android Auto screen does not open by itself in this run")
        }
    }
}
