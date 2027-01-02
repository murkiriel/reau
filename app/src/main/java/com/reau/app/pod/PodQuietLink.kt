package com.reau.app.pod

/** What the phone can say of the link with the pod by itself, with nothing sent to the pod. */
interface PodRadio {
    /** Asks for the strength of the link, which the phone's radio has only of one that is up. The answer is [PodTransport.Listener.onSignal], and it may never come: that too says there is no link ([PodQuietLink]). */
    fun askSignal() {}
}

/** What came of asking about the link ([PodRadio.askSignal]). */
enum class PodSignal {
    /** The phone's radio told how strong the link is: there is one. */
    HEARD,

    /** There is no link to tell of. */
    NONE,

    /** Android did not take the question (busy, or a refusal), which says nothing of the link. */
    NOT_ASKED,
}

/**
 * Whether a link that is ready with nothing to show on it is still there, for [PodSession]. With a screen on, a link that is gone tells by itself: a write does not end. On a quiet one nothing is written, so an end that Android
 * never told of would be a pod that is there for ever: not looked for when it is switched on again, with the projection, which does not turn itself off while the pod is there, on for as long as the battery lasts. So every
 * [EVERY_MS] the phone's radio is asked how strong the link is, which sends the pod nothing.
 *
 * One question without an answer in [ANSWER_MS] is no proof: another app that asks at the same moment can take it, and a pod whose link the phone ends is silent until the next ignition. It takes [MISSES] of them, one after
 * the other, and on a phone that gave an answer before, since Ligar: one that never gives any would have each good link ended for it, and is left as if it had not been asked.
 *
 * No clock, no lock and no thread of its own, as [PodRestSearch].
 */
internal class PodQuietLink(private val radio: PodRadio, private val log: (String) -> Unit) {
    /** When there is something to do next ([tick]): a question, or the end of the wait for its answer. [NEVER] with no quiet link up. */
    var dueMs = NEVER
        private set
    private var waiting = false
    private var misses = 0

    /** The phone's radio told how strong a link was, this one or one before it since Ligar: it is a phone that answers. */
    private var answers = false

    /** What was last told of this link, in the log: a line for each change, and not one for each question. */
    private var said: PodSignal? = null

    /** There is a quiet link: the first question comes [EVERY_MS] after the first time this is said of it. */
    fun begin(now: Long) {
        if (dueMs == NEVER) dueMs = now + EVERY_MS
    }

    /** There is none any more: something is to be shown, or the link is over. The answer still on its way is nobody's. */
    fun end() {
        dueMs = NEVER
        waiting = false
        misses = 0
        said = null
    }

    fun isDue(now: Long): Boolean = dueMs != NEVER && now >= dueMs

    /** What is due now: the question is asked, or the wait for its answer is over. True when the link is to be taken as gone. */
    fun tick(now: Long): Boolean {
        if (waiting) return answered(PodSignal.NONE, now)
        waiting = true
        dueMs = now + ANSWER_MS
        radio.askSignal()
        return false
    }

    /** The answer came; true when the link is to be taken as gone. One that nobody waits for, late or of another link, is not heard. */
    fun answered(signal: PodSignal, now: Long): Boolean {
        if (!waiting) return false
        waiting = false
        dueMs = now + EVERY_MS
        when (signal) {
            PodSignal.HEARD -> {
                answers = true
                misses = 0
            }
            PodSignal.NONE -> if (answers) misses++
            PodSignal.NOT_ASKED -> Unit
        }
        if (signal != said) log("pod: nothing to show, and the phone's radio ${words(signal)}")
        said = signal
        return misses >= MISSES
    }

    private fun words(signal: PodSignal): String = when (signal) {
        PodSignal.HEARD -> "says the link is up"
        PodSignal.NONE -> "has no answer about the link"
        PodSignal.NOT_ASKED -> "could not be asked about the link"
    }

    companion object {
        const val NEVER = -1L

        /** How often the link is asked about: seldom enough to cost nothing, and a small part of the hour the projection stays on with no pod. */
        const val EVERY_MS = 2 * 60_000L

        /** How long an answer is waited for. The radio has it at once. */
        const val ANSWER_MS = 5_000L
        const val MISSES = 2
    }
}
