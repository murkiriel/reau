package com.reau.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import com.reau.app.data.RideDiagnostics
import com.reau.app.service.Phase
import com.reau.app.service.PodLink
import com.reau.app.service.Projection

/**
 * When the Tripper Pod's full screen opens by itself: once for each Ligar (each run of the projection; the owner's decision of 12/12/2026), at the moment the pod first is ready, if REau is on its main
 * screen. It never opens again in the same run (the pod may blink: "at rest" counts as ready too), not after the rider left it, and not over a screen the rider is on (settings, the Android Auto screen itself, a
 * dialog or sheet of REau, or another app's screen over REau): then the run is done with it all the same, so the screen never pops up later over something else. The run is over, and the next Ligar opens it again, when the projection is stopped ([PodAutoOpen.done] is
 * cleared then), whatever the run's own number says. Every time the pod is ready and the screen does not open, the log says why. REau does not start an activity from its service (Android 10 and later refuse it):
 * this is the screen's own decision, taken when the screen is in front; with REau behind, it is taken when the rider comes back and the state is read. No Android in the decision: tested on the JVM.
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

    /** [podMode] and [ready] say the pod side is running and the pod is ready; [done] that this run was already decided; [free] whether REau is free for the screen. */
    fun decide(podMode: Boolean, ready: Boolean, done: Boolean, free: Boolean): Decision = when {
        !podMode || !ready || done -> Decision.NONE
        free -> Decision.OPEN
        else -> Decision.SKIP
    }

    /**
     * Whether REau is free for the screen to open over it: REau is in front ([resumed]: its activity is RESUMED, not paused or stopped by another app's screen), the main screen is the one on show with
     * nothing open over it ([mainScreen]), the question of the first Ligar is not up ([panelAsking]), no notice of the lock mode is waiting ([lockNotice]) and no dialog or sheet of REau is open ([overlayOpen]).
     * Not the window's focus: the phone can leave it to nobody (Android Auto's virtual screen holds the top resumed activity of another display) with REau in front and usable.
     */
    fun free(mainScreen: Boolean, panelAsking: Boolean, lockNotice: Boolean, overlayOpen: Boolean, resumed: Boolean): Boolean =
        mainScreen && !panelAsking && !lockNotice && !overlayOpen && resumed

    /**
     * How long REau is waited for to be in front and with no dialog or sheet of its own open before the screen is taken as covered: two minutes. Android Auto opens a screen of its own over REau at each Ligar
     * (seen on a phone), so REau may come back to the front only when the rider closes it; the full screen then opens, once. Past the two minutes the run is done with it.
     */
    const val FOCUS_WAIT_MS = 120_000L

    /** The step of that wait. */
    const val FOCUS_STEP_MS = 250L

    /** Whether there is anything to decide: the pod side is running, the pod is ready, and this run was not decided yet. Nothing of the dash mode ever passes it. */
    fun pending(podMode: Boolean, ready: Boolean, done: Boolean): Boolean = podMode && ready && !done

    /**
     * The decision for the run: [free] (the wait for the window's focus and the reading of the screens) is asked ONLY when there is something to decide ([pending]), so nothing of it runs in the dash mode,
     * with the pod not ready or after the run was decided.
     */
    suspend fun decideRun(podMode: Boolean, ready: Boolean, done: Boolean, free: suspend () -> Boolean): Decision =
        if (!pending(podMode, ready, done)) Decision.NONE else decide(podMode, ready, done, free())

    /** What keeps REau from being free, in words for the log (empty when it is free). */
    fun blockers(mainScreen: Boolean, panelAsking: Boolean, lockNotice: Boolean, overlayOpen: Boolean, resumed: Boolean): List<String> = buildList {
        if (!resumed) add("REau is not in front (another screen is over it)")
        if (!mainScreen) add("another screen of REau is open")
        if (panelAsking) add("the question of the first Ligar is up")
        if (lockNotice) add("a notice of the lock mode is waiting")
        if (overlayOpen) add("a dialog or a sheet of REau is open")
    }

    /**
     * The rider opened the screen by hand: the run is done with the opening by itself, so it never opens again on its own after he leaves it. Only while a run of the pod side goes on ([podMode] and the
     * projection not stopped): a screen opened with nothing running must not take the next Ligar's opening away.
     */
    fun openedByHand(podMode: Boolean, phase: Phase) {
        if (podMode && phase != Phase.STOPPED) done = true
    }

    /** The line of the log for a pod that is ready and a screen that does not open by itself: [why]. */
    fun notOpening(why: String): String = "the pod is ready: the Android Auto screen does not open by itself ($why)"

    /**
     * Waits until [condition] holds, for up to [maxMs] in steps of [stepMs] (through [pause], the coroutine's delay by default), and says whether it holds at the end: a condition that comes true
     * after [maxMs] is too late. The step is kept to the time left, so the wait is never longer than [maxMs].
     */
    suspend fun waitFor(maxMs: Long, stepMs: Long, pause: suspend (Long) -> Unit = { kotlinx.coroutines.delay(it) }, condition: () -> Boolean): Boolean {
        var waited = 0L
        while (!condition() && waited < maxMs) {
            val step = minOf(stepMs, maxMs - waited)
            pause(step)
            waited += step
        }
        return condition()
    }

    /** Whether the run now going on was decided (opened, or let go with a reason). Cleared when the projection is stopped: the next Ligar is a new run. */
    @Volatile internal var done: Boolean = false
}

/**
 * The decision, taken as the pod becomes ready (the effect starts again with the projection's pod state and phase). [free] is asked at that moment and only then ([PodAutoOpen.decideRun]); [whyNot] says what
 * kept REau from being free, for the log.
 */
@Composable
internal fun PodAutoOpenEffect(projection: Projection, free: suspend () -> Boolean, whyNot: () -> String, open: () -> Unit) {
    LaunchedEffect(projection.phase, projection.podMode, projection.pod) {
        // A stopped projection ends the run: the next Ligar opens the screen again.
        if (projection.phase == Phase.STOPPED) PodAutoOpen.done = false
        val ready = projection.pod == PodLink.READY
        val decision = PodAutoOpen.decideRun(projection.podMode, ready, PodAutoOpen.done, free)
        when {
            decision == PodAutoOpen.Decision.OPEN -> {
                PodAutoOpen.done = true
                RideDiagnostics.log("ui", "the pod is ready: the Android Auto screen opens by itself, once for this Ligar")
                open()
            }
            decision == PodAutoOpen.Decision.SKIP -> {
                PodAutoOpen.done = true
                RideDiagnostics.log("ui", PodAutoOpen.notOpening(whyNot()))
            }
            projection.podMode && ready -> RideDiagnostics.log("ui", PodAutoOpen.notOpening("it was already decided for this Ligar: it opens once for each"))
        }
    }
}
