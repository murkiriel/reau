package com.reau.app.devtools

import com.reau.app.aa.NavGuidance
import com.reau.app.data.RideDiagnostics
import com.reau.app.pod.PodManeuverMap
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Debug builds only: the Pod's arrow test, the pair of [ArrowTrial]. With the Pod ready, [next] and [previous] step through a short sequence of maneuvers (the families the dash's test goes through:
 * the straight, the turns, slight and sharp, the U-turns, keep and fork, the ramps, the merges, the roundabouts and the arrival), each with a distance, and [guidance] is the guidance that
 * [com.reau.app.pod.PodDrive] feeds to the Pod's adapter in the place of Android Auto's own. So each step goes by the path a real arrow of Android Auto takes to the Pod (the adapter's icon,
 * distance and proximity rules, the session's writer and its pace of writes), not by a side door. [stop] gives the real guidance back (the drive asks the adapter for it again). The release
 * build has a [PodArrowTrial] that answers none (`src/release`), so nothing in a release can change the arrow.
 */
object PodArrowTrial {
    /** One maneuver of the sequence: Android Auto's maneuver type, the roundabout's exit (0 when none) and the distance to it. */
    data class Step(val type: Int, val exit: Int, val meters: Int) {
        /** The guidance Android Auto would send for it: a route with the rest of its way, so the bottom line has something to say. */
        val guidance: NavGuidance = NavGuidance(
            active = true, maneuverType = type, roundaboutExitNumber = exit, distanceToManeuverMeters = meters,
            distanceRemainingMeters = REMAINING_M, timeToArrivalSeconds = REMAINING_S,
        )

        /** The Pod's icon byte for it ([PodManeuverMap]). */
        val icon: Int get() = PodManeuverMap.iconFor(type, exit) ?: PodManeuverMap.UNKNOWN
    }

    private const val REMAINING_M = 12_500
    private const val REMAINING_S = 900L

    /** The distances the steps take in turn, from far to the turn itself (they cross the Pod's proximity bands). */
    private val DISTANCES = listOf(800, 300, 120, 60, 25, 0)

    /** Android Auto's maneuver types of the test, in the order the dash's test goes through its families (types as in [PodManeuverMap]). */
    private val TYPES: List<Pair<Int, Int>> = listOf(
        1 to 0, 2 to 0, 7 to 0, 8 to 0, 5 to 0, 6 to 0, 9 to 0, 10 to 0, 11 to 0, 12 to 0, 3 to 0, 4 to 0, 25 to 0, 26 to 0,
        21 to 0, 22 to 0, 23 to 0, 24 to 0, 15 to 0, 16 to 0, 27 to 0, 28 to 0, 32 to 1, 32 to 3, 34 to 2, 37 to 0, 39 to 0, 41 to 0, 42 to 0,
    )

    /** The steps of the test. */
    val steps: List<Step> = TYPES.mapIndexed { i, (type, exit) -> Step(type, exit, DISTANCES[i % DISTANCES.size]) }

    private val current = MutableStateFlow<Step?>(null)

    /** The step being sent now, or null when the test is off; what the screen shows. */
    val now: StateFlow<Step?> = current

    /** How long the test may go with no touch on Previous or Next before it ends by itself and the real guidance is back (the app may be in the background, with the row still composed). */
    const val IDLE_LIMIT_MS = 60_000L

    /** The clock of the idle limit (a test puts its own); monotonic. */
    @Volatile internal var clockMs: () -> Long = { System.nanoTime() / NS_PER_MS }
    private const val NS_PER_MS = 1_000_000L

    @Volatile private var touchedAtMs = 0L

    /**
     * The guidance for the Pod's drive to show in place of Android Auto's; null: the real one. The drive asks about once a second, so a test left alone for [IDLE_LIMIT_MS]
     * ends here, with a line in the log, whatever the screen does.
     */
    fun guidance(): NavGuidance? {
        val step = current.value ?: return null
        if (clockMs() - touchedAtMs >= IDLE_LIMIT_MS) {
            // Only the one that ends it says so: a touch that came in the same moment keeps its own step.
            if (current.compareAndSet(step, null)) {
                RideDiagnostics.log("debug", "pod arrow test: no touch for ${IDLE_LIMIT_MS / 1_000} s, the real guidance goes back (debug build only)")
            }
            return null
        }
        return step.guidance
    }

    /** The first step when the test is off, else the one after the step now (the last wraps to the first). */
    fun next() = go(steps[((current.value?.let { steps.indexOf(it) } ?: -1) + 1) % steps.size])

    /** The last step when the test is off, else the one before the step now (the first wraps to the last). */
    fun previous() = go(steps[((current.value?.let { steps.indexOf(it) } ?: 0) + steps.size - 1) % steps.size])

    /** Ends the test: the Pod gets Android Auto's own guidance again at its next tick. */
    fun stop() {
        if (current.value == null) return
        current.value = null
        RideDiagnostics.log("debug", "pod arrow test ended: the real guidance goes back (debug build only)")
    }

    private fun go(step: Step) {
        touchedAtMs = clockMs()
        current.value = step
        RideDiagnostics.log("debug", "pod arrow test: ${label(step)} (debug build only)")
    }

    /** What the log says of [step]: the icon byte as [ArrowTrial] names it, and the distance (`0x15  Turn right (Virar à direita), 300 m`). */
    fun label(step: Step): String = "${ArrowTrial.label(step.icon)}, ${step.meters} m"

    /** What the screen writes for [step] in the app's [language]: the icon byte and its name ([ArrowTrial.label]), and the distance. */
    fun label(step: Step, language: String, words: ArrowTrial.LabelWords): String = "${ArrowTrial.label(step.icon, language, words)}, ${step.meters} m"
}
