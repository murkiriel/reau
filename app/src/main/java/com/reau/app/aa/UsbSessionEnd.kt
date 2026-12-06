package com.reau.app.aa

import android.os.SystemClock

/**
 * Android Auto closes the session of its head unit server at every change of the phone's USB (a cable plugged or unplugged, the data
 * link configured): the log of 11/11/2026 shows `Closing 1 FDs due to USB disconnect` on its side and, on REau's, `Connection closed (EOF)`
 * 15 to 50 ms after the `[system] usb …` line. Nothing REau did ended it, so this end is said for what it is ([line]).
 *
 * The server is NOT ready again at once, not with the Android Auto of 28/11/2026 (18.1): a dial made 150 to 450 ms after the close (what REau
 * did until 0.4.0) is accepted while Android Auto is still tearing the old session down, and its server stays mute until the rider stops and starts it
 * by hand (3 of 3 in that ride, against 14 of 14 dials that worked with the older versions). So the first dial after the end waits for the port to
 * settle ([waitAfterDropMs], [SETTLE_MS] counted from the change), and no dial at all is made until the USB has been quiet that long ([awaitSettled]):
 * a second change during the wait (plugged, unplugged and plugged again) starts the count over. A change that Android Auto survives (a wall charger,
 * "ac": the session of 21/11/2026 lived through four of them) ends no session and so makes no dial to wait for. Measured on Android Auto's
 * behaviour; the wait is a number to adjust with the ride logs, which say it ([AaReceiver]'s dial lines).
 *
 * A session end counts only when it comes within [windowMs] of a change, and a change explains one end ([explain] takes it).
 * The clock is a parameter: elapsed realtime in the app, a counter in the tests.
 */
internal class UsbSessionEnd(private val clock: () -> Long, private val windowMs: Long = WINDOW_MS, private val settleMs: Long = SETTLE_MS) {
    private val lock = Any()
    private var changedAtMs: Long? = null
    private var lastChangeAtMs: Long? = null
    private var changes = 0
    private val listeners = java.util.concurrent.CopyOnWriteArraySet<() -> Unit>()

    /** The phone's USB changed now; whoever [listen]s is told. */
    fun changed() {
        synchronized(lock) {
            val now = clock()
            changedAtMs = now
            lastChangeAtMs = now
            changes++
        }
        listeners.forEach { it() }
    }

    /** How many changes there have been, from the start of the process: a stretch of the link counts from the number it began at. */
    val changeCount: Int get() = synchronized(lock) { changes }

    /** How long ago the USB last changed; null when it never did (or the clock went back). */
    fun sinceLastChangeMs(): Long? = synchronized(lock) { lastChangeAtMs?.let { clock() - it }?.takeIf { it >= 0 } }

    /** Whether the USB changed at [atMs] or later (the clock of this object). */
    fun changedSince(atMs: Long): Boolean = synchronized(lock) { lastChangeAtMs?.let { it >= atMs } == true }

    /** How long until the USB has been quiet for [SETTLE_MS]: 0 when it already has, or never changed. */
    fun settleLeftMs(): Long = sinceLastChangeMs()?.let { (settleMs - it).coerceAtLeast(0L) } ?: 0L

    /** [onChange] is called at each change of the USB, on the thread that heard it. */
    fun listen(onChange: () -> Unit) {
        listeners.add(onChange)
    }

    /** [listen]'s end. */
    fun unlisten(onChange: () -> Unit) {
        listeners.remove(onChange)
    }

    /**
     * Waits through [sleep] until the USB has been quiet for [SETTLE_MS], the count starting over at each change that comes meanwhile, and says through [say]
     * what it does. A USB that never stops changing (a loose plug) is not waited for beyond [MAX_SETTLE_WAIT_MS]. Returns how long it waited.
     */
    fun awaitSettled(sleep: (Long) -> Unit, say: (String) -> Unit): Long {
        var waited = 0L
        var seen = changeCount
        while (waited < MAX_SETTLE_WAIT_MS) {
            val left = settleLeftMs()
            if (left <= 0L) break
            when {
                waited == 0L -> say(settlingLine(sinceLastChangeMs() ?: 0L, left))
                changeCount != seen -> say(restartLine(left))
            }
            seen = changeCount
            sleep(left)
            waited += left
        }
        if (settleLeftMs() > 0L) say(giveUpLine(waited)) else if (waited > 0L) say(settledLine(waited))
        return waited
    }

    /** A session ended now: what that means, said through [say] (the log) when it follows a USB change. */
    fun noteEnd(say: (String) -> Unit): Ending = explain().also { ending -> ending.line?.let(say) }

    /** What a session end that happens now means: [Ending.NOT_USB] when no change came just before it. */
    fun explain(): Ending = synchronized(lock) {
        val at = changedAtMs ?: return Ending.NOT_USB
        val since = clock() - at
        if (since < 0 || since > windowMs) return Ending.NOT_USB
        changedAtMs = null
        Ending(sinceMs = since)
    }

    /** How a session ended, with regard to the USB: [sinceMs] after a change of it, or null when it did not follow one. */
    class Ending(val sinceMs: Long?) {
        /** The line for the log, null when the end did not follow a USB change. */
        val line: String?
            get() = sinceMs?.let { line(it) }

        /**
         * The wait before the first dial after the end: the rest of [SETTLE_MS] counted from the USB change after one (the dial of 150 ms of 0.4.0 found
         * Android Auto still tearing the session down), [normalMs] after any other end.
         */
        fun waitAfterDropMs(normalMs: Long): Long = if (sinceMs != null) (SETTLE_MS - sinceMs).coerceAtLeast(0L) else normalMs

        /** Waits through [sleep] what [waitAfterDropMs] says; a wait of none does not call it. */
        fun pauseAfterDrop(normalMs: Long, sleep: (Long) -> Unit) {
            val wait = waitAfterDropMs(normalMs)
            if (wait > 0) sleep(wait)
        }

        companion object {
            val NOT_USB = Ending(null)
        }
    }

    companion object {
        /** A session that ends within this long after a change of the USB ended because of it. */
        const val WINDOW_MS = 1_000L

        /** No dial is made until the USB has been quiet this long (the owner's choice of 28/11/2026, to be tuned with the ride logs). */
        const val SETTLE_MS = 3_000L

        /** The most a dial is held back for a USB that keeps changing: past it Android Auto is dialled anyway. */
        const val MAX_SETTLE_WAIT_MS = 30_000L

        /** The one in the app, fed by SystemEvents and read by the receivers. */
        val shared = UsbSessionEnd({ SystemClock.elapsedRealtime() })

        internal fun settlingLine(sinceMs: Long, leftMs: Long) =
            "AaReceiver: the USB changed $sinceMs ms ago: no dial until it has been quiet for ${SETTLE_MS} ms ($leftMs ms to go)"

        internal fun restartLine(leftMs: Long) =
            "AaReceiver: the USB changed again during the wait: the count of ${SETTLE_MS} ms starts over ($leftMs ms to go)"

        internal fun settledLine(waitedMs: Long) = "AaReceiver: the USB has settled after a wait of $waitedMs ms: dialling now"

        internal fun giveUpLine(waitedMs: Long) = "AaReceiver: the USB has not stopped changing for $waitedMs ms: dialling Android Auto anyway"

        internal fun line(sinceMs: Long) =
            "AaReceiver: the Android Auto session ended $sinceMs ms after the USB changed (Android Auto closes its sessions on every USB change)"
    }
}
