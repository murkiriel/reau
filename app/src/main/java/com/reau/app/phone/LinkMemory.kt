package com.reau.app.phone

/**
 * What the two other ways of opening the headset's link ([VoiceLinkWatch]) came to in the listenings before, for as long as the app's process lives: one that does not work on
 * this phone is not gone through again at every speech, where it only puts off the next one or makes the headset beep.
 *
 * What counts as a failure is a way that had its time, with the listening still open, and brought no link or lost it, or a mode that another kept or took back. [FAILURES] in a
 * row skip that way, for [FORGET_MS]: it may have been the headset's doing and not the phone's, and a way skipped by mistake costs the headset's microphone.
 *
 * A listening that closes before its way had its time is no failure: people do say two words, or give up. But [CLOSED_AT_ONCE] in a row closed within [AT_ONCE_MS] of REau taking
 * the audio mode are taken for an assistant that stops listening when it loses its mode. That would leave it deaf, so the mode is then left alone until the process ends, and the
 * phone's own microphone goes on.
 */
internal class LinkMemory(private val clockMs: () -> Long) {
    private val mode = InARow(FAILURES, FORGET_MS)
    private val closedAtOnce = InARow(CLOSED_AT_ONCE, Long.MAX_VALUE)
    private val recognition = InARow(FAILURES, FORGET_MS)

    /** Why the audio mode is not to be taken now, for the log; null when it may be. */
    val noMode: String?
        get() = when {
            closedAtOnce.enough() -> "the last $CLOSED_AT_ONCE listenings closed as soon as it was taken"
            mode.enough() -> "it opened no link the last $FAILURES times"
            else -> null
        }

    /** The same for voice recognition. */
    val noRecognition: String? get() = if (recognition.enough()) "it opened no link the last $FAILURES times" else null

    /** REau let the audio mode go [heldMs] after taking it. [worked]: whether the headset took; null when the listening closed before that could be told. */
    fun modeEnded(heldMs: Long, worked: Boolean?) {
        mode.count(worked)
        if (heldMs >= AT_ONCE_MS) closedAtOnce.clear() else if (worked != false) closedAtOnce.add()
    }

    fun recognitionEnded(worked: Boolean?) = recognition.count(worked)

    /** How many times in a row something happened, forgotten [forgetMs] after the last. */
    private inner class InARow(private val limit: Int, private val forgetMs: Long) {
        private var times = 0
        private var lastMs = 0L

        @Synchronized
        fun enough(): Boolean = times >= limit && clockMs() - lastMs < forgetMs

        @Synchronized
        fun add() {
            times = if (clockMs() - lastMs < forgetMs) times + 1 else 1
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
        const val AT_ONCE_MS = 1_000L
    }
}
