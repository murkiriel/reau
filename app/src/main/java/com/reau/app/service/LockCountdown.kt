package com.reau.app.service

/**
 * The countdown of the "Bloquear a tela" button (0.4.1, the owner's decision of 01/12/2026), with no Android in it; [com.reau.app.ui.IdleLockWatch] does the Android parts
 * and every time here is of one clock, in ms, handed in. The ride log lines are under the tag [ScreenLock.TAG] (`[lock]`).
 *
 * **When it begins.** Each time the projection becomes ready (the button's own condition, [ScreenLock.buttonShown], going from false to true): at the start of a projection and
 * at each return of the dash to "Pronto" after a drop. Only with REau in front, no notice of REau open over the screen and REau's lock not already on at that moment, and only
 * once the button is on the screen ([Run.buttonVisible]: the edge may come while the rider is in the settings, and the count waits for the main screen). The state the
 * activity is created with is not an edge: REau opened in the middle of a ride, with the dash already ready, begins no count.
 *
 * **What it does.** The button fills in [COUNT_MS] and says the seconds left ("Bloqueando em 5", "4"...); at the end REau's lock takes the screen
 * ([ScreenLock.Entry.COUNTDOWN]). A touch on the button during the count locks at once; a touch anywhere else on the screen ([Run.touched]) cancels it and the button goes
 * back to what it was.
 *
 * **After a cancel (the owner's interpretation, written here so it is not lost).** The cancelling touch makes the idle lock ([IdleLock]) a lock of [QUIET_MS] with no touch,
 * instead of the phone's own screen timeout: the touch itself is the first one of the 5 s, and each following touch begins them again. It lasts until the lock takes the screen
 * (by the idle count, by the button, by anything) and then the phone's own screen timeout rules again, as before 0.4.1: the rule is back by the time the rider unlocks, and the
 * next [Run.quiet] comes only from the next cancelled count. It also ends when the dash leaves "Pronto" (the next return is a new count).
 * A count that stops for another reason does not make it quiet: REau leaving the front or the button leaving the screen ([Cancel.quiet] false).
 */
internal object LockCountdown {
    /** How long the button counts, and how long the idle lock is after a cancelled count. */
    const val COUNT_MS = 5_000L
    const val QUIET_MS = 5_000L

    /** The first number the button says. */
    const val SECONDS = (COUNT_MS / 1_000L).toInt()

    /** Why a count stopped without locking, for `countdown cancel reason=...`, and whether it leaves the idle lock quiet. */
    enum class Cancel(val logName: String, val quiet: Boolean) {
        /** A touch anywhere but on the button. */
        TOUCH("touch", true),

        /** A notice of REau opened over the screen: the rider is busy with it. */
        NOTICE("notice", true),

        /** REau left the front. */
        LEFT("left", false),

        /** The button left the screen (the settings opened, the dash left "Pronto", the switch went off). */
        HIDDEN("hidden", false),
    }

    /** The idle lock's length: [QUIET_MS] while it is [quiet], else the phone's own screen timeout [systemMs] as [IdleLock.timeoutMs] reads it. */
    fun idleTimeoutMs(quiet: Boolean, systemMs: Int): Long = if (quiet) QUIET_MS else IdleLock.timeoutMs(systemMs)

    /** The seconds the button says [elapsedMs] into the count: [SECONDS] at the start, 1 for the last second, never 0 or under. */
    fun secondsLeft(elapsedMs: Long): Int = (((COUNT_MS - elapsedMs.coerceIn(0L, COUNT_MS)) + MS_PER_S - 1) / MS_PER_S).toInt().coerceIn(1, SECONDS)

    /** How much of the button's bar is filled [elapsedMs] into the count, 0 to 1. */
    fun fraction(elapsedMs: Long): Float = (elapsedMs.coerceIn(0L, COUNT_MS).toFloat() / COUNT_MS)

    /** Whether a touch at ([x], [y]) is on the button, a rectangle from ([left], [top]) to ([right], [bottom]) in the window's own coordinates. */
    @Suppress("LongParameterList") // the touch and the rectangle: six plain numbers of one geometry
    fun onButton(x: Float, y: Float, left: Float, top: Float, right: Float, bottom: Float): Boolean = x in left..right && y in top..bottom

    /** The line when the count begins: `countdown start 5s`. */
    fun startLine() = "countdown start ${COUNT_MS / MS_PER_S}s"

    /** The line when the count stops without locking: `countdown cancel reason=touch after=2.3s`. */
    fun cancelLine(reason: Cancel, afterMs: Long) = "countdown cancel reason=${reason.logName} after=${seconds(afterMs)}"

    /** The line when the count ends in the lock: `countdown end reason=timeout after=5.0s` (the count ran out) or `reason=tap` (the rider touched the button). */
    fun endLine(byTap: Boolean, afterMs: Long) = "countdown end reason=${if (byTap) "tap" else "timeout"} after=${seconds(afterMs)}"

    private fun seconds(ms: Long): String {
        val tenths = ms.coerceAtLeast(0L) / TENTH_MS
        return "${tenths / TENTHS_PER_S}.${tenths % TENTHS_PER_S}s"
    }

    /**
     * The count and the quiet idle lock that may follow it, as a state with no Android. [say] is given each line of the log. Everything is told by calling it: [follow] with
     * what the screen and the projection say, [buttonVisible] from the button's own composition, [touched] for a touch that is not on the button, [tapped] for one that is,
     * and [finish] when [due] says the count ran out.
     */
    class Run(private val say: (String) -> Unit = {}) {
        private var seeded = false
        private var wasReady = false
        private var pending = false
        private var visible = false
        private var sinceMs: Long? = null

        /** Whether the idle lock is the quiet one ([QUIET_MS]) now. */
        var quiet = false
            private set

        /** When the count began (the clock handed in), or null when it is not counting. The button reads it. */
        val since: Long? get() = sinceMs

        val counting: Boolean get() = sinceMs != null

        /**
         * What the activity knows now: [ready] is the button's own condition ([ScreenLock.buttonShown]), [front] REau in front, [locked] REau's lock on, [notice] a notice of REau
         * open over the screen. The first call only learns what is already so (see the kdoc above); after it, [ready] going up with [front], no [locked] and no [notice] arms a count
         * that begins when the button is on the screen.
         */
        fun follow(ready: Boolean, front: Boolean, locked: Boolean, notice: Boolean, nowMs: Long) {
            if (!seeded) {
                seeded = true
                wasReady = ready
            } else if (ready && !wasReady) {
                wasReady = true
                quiet = false
                pending = front && !locked && !notice
            } else if (!ready && wasReady) {
                wasReady = false
                pending = false
                quiet = false
                stop(Cancel.HIDDEN, nowMs)
            }
            if (locked) {
                sinceMs = null
                quiet = false
            }
            if (!front || locked || notice) pending = false
            if (notice) stop(Cancel.NOTICE, nowMs)
            if (!front) stop(Cancel.LEFT, nowMs)
            begin(nowMs)
        }

        /** The button came on the screen or left it (its composition): a count that was waiting for it begins, one that was running without it stops. */
        fun buttonVisible(visible: Boolean, nowMs: Long) {
            this.visible = visible
            if (!visible) stop(Cancel.HIDDEN, nowMs) else begin(nowMs)
        }

        /** A touch that is not on the button: a count that is running is cancelled, and the idle lock is quiet from here. */
        fun touched(nowMs: Long) = stop(Cancel.TOUCH, nowMs)

        /** The rider touched the button during the count: it ends here (the caller takes the lock at once). */
        fun tapped(nowMs: Long) {
            val since = sinceMs ?: return
            sinceMs = null
            say(endLine(byTap = true, nowMs - since))
        }

        /** Whether the count has run out at [nowMs]. */
        fun due(nowMs: Long): Boolean = sinceMs?.let { nowMs - it >= COUNT_MS } == true

        /** The count ran out: it ends here (the caller takes the lock). */
        fun finish(nowMs: Long) {
            val since = sinceMs ?: return
            sinceMs = null
            say(endLine(byTap = false, nowMs - since))
        }

        private fun begin(nowMs: Long) {
            if (!pending || !visible || sinceMs != null) return
            pending = false
            sinceMs = nowMs
            say(startLine())
        }

        private fun stop(reason: Cancel, nowMs: Long) {
            val since = sinceMs ?: return
            sinceMs = null
            if (reason.quiet) quiet = true
            say(cancelLine(reason, nowMs - since))
        }
    }

    private const val MS_PER_S = 1_000L
    private const val TENTH_MS = 100L
    private const val TENTHS_PER_S = 10L
}
