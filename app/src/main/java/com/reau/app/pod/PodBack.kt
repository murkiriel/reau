package com.reau.app.pod

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

/** What the row "Permitir que o REau volte sozinho" of the Pod's data screen shows: nothing, the offer, the offer again after a refusal or a search that found nothing, or that it is allowed. */
enum class PodBackRow { HIDDEN, OFFER, RETRY, NOT_FOUND, DONE }

/** How the system's window of the association ended. */
enum class PodBackOutcome { CREATED, REFUSED, NOT_FOUND, FAILED }

/** What the system's companion-device service says and does for the Pod; the Android side is [AndroidPodCompanion], the tests have a fake. */
interface PodCompanionPort {
    /** Whether this phone has the service at all (some do not). */
    val supported: Boolean

    /** Whether REau has an association already: with any device, since the one REau asks for is the Pod. */
    fun associated(): Boolean

    /** Starts the system's search and window; [done] is told once how it ended. */
    fun associate(done: (PodBackOutcome) -> Unit)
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
    /** The row of the screen for what is known. A phone without the service, a mode that is not the Pod's, or no Pod kept: no row. */
    fun row(podMode: Boolean, podKept: Boolean, snapshot: PodBackSnapshot): PodBackRow = when {
        !podMode || !podKept || !snapshot.supported -> PodBackRow.HIDDEN
        snapshot.associated -> PodBackRow.DONE
        snapshot.notFound -> PodBackRow.NOT_FOUND
        snapshot.refused -> PodBackRow.RETRY
        else -> PodBackRow.OFFER
    }

    /** Why a tap did or did not open the system's window. */
    enum class Verdict { ASK, NOT_POD_MODE, NOT_SUPPORTED, ALREADY_THERE, BUSY }

    /** Whether a tap opens the window: only in the Pod's mode, on a phone that has the service, with no association yet and no window already open. A refusal before does not stop a tap: it is the rider who asks again. */
    fun verdict(podMode: Boolean, snapshot: PodBackSnapshot, busy: Boolean): Verdict = when {
        !podMode -> Verdict.NOT_POD_MODE
        !snapshot.supported -> Verdict.NOT_SUPPORTED
        snapshot.associated -> Verdict.ALREADY_THERE
        busy -> Verdict.BUSY
        else -> Verdict.ASK
    }

    /** The snapshot after [outcome]: an association made clears the refusal and the search that found nothing; a refusal is kept; a search that found nothing or failed is told but is no refusal. */
    fun after(snapshot: PodBackSnapshot, outcome: PodBackOutcome): PodBackSnapshot = when (outcome) {
        PodBackOutcome.CREATED -> snapshot.copy(associated = true, refused = false, notFound = false)
        PodBackOutcome.REFUSED -> snapshot.copy(refused = true, notFound = false)
        PodBackOutcome.NOT_FOUND, PodBackOutcome.FAILED -> snapshot.copy(notFound = true)
    }

    /** The ride log's line for each end, no device in it (no address, no name). */
    fun line(outcome: PodBackOutcome): String = when (outcome) {
        PodBackOutcome.CREATED -> "association: created"
        PodBackOutcome.REFUSED -> "association: refused"
        PodBackOutcome.NOT_FOUND -> "association: no pod found"
        PodBackOutcome.FAILED -> "association: failed"
    }

    /** The ride log's line for a tap that opened nothing. */
    fun line(verdict: Verdict): String? = when (verdict) {
        Verdict.ASK, Verdict.NOT_POD_MODE -> null
        Verdict.NOT_SUPPORTED -> "association: not supported"
        Verdict.ALREADY_THERE -> "association: already there"
        Verdict.BUSY -> "association: already asking"
    }
}

/**
 * What the screen follows and the tap does, over the system's service ([port]), the refusal's memory ([memory]) and the ride log ([say]). [refresh] reads the service (it is a call to the
 * system: off the main thread); [ask] is the tap, and tells whether the window was opened.
 */
class PodBackAsk(private val port: PodCompanionPort, private val memory: PodBackMemory, private val say: (String) -> Unit) {
    private val state = MutableStateFlow(PodBackSnapshot())

    @Volatile private var busy = false

    val snapshot: StateFlow<PodBackSnapshot> get() = state

    /** Reads the service and the memory again. */
    fun refresh() {
        val supported = port.supported
        val associated = supported && port.associated()
        state.update { it.copy(supported = supported, associated = associated, refused = memory.refused) }
    }

    /** The rider's tap, in [podMode]. True when the system's window was asked for. */
    fun ask(podMode: Boolean): Boolean {
        val verdict = PodBack.verdict(podMode, state.value, busy)
        if (verdict != PodBack.Verdict.ASK) {
            PodBack.line(verdict)?.let(say)
            return false
        }
        busy = true
        state.update { it.copy(notFound = false) }
        port.associate { outcome ->
            busy = false
            if (outcome == PodBackOutcome.CREATED) memory.refused = false
            if (outcome == PodBackOutcome.REFUSED) memory.refused = true
            state.update { PodBack.after(it, outcome) }
            say(PodBack.line(outcome))
        }
        return true
    }
}
