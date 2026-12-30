package com.reau.app.phone

/**
 * What opening the headset's link by voice recognition ([VoiceLinkWatch]) came to in the listenings before, for as long as the app's process lives: one that does not work on
 * this phone is not gone through again at every speech, where it only puts off the next one or makes the headset beep.
 *
 * What counts as a failure is a start that had its time, with the listening still open, and brought no link that stayed. [FAILURES] in a row skip it, for [FORGET_MS]: it may have
 * been the headset's doing and not the phone's, and one skipped by mistake costs the headset's microphone.
 *
 * A listening that closes before the link had its time is no failure: people do say two words, or give up. But [CLOSED_AT_ONCE] in a row closed within [AT_ONCE_MS] of the start
 * are taken for an assistant that stops listening when the microphone changes under it. That would leave it deaf, so voice recognition is then left alone and the phone's own
 * microphone goes on, but only for [CLOSED_FORGET_MS]: it may just as well have been the rider, cancelling three times. Then one more is let through: if it closes at once too the
 * wait starts over, if it goes on the three are forgotten.
 */
internal class LinkMemory(private val clockMs: () -> Long) {
    private val failed = InARow(FAILURES, FORGET_MS, startsOver = true)
    private val closedAtOnce = InARow(CLOSED_AT_ONCE, CLOSED_FORGET_MS, startsOver = false)

    /** Why voice recognition is not to be started now, for the log; null when it may be. */
    val noRecognition: String?
        get() = when {
            closedAtOnce.enough() -> "the last $CLOSED_AT_ONCE listenings closed as soon as it was started"
            failed.enough() -> "it brought no link that stayed the last $FAILURES times"
            else -> null
        }

    /** Voice recognition ended [heldMs] after it started. [worked]: whether the headset took; null when the listening closed before that could be told. */
    fun recognitionEnded(heldMs: Long, worked: Boolean?) {
        failed.count(worked)
        if (heldMs >= AT_ONCE_MS) closedAtOnce.clear() else if (worked != false) closedAtOnce.add()
    }

    /** How many times in a row something happened: [enough] for [forgetMs] after the last. The count then [startsOver], or stays and the next one is enough by itself. */
    private inner class InARow(private val limit: Int, private val forgetMs: Long, private val startsOver: Boolean) {
        private var times = 0
        private var lastMs = 0L

        @Synchronized
        fun enough(): Boolean = times >= limit && clockMs() - lastMs < forgetMs

        @Synchronized
        fun add() {
            times = if (!startsOver || clockMs() - lastMs < forgetMs) times + 1 else 1
            lastMs = clockMs()
        }

        @Synchronized
        fun clear() {
            times = 0
        }

        fun count(worked: Boolean?) {
            if (worked == true) clear() else if (worked == false) add()
        }
    }

    companion object {
        const val FAILURES = 2
        const val FORGET_MS = 30 * 60_000L
        const val CLOSED_AT_ONCE = 3
        const val CLOSED_FORGET_MS = 5 * 60_000L
        const val AT_ONCE_MS = 1_000L
    }
}
