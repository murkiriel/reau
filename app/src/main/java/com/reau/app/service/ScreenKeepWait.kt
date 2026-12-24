package com.reau.app.service

/**
 * When [ScreenKeeper] lights a screen that went off, with no Android in it. The rule of "Modo de bloqueio do REau" is to light it at once, so the phone's own task killer never finds
 * REau in the background with the screen off for ~5 minutes. One case waits: when REau's dark screen is KNOWN not to be in front (the rider is in another app: nothing of REau would show,
 * and a full-brightness phone screen every ~10 s only heats it and drains it), the screen is let stay off and lit when it has been off for [NOT_FRONT_RELIGHT_AFTER_MS], far inside the
 * killer's 5 minutes. Everything else is as it always was, at once: the first light of a projection, REau in front, the dash back, the safety tick's dark retry, the function's start.
 *
 * "Known not in front" is the last look at the front that follows each light ([ScreenKeeper.checkFront]) saying so, AND the app's activity not resumed now, AND the activity not
 * resumed at all since that look ([ScreenKeepFront.resumeCount]): a rider who came back to REau since is not taken for being in another app. The wait is a pure function of how long
 * the screen has been off ([remainingMs]), read from the clock at every entry (the display's event, the wait's own timer, the safety tick), so no timer that comes late can make it longer.
 * The screen off by the proximity lock, the pause of the rider and the dash's absence are [ScreenKeepPolicy]'s, as they were: this never lights what the policy holds back.
 */
internal object ScreenKeepWait {
    /** How long a screen that went off with REau known not to be in front stays off before it is lit again. */
    const val NOT_FRONT_RELIGHT_AFTER_MS = 60_000L

    /** The latest the light comes after the wait, whichever timer comes late: the safety tick's period ([ScreenKeepPolicy.TICK_MS]) and a second. */
    const val LATE_TOLERANCE_MS = ScreenKeepPolicy.TICK_MS + 1_000L

    /** The longest the policy lets a screen stay off with the function on and the projection running (the proximity lock, the rider's pause and the dash's absence aside). */
    const val MAX_DARK_MS = NOT_FRONT_RELIGHT_AFTER_MS + LATE_TOLERANCE_MS

    /**
     * How much longer the light waits, in milliseconds (0: light now), for a light asked by [reason] when the screen has been off for [offForMs]. Only the screen going off waits, and
     * only with [confirmedNotFront]; the wait ends when the screen has been off for [NOT_FRONT_RELIGHT_AFTER_MS], and never goes beyond it (a clock that went back asks the whole wait).
     */
    fun remainingMs(reason: String, confirmedNotFront: Boolean, offForMs: Long): Long =
        if (reason == ScreenKeepPolicy.REASON_SCREENOFF && confirmedNotFront) {
            (NOT_FRONT_RELIGHT_AFTER_MS - offForMs.coerceAtLeast(0L)).coerceAtLeast(0L)
        } else {
            0L
        }

    /** The line of a light that is put off because REau is not in front; written once for each time the screen goes off. */
    const val WAIT_LINE = "light wait not-front 60s"

    /**
     * What the keeper remembers of the waits, on the clock [now] (the keeper's own, the one of `elapsedRealtime`): the last look at the front, the screen's current time off, the count of
     * lights at once and after a wait for the summary, and the longest time the screen was seen off. Every call is on the main thread.
     */
    class Wait(private val now: () -> Long) {
        private var lastNotFront: Boolean? = null
        private var resumeCountAtLook = 0
        private var offAtMs: Long? = null
        private var notedFor: Long? = null
        private var immediate = 0
        private var waited = 0
        private var late = 0
        private var longestMs = 0L

        /** A wait is on (the screen went off and its light was put off): the safety tick asks again, and the keeper's timer too. */
        var waiting = false
            private set

        /**
         * The last look at the front, [ScreenKeeper.FRONT_CHECK_MS] after a light: the activity was [resumed] then, and had been resumed [resumeCount] times in all. With the display not on
         * ([displayOn] false) the look says nothing (the activity pauses when the screen goes off, with REau in front or not): the front is then not known, and the next light is at once.
         */
        fun frontSeen(resumed: Boolean, resumeCount: Int, displayOn: Boolean = true) {
            lastNotFront = if (displayOn) !resumed else null
            resumeCountAtLook = resumeCount
        }

        /** Whether REau is known not to be in front now ([activityResumed] and [resumeCount] are the activity's, read this moment). The first light of a projection never is. */
        fun confirmedNotFront(activityResumed: Boolean, resumeCount: Int): Boolean =
            lastNotFront == true && !activityResumed && resumeCount == resumeCountAtLook

        /** The screen went off now. */
        fun off() {
            offAtMs = now()
            waiting = false
            notedFor = null
        }

        /** How long the screen has been off, in milliseconds (0 when it is not known to be). */
        fun offForMs(): Long = offAtMs?.let { (now() - it).coerceAtLeast(0L) } ?: 0L

        /** The light was put off because of [remainingMs]: the line to write the first time of an off, null after. */
        fun waitedNow(): String? {
            waiting = true
            if (notedFor == offAtMs) return null
            notedFor = offAtMs
            return WAIT_LINE
        }

        /** The policy held the light back when the wait was over (the proximity lock, the pause, the dash away): the wait is over, and the policy's own ways of asking again go on. */
        fun settled() {
            waiting = false
        }

        /**
         * The screen was lit by the keeper: counted as a light at once or after a wait. Returns the line to write (`light late after=Ns`) when a light after a wait came with the screen
         * off for more than [MAX_DARK_MS] (a timer, and the tick, that came very late), and counts it for the summary; null otherwise.
         */
        fun lit(): String? {
            val darkMs = offForMs()
            var line: String? = null
            if (waiting) {
                waited++
                if (darkMs > MAX_DARK_MS) {
                    late++
                    line = "light late after=${darkMs / 1_000L}s"
                }
            } else {
                immediate++
            }
            waiting = false
            return line
        }

        /** The screen was seen on (for any reason, the light's or another): the wait is over and the time it was off is counted. */
        fun on() {
            offAtMs?.let { longestMs = maxOf(longestMs, (now() - it).coerceAtLeast(0L)) }
            offAtMs = null
            waiting = false
        }

        /** The summary line of the projection (lights at once, lights after a wait, the longest time off, in seconds), null when nothing was lit and the screen never went off. */
        fun summaryLine(): String? {
            val longest = maxOf(longestMs, offForMs())
            if (immediate == 0 && waited == 0 && longest == 0L) return null
            return "light summary now=$immediate waited=$waited late=$late longest=${longest / 1_000L}s"
        }

        /** The function ended: the next projection begins with nothing known. */
        fun reset() {
            lastNotFront = null
            resumeCountAtLook = 0
            offAtMs = null
            notedFor = null
            waiting = false
            immediate = 0
            waited = 0
            late = 0
            longestMs = 0L
        }
    }
}
