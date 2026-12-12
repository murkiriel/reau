package com.reau.app.pod

/**
 * The one writer to the pod: a serial queue with one write in flight at a time, [MIN_GAP_MS] between the end of a write (its callback) and the start of the next, the control frames
 * (handshake, PIN, clock, call) first and then the screen. There is a single slot for the screen: a newer one replaces one that has not been written, so
 * a slow link never builds up a queue of old arrows. A frame whose write failed goes back where it was, for [PodSession] to decide when to give up.
 *
 * Not thread-safe by itself: [PodSession] calls it under its own lock.
 */
internal class PodWriter(private val transport: PodTransport, private val log: (String) -> Unit = {}) {
    private val control = ArrayDeque<ByteArray>()
    private var screen: ByteArray? = null
    private var inFlight: ByteArray? = null
    private var inFlightIsScreen = false

    /** When the write in flight started, [NEVER] when none is. */
    var inFlightSinceMs = NEVER
        private set

    /** When the last write ended (well or not); the gap counts from here. */
    private var lastEndMs = NEVER
    private var inFlightForgotten = false

    /** When the last screen frame started to be written ([NEVER] before the first). */
    var lastScreenStartMs = NEVER
        private set

    /** When a write last ended well ([NEVER] before the first); the session sets it to now when a link comes up or a quiet one is wanted again, so the watchdog counts from there. */
    var lastOkMs = NEVER

    /** The writes that have failed in a row. */
    var failures = 0
        private set

    /** How many frames [PodProtocol.isSendable] kept from going out. */
    var refused = 0
        private set

    /** How many screen frames were written well, over the writer's life (what a stats line reports). */
    var screensWritten = 0
        private set

    /** How many screens were put up and taken by a newer one before they were written. */
    var screensReplaced = 0
        private set

    /** How many writes ended badly, over the writer's life (the count in [failures] starts over at each good write). */
    var failuresTotal = 0
        private set

    private var sentLast: ByteArray? = null
    private var sentLastWasScreen = false

    /** The last screen frame that was written. */
    var lastScreen: ByteArray? = null
        private set

    val hasPending: Boolean get() = control.isNotEmpty() || screen != null

    /** Nothing waits and nothing is in flight. */
    val idle: Boolean get() = inFlight == null && !hasPending

    /** Queues a control frame behind the ones already there. */
    fun queue(frame: ByteArray) {
        control.addLast(frame)
    }

    /** The screen to write next: null takes the waiting one back. */
    fun setScreen(frame: ByteArray?) {
        if (frame != null && screen != null) screensReplaced++
        screen = frame
    }

    /** Whether a screen frame waits to be written. */
    val screenWaits: Boolean get() = screen != null

    /** Starts the next write when none is in flight and the gap has passed; false when a write was tried and the transport refused it. */
    fun pump(now: Long): Boolean {
        if (inFlight != null || (lastEndMs != NEVER && now - lastEndMs < MIN_GAP_MS)) return true
        val next = nextAllowed() ?: return true
        val frame = next.first
        val isScreen = next.second
        inFlight = frame
        inFlightIsScreen = isScreen
        inFlightSinceMs = now
        inFlightForgotten = false
        if (isScreen) lastScreenStartMs = now
        val started = transport.write(frame)
        if (!started) endFlight(ok = false, now = now)
        return started
    }

    /**
     * The next frame to write and whether it is a screen, or null when nothing is left. A frame that [PodProtocol.isSendable] refuses (a first byte of the
     * update channel, a size or a CRC that is wrong) is dropped here, the last place before the transport, and counted in [refused].
     */
    private fun nextAllowed(): Pair<ByteArray, Boolean>? {
        var found: Pair<ByteArray, Boolean>? = null
        while (found == null && hasPending) {
            val queued = control.removeFirstOrNull()
            val frame = queued ?: screen?.also { screen = null } ?: break
            if (PodProtocol.isSendable(frame)) {
                found = frame to (queued == null)
            } else {
                refused++
                log("pod: a frame that must not be sent was dropped (first byte ${frame.firstOrNull()?.toInt()?.and(0xFF)}, ${frame.size} bytes)")
            }
        }
        return found
    }

    /** The write that was in flight ended. A write nobody started (a stale callback) is ignored: false. */
    fun onWritten(ok: Boolean, now: Long): Boolean {
        if (inFlight == null) return false
        endFlight(ok, now)
        return true
    }

    private fun endFlight(ok: Boolean, now: Long) {
        val frame = inFlight ?: return
        val wasScreen = inFlightIsScreen
        inFlight = null
        inFlightSinceMs = NEVER
        lastEndMs = now
        if (ok) {
            failures = 0
            lastOkMs = now
            sentLast = frame
            sentLastWasScreen = wasScreen
            if (wasScreen) screensWritten++
            if (wasScreen && !inFlightForgotten) lastScreen = frame
        } else {
            failures++
            failuresTotal++
            putBack(frame, wasScreen)
        }
    }

    private fun putBack(frame: ByteArray, wasScreen: Boolean) {
        if (wasScreen) {
            if (screen == null) screen = frame
        } else {
            control.addFirst(frame)
        }
    }

    /** The pod did not like the last frame: it goes again (a control frame first, a screen only if no newer one waits). */
    fun resendLast() {
        val frame = sentLast ?: return
        putBack(frame, sentLastWasScreen)
    }

    /** Forgets everything waiting and in flight (the link is gone). The screen written last is kept: it says whether the next one is news. */
    fun clear() {
        control.clear()
        screen = null
        inFlight = null
        inFlightSinceMs = NEVER
        failures = 0
        sentLast = null
        lastEndMs = NEVER
    }

    /** Forgets the last screen too (a new link: the pod has seen none). A screen write still in flight does not bring it back when it ends. */
    fun forgetScreen() {
        inFlightForgotten = true
        lastScreen = null
        lastScreenStartMs = NEVER
    }

    /** When the next write may start (the gap), or [NEVER] when nothing waits or one is in flight. */
    val nextStartMs: Long
        get() = when {
            inFlight != null || !hasPending -> NEVER
            lastEndMs == NEVER -> 0L
            else -> lastEndMs + MIN_GAP_MS
        }

    companion object {
        /** The least time from the end of a write to the start of the next one. */
        const val MIN_GAP_MS = 80L
        const val NEVER = -1L
    }
}
