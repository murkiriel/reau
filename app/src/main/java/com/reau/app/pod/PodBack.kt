package com.reau.app.pod

import android.app.Activity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.atomic.AtomicInteger

/** What the row "Voltar sozinho ao REau" of the Pod's data screen shows: nothing, the fixed notice to turn REau off first ([STOP_FIRST], button disabled), the offer, the offer again after a refusal or a search that found nothing, or that it is allowed. */
enum class PodBackRow { HIDDEN, STOP_FIRST, OFFER, RETRY, NOT_FOUND, DONE }

/** How the system's window of the association ended. */
enum class PodBackOutcome { CREATED, REFUSED, NOT_FOUND, FAILED }

/** What the system's companion-device service says and does for the Pod; the Android side is [AndroidPodCompanion], the tests have a fake. */
interface PodCompanionPort {
    /** Whether this phone has the service at all (some do not). */
    val supported: Boolean

    /** Whether REau has an association already: with any device, since the one REau asks for is the Pod. */
    fun associated(): Boolean

    /**
     * Starts the system's search and window. [opened] is told when the window is open (the rider is choosing: from then on only its result matters); [done] is told once how it ended.
     */
    fun associate(opened: () -> Unit, done: (PodBackOutcome) -> Unit)

    /** Gives the search up: an offer of the window that comes later opens nothing, and nothing more is told of this search. */
    fun abandon()
}

/** The rider's refusal, kept on the phone so the next screen does not offer as if nothing was said. */
interface PodBackMemory {
    var refused: Boolean
}

/** What the screen knows of the association. [notFound] is only the last search's end, not kept after the app closes. */
data class PodBackSnapshot(val supported: Boolean = false, val associated: Boolean = false, val refused: Boolean = false, val notFound: Boolean = false)

/**
 * The decisions of the "association" of REau with the Pod (Android's companion-device manager), whose reason is that Android lets an app with such an association start its screen from the
 * background: after the wake of Android Auto REau comes back to the front by itself, without the rider tapping Back. Nothing here is Android; [PodBackAsk] does what these say.
 *
 * It is the Pod's mode only: the dash's mode never reads or asks anything of it. And it is asked by the rider, never by a Ligar: the system's window looks for the Pod while it advertises (a few
 * seconds after the ignition, before REau connects), so it has to be a thing the rider chooses to do at that moment.
 */
object PodBack {
    /**
     * The row of the screen for what is known. A phone without the service, a mode that is not the Pod's, or no Pod kept: no row. With the projection on ([running]) and no association yet,
     * the notice to turn REau off first: REau's own connection to the Pod takes the Pod off the air, and the system's search could not find it.
     */
    fun row(podMode: Boolean, podKept: Boolean, snapshot: PodBackSnapshot, running: Boolean = false): PodBackRow = when {
        !podMode || !podKept || !snapshot.supported -> PodBackRow.HIDDEN
        snapshot.associated -> PodBackRow.DONE
        running -> PodBackRow.STOP_FIRST
        snapshot.notFound -> PodBackRow.NOT_FOUND
        snapshot.refused -> PodBackRow.RETRY
        else -> PodBackRow.OFFER
    }

    /** Why a tap did or did not open the system's window. */
    enum class Verdict { ASK, NOT_POD_MODE, NOT_SUPPORTED, ALREADY_THERE, RUNNING, BUSY }

    /** Whether a tap opens the window: only in the Pod's mode, on a phone that has the service, with no association yet, REau turned off ([running] false) and no window already open. A refusal before does not stop a tap: it is the rider who asks again. */
    fun verdict(podMode: Boolean, snapshot: PodBackSnapshot, busy: Boolean, running: Boolean = false): Verdict = when {
        !podMode -> Verdict.NOT_POD_MODE
        !snapshot.supported -> Verdict.NOT_SUPPORTED
        snapshot.associated -> Verdict.ALREADY_THERE
        running -> Verdict.RUNNING
        busy -> Verdict.BUSY
        else -> Verdict.ASK
    }

    /** The snapshot after [outcome]: an association made clears the refusal and the search that found nothing; a refusal is kept; a search that found nothing or failed is told but is no refusal. */
    fun after(snapshot: PodBackSnapshot, outcome: PodBackOutcome): PodBackSnapshot = when (outcome) {
        PodBackOutcome.CREATED -> snapshot.copy(associated = true, refused = false, notFound = false)
        PodBackOutcome.REFUSED -> snapshot.copy(refused = true, notFound = false)
        PodBackOutcome.NOT_FOUND, PodBackOutcome.FAILED -> snapshot.copy(notFound = true)
    }

    /** How the system's window ended by its result code: confirmed is made, closed by the rider is a refusal, and any other code is a failed attempt (it is not a refusal and is not kept as one). */
    fun outcomeOf(resultCode: Int): PodBackOutcome = when (resultCode) {
        Activity.RESULT_OK -> PodBackOutcome.CREATED
        Activity.RESULT_CANCELED -> PodBackOutcome.REFUSED
        else -> PodBackOutcome.FAILED
    }

    /**
     * The longest the tap waits for the window to open (the system's search for the Pod, up to its offer of the window); after it the search is given up and the tap is free again. Once the
     * window is open the rider is choosing and its result is waited for with no limit.
     */
    const val ANSWER_WAIT_MS = 60_000L

    /** The ride log's line for each end, no device in it (no address, no name). */
    fun line(outcome: PodBackOutcome): String = when (outcome) {
        PodBackOutcome.CREATED -> "association: created"
        PodBackOutcome.REFUSED -> "association: refused"
        PodBackOutcome.NOT_FOUND -> "association: no pod found"
        PodBackOutcome.FAILED -> "association: failed"
    }

    /** The ride log's line for a window whose answer did not come in time. */
    const val LINE_NO_ANSWER = "association: no answer"

    /** The ride log's line for a tap that opened nothing. */
    fun line(verdict: Verdict): String? = when (verdict) {
        Verdict.ASK, Verdict.NOT_POD_MODE -> null
        Verdict.NOT_SUPPORTED -> "association: not supported"
        Verdict.ALREADY_THERE -> "association: already there"
        Verdict.RUNNING -> "association: projection running"
        Verdict.BUSY -> "association: already asking"
    }
}

/**
 * One run of the system's window, with no Android in it ([C] is what the system hands to open the window): the offer is shown once whichever name the system calls it by, and the run ends once,
 * by the first of the association made, the window's result or a failure. [launch] shows the window, [opened] is told it is open, [done] is told the end. A run given up ([cancel]) shows nothing
 * more and tells nothing more.
 */
class PodAssociationRun<C : Any>(
    private val launch: (C) -> Unit,
    private val opened: () -> Unit,
    private val done: (PodBackOutcome) -> Unit,
) {
    private var shown = false

    @Volatile var finished = false
        private set

    /** The system offers the window: shown the first time only; a window that cannot be shown is a failed attempt. */
    @Suppress("TooGenericExceptionCaught") // whatever starting the window throws is a failed attempt, not a crash
    fun offered(chooser: C) {
        if (shown || finished) return
        shown = true
        try {
            launch(chooser)
        } catch (_: Exception) {
            end(PodBackOutcome.FAILED)
            return
        }
        opened()
    }

    /** The run is given up: its late offer opens nothing and its end is not told. */
    fun cancel() {
        finished = true
    }

    /** The association was made (the system says so). */
    fun created() = end(PodBackOutcome.CREATED)

    /** The search ended with nothing, or timed out (the system says so). */
    fun nothingFound() = end(PodBackOutcome.NOT_FOUND)

    /** The system could not do it. */
    fun failed() = end(PodBackOutcome.FAILED)

    /** The window ended with [resultCode] ([PodBack.outcomeOf]). */
    fun answered(resultCode: Int) = end(PodBack.outcomeOf(resultCode))

    private fun end(outcome: PodBackOutcome) {
        if (finished) return
        finished = true
        done(outcome)
    }
}

/**
 * What the screen follows and the tap does, over the system's service ([port]), the refusal's memory ([memory]) and the ride log ([say]). [refresh] reads the service (it is a call to the
 * system: off the main thread); [ask] is the tap, and tells whether the window was opened. [later] runs a step after a time and gives back what drops it: the watch that gives the search up
 * when the window does not open ([PodBack.ANSWER_WAIT_MS]) and is dropped when it does. What the system says of a search given up is read again with [refresh], run by [offMain].
 */
class PodBackAsk(
    private val port: PodCompanionPort,
    private val memory: PodBackMemory,
    private val say: (String) -> Unit,
    private val later: (Long, () -> Unit) -> () -> Unit = { _, _ -> {} },
    private val offMain: (() -> Unit) -> Unit = { it() },
) {
    private val state = MutableStateFlow(PodBackSnapshot())
    private val generation = AtomicInteger()

    @Volatile private var busy = false

    val snapshot: StateFlow<PodBackSnapshot> get() = state

    /**
     * Reads the service and the memory again. What an answer applied meanwhile has set is not undone by a read that began before it: then the read only raises (an association it finds is
     * kept, one it does not find is not taken away).
     */
    fun refresh() {
        val began = generation.get()
        val supported = port.supported
        val associated = supported && port.associated()
        val refused = memory.refused
        state.update {
            if (generation.get() == began) {
                it.copy(supported = supported, associated = associated, refused = refused)
            } else {
                it.copy(supported = supported, associated = it.associated || associated)
            }
        }
    }

    /** The rider's tap, in [podMode], with the projection [running] or not. True when the system's window was asked for. */
    fun ask(podMode: Boolean, running: Boolean = false): Boolean {
        val verdict = PodBack.verdict(podMode, state.value, busy, running)
        if (verdict != PodBack.Verdict.ASK) {
            PodBack.line(verdict)?.let(say)
            return false
        }
        busy = true
        val mine = generation.incrementAndGet()
        val notFoundBefore = state.value.notFound
        state.update { it.copy(notFound = false) }
        var windowOpen = false
        val dropWatch = later(PodBack.ANSWER_WAIT_MS) {
            if (!windowOpen && generation.compareAndSet(mine, mine + 1)) {
                port.abandon()
                busy = false
                state.update { it.copy(notFound = notFoundBefore) }
                say(PodBack.LINE_NO_ANSWER)
            }
        }
        port.associate(
            opened = {
                windowOpen = true
                dropWatch()
            },
            done = { outcome ->
                if (!generation.compareAndSet(mine, mine + 1)) {
                    // An answer of a search that was given up: the rider's refusal still counts when no newer tap began, and whatever it did in the system is read again.
                    if (outcome == PodBackOutcome.REFUSED && generation.get() == mine + 1) memory.refused = true
                    offMain { refresh() }
                    return@associate
                }
                dropWatch()
                busy = false
                if (outcome == PodBackOutcome.CREATED) memory.refused = false
                if (outcome == PodBackOutcome.REFUSED) memory.refused = true
                state.update { PodBack.after(it, outcome) }
                say(PodBack.line(outcome))
            },
        )
        return true
    }
}
