package com.reau.app.stream

import com.reau.app.data.RideDiagnostics
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong

/**
 * The watch over the way out of the video, one per stream: it looks and writes to the ride log, and only with a [StallReaction] given (the debug build's switch "Reagir à saída de vídeo parada", never a release) does it also act, once,
 * on a stall that lasts (see [StallReaction]); without one it reacts to nothing (no socket reopened, no stream restarted). It exists because of the hole of 14/12/2026, in which
 * the dash kept an old picture for ~24 s while Android Auto sent pictures and the compositor drew them: the thread `DashEncoderOut` sat inside [RtpOutput.onEncoded] for ~13 s and again for ~11 s, the poll of the video
 * loop behind the same monitor, so even the measurement stopped, and nothing in the log said what the thread was waiting for.
 *
 * The marks are volatile numbers written by the threads that do the work (the way out's thread around each buffer, the compositor at each frame it posts, the poll at its start and end), a clock reading each, never a lock:
 * the work waits for nothing of the watch. [tick], called by a thread of its own that depends on none of them, reads the marks: when the compositor has been drawing, the dash is alive (heard just now) and no buffer
 * has come all the way out for [STALL_MS], it writes ONE line for the episode, with the time stopped and the stacks of the threads that matter ([stacks]); when the output comes back, one line with the whole time. Nothing is
 * written while the output flows. The time stopped is also what the window's line of the stream (`out_stall=`) and the projection's summary (`no image=`, [stalledEnded]) say.
 *
 * Pure but for [clockMs], [panelHeardAgoMs], [stacks] and [write], which are given: the JVM tests drive [tick] by hand.
 */
// One small function per mark and per case of the look; the marks are what the threads of the stream call.
@Suppress("TooManyFunctions")
internal class OutputWatch(
    private val clockMs: () -> Long,
    /** How long ago the dash was last heard, or null when it was never or its Wi-Fi is lost: the dash alive is the condition for blaming the way out. */
    private val panelHeardAgoMs: () -> Long?,
    /** The stacks of the threads that matter, in one text; the default reads them from the process. */
    private val stacks: () -> String = { threadStacksText() },
    private val write: (String) -> Unit,
    /** An episode ended (the output came back or the stream ended) after this many ms: it goes into the projection's summary. */
    private val stalledEnded: (Long) -> Unit = {},
    /** What is done about a stall that lasts: none (the default, and what a release has) only looks and writes. */
    private val reaction: StallReaction? = null,
) {
    private val openedMs = clockMs()

    // When a buffer of the encoder began to be handled and when one was done (0: none yet), when the compositor last posted a frame to the encoder, and the poll's start and end.
    @Volatile private var emitStartedMs = 0L
    @Volatile private var emitEndedMs = 0L
    @Volatile private var drawnMs = 0L
    @Volatile private var pollStartedMs = 0L
    @Volatile private var pollEndedMs = 0L

    // The episode going on: when the output last came out before it (0: none), and what that last mark was, to tell the next one. Written by [tick] and [close] under [lock], read by the poll.
    @Volatile private var stalledFromMs = 0L
    private var endMarkAtStall = 0L

    // The last instant the dash was known alive (its last datagram), and the last look at which it was not: no episode counts from before the second, so the time the dash was away is the image gap clock's, never counted twice.
    private var lastAliveMs = 0L
    private var notAliveAtMs = 0L
    private var dashGone = false

    // When the stacks were last written: they are dumped at most once in [STACKS_EVERY_MS], so a stream that stalls over and over cannot fill the log with them (the episode is counted all the same).
    private var stacksAtMs: Long? = null

    // The reaction is asked at most once for an episode: this episode was already reacted to (or the reason not to was told).
    private var reactionSettled = false
    private val closedMaxMs = AtomicLong()
    private val lock = Any()

    private val recordMaxNs = AtomicLong()

    /** The way out's thread begins to hand over a buffer of the encoder. */
    fun emitStarted() {
        emitStartedMs = clockMs()
    }

    /** The way out's thread is done with the buffer (it went out, or it threw). */
    fun emitEnded() {
        emitEndedMs = clockMs()
    }

    /** The compositor posted a frame to the encoder's surface. */
    fun drawn() {
        drawnMs = clockMs()
    }

    /** The poll of the video loop begins (before it asks for the loop's lock) and ends. */
    fun pollStarted() {
        pollStartedMs = clockMs()
    }

    fun pollEnded() {
        pollEndedMs = clockMs()
    }

    /** A write of the video recording took [ns]. */
    fun noteRecord(ns: Long) {
        var seen = recordMaxNs.get()
        while (ns > seen && !recordMaxNs.compareAndSet(seen, ns)) seen = recordMaxNs.get()
    }

    /** The longest write of the recording since the previous call, in ns (0: none); then starts again. */
    fun takeRecordMaxNs(): Long = recordMaxNs.getAndSet(0L)

    /**
     * The longest time the output stood still since the previous call, in ms: the episode going on up to [nowMs], or the longest that ended; then starts again (an episode going on is counted again by the next call).
     * 0 when it never stopped.
     */
    fun takeStalledMs(nowMs: Long): Long {
        val from = stalledFromMs
        val open = if (from == 0L) 0L else (nowMs - from).coerceAtLeast(0L)
        return maxOf(open, closedMaxMs.getAndSet(0L))
    }

    /**
     * One look. Nothing is written unless an episode begins or ends (or the reaction is due). The reaction itself ([StallReaction.act]) is called after the lock is let go, from this same thread: it
     * may end the stream, whose close takes the lock.
     */
    fun tick() {
        val stalled = synchronized(lock) { look() } ?: return
        reaction?.let { r -> runCatching { r.act(stalled) } }
    }

    /** The look, under [lock]: the time stalled that the reaction is to be called with, or null. */
    private fun look(): Long? {
        val now = clockMs()
        val heard = panelHeardAgoMs()?.takeIf { it <= ALIVE_MS }
        if (heard == null) {
            dashGone = true
        } else {
            lastAliveMs = now - heard
            // The dash is back: what it was away is not the output's time.
            if (dashGone) notAliveAtMs = now
            dashGone = false
        }
        val from = stalledFromMs
        if (from != 0L) {
            endIfBack(from)
            // The dash is gone with the output still stopped: the episode ends at the last moment the dash was heard, what comes after is the image gap's.
            if (stalledFromMs != 0L && heard == null) endByLoss(from)
        } else if (heard != null) {
            beginIfStalled(now, heard)
        }
        return if (stalledFromMs != 0L && heard != null) reactIfDue(now, heard) else null
    }

    /**
     * The reaction, when it is due: the way out's thread has been inside the handling of one buffer, with the compositor still drawing and the dash alive, for [StallReaction.afterMs] since the output last came
     * out; no other reaction was made in [StallReaction.minGapMs] (across streams); and the thread is not in the recording's write (ending the stream waits for that write as well, so it would hang the
     * one that ends it). Writes its line and returns the time stalled; null for anything else, and nothing for an output that stopped with the encoder giving no buffer.
     */
    private fun reactIfDue(now: Long, heard: Long): Long? {
        val r = reaction ?: return null
        // Inside one handling for the whole time (not a buffer that came after an encoder that gave none for a while), and stalled with the dash alive for
        // the whole time too: an episode begun again when the dash came back counts from then, not from when the thread went in.
        val inside = emitStartedMs > emitEndedMs && now - emitStartedMs >= r.afterMs && now - stalledFromMs >= r.afterMs
        if (reactionSettled || !inside || now - drawnMs > DRAWING_MS) return null
        reactionSettled = true
        val stalled = now - stalledFromMs
        val skipped = reasonNotToReact(r, now)
        write(
            skipped?.let { "${RideDiagnostics.WARN}output stall reaction skipped after ${seconds(stalled)}: $it" }
                ?: ("${RideDiagnostics.WARN}output stall reaction: the video session is ended as a lost link, to be made again, after ${seconds(stalled)} " +
                    "(the way out's thread is inside the handling of a buffer, the compositor drew ${seconds(now - drawnMs)} ago, " +
                    "the dash was heard ${seconds(heard)} ago)"),
        )
        return stalled.takeIf { skipped == null }
    }

    /** Why this stall is left alone, or null to react (and the throttle is taken then): the thread is in the recording's write, or a reaction was made lately. */
    private fun reasonNotToReact(r: StallReaction, now: Long): String? = when {
        r.stuckInRecording() -> "the way out's thread is in the recording's write, which ending the stream would wait for as well"
        !r.throttle.take(now, r.minGapMs) -> "one was made less than ${r.minGapMs / MS_PER_S_LONG} s ago"
        else -> null
    }

    private fun endByLoss(from: Long) {
        val ms = (lastAliveMs - from).coerceAtLeast(0L)
        finish(ms)
        write("output stall ended by the loss of the dash, after ${seconds(ms)} (up to the last time it was heard)")
    }

    private fun beginIfStalled(now: Long, heard: Long) {
        val lastOut = maxOf(emitEndedMs, openedMs, notAliveAtMs)
        val drew = drawnMs
        if (now - lastOut < STALL_MS || now - drew > DRAWING_MS) return
        stalledFromMs = lastOut
        endMarkAtStall = emitEndedMs
        val inside = emitStartedMs > emitEndedMs
        val where = if (inside) {
            "the way out's thread is inside the handling of a buffer for ${seconds(now - emitStartedMs)}"
        } else {
            "no buffer is being handled (the encoder gave none)"
        }
        val poll = if (pollStartedMs > pollEndedMs) {
            "the poll has waited ${seconds(now - pollStartedMs)}"
        } else {
            "the last poll ended ${seconds(now - pollEndedMs)} ago"
        }
        val lastDump = stacksAtMs
        val text = if (lastDump == null || now - lastDump >= STACKS_EVERY_MS) {
            stacksAtMs = now
            runCatching(stacks).getOrDefault("stacks unavailable")
        } else {
            "stacks skipped (one dump in ${STACKS_EVERY_MS / MS_PER_S_LONG} s)"
        }
        write(
            "${RideDiagnostics.WARN}output stalled ${seconds(now - lastOut)}: the compositor drew ${seconds(now - drew)} ago, " +
                "the dash was heard ${seconds(heard)} ago; $where; $poll; $text",
        )
    }

    private fun endIfBack(from: Long) {
        val ended = emitEndedMs
        if (ended <= endMarkAtStall) return
        val ms = (ended - from).coerceAtLeast(0L)
        finish(ms)
        write("output resumed after ${seconds(ms)}")
    }

    /** The stream ends: an episode that is still going on is told with its time, and the watch is done. */
    fun close() = synchronized(lock) {
        val from = stalledFromMs
        if (from == 0L) return@synchronized
        // With the dash gone it ends where the dash was last heard (a dash that is alive: now).
        val end = if (panelHeardAgoMs()?.takeIf { it <= ALIVE_MS } != null) clockMs() else lastAliveMs
        val ms = (end - from).coerceAtLeast(0L)
        finish(ms)
        write("output still stalled when the stream ended, after ${seconds(ms)}")
    }

    private fun finish(ms: Long) {
        closedMaxMs.accumulateAndGet(ms, ::maxOf)
        stalledFromMs = 0L
        reactionSettled = false
        runCatching { stalledEnded(ms) }
    }

    /**
     * What the debug build's switch "Reagir à saída de vídeo parada" does about a stall that lasts: once the way out's thread has been inside the handling of one buffer for [afterMs], with the compositor
     * drawing and the dash alive, [act] is called with the time stalled so far, and the video session is ended as a lost link, which the reconnection already in the app makes again with new sockets, a new
     * encoder and a new output (the old thread, stuck inside a send, is let go when the sockets are closed; the restart of the stream asked of the running output would wait on the very monitor the thread holds).
     * Never twice in [minGapMs], whatever the stream ([throttle] is shared by every watch of the process). [stuckInRecording] tells whether the stuck thread is in the recording's write: then there is no reaction.
     */
    class StallReaction(
        val act: (stalledMs: Long) -> Unit,
        val stuckInRecording: () -> Boolean = { false },
        val afterMs: Long = REACT_AFTER_MS,
        val minGapMs: Long = REACT_EVERY_MS,
        val throttle: Throttle = Throttle.SHARED,
    )

    /** Remembers when the last reaction was made, to keep two of them [StallReaction.minGapMs] apart. */
    class Throttle {
        private val lastMs = AtomicLong(NEVER)

        /** True, and the time is kept, when none was made in the last [gapMs] before [nowMs]. */
        fun take(nowMs: Long, gapMs: Long): Boolean {
            while (true) {
                val last = lastMs.get()
                if (last != NEVER && nowMs - last < gapMs) return false
                if (lastMs.compareAndSet(last, nowMs)) return true
            }
        }

        companion object {
            private const val NEVER = Long.MIN_VALUE

            /** The one of the process: a reaction ends the stream, so the next watch (of the next stream) must know when the last was made. */
            val SHARED = Throttle()
        }
    }

    companion object {
        /** How long the output is stalled, inside the handling of one buffer, before the reaction (when it is on). */
        const val REACT_AFTER_MS = 5_000L

        /** The least time between two reactions. */
        const val REACT_EVERY_MS = 60_000L

        /** How long without a buffer all the way out, with the compositor drawing and the dash alive, makes an episode. */
        const val STALL_MS = 2_000L

        /** The compositor has posted a frame within this long: it is still drawing (its slowest pace is a frame in 250 ms). */
        const val DRAWING_MS = 1_500L

        /** The dash was heard within this long: it is alive. */
        const val ALIVE_MS = 3_000L

        /** The stacks are dumped at most once in this long. */
        const val STACKS_EVERY_MS = 30_000L

        /** How often the thread that looks calls [tick]. */
        const val TICK_MS = 500L

        // The threads whose stacks go into the line, in this order: the way out of the encoder, the video loop's poll, the compositor's GL thread, the main thread. A few frames each.
        private val WATCHED = listOf("DashEncoderOut", "video-loop", "dash-compositor", "main")
        private const val STACK_FRAMES = 8
        private const val MS_PER_S = 1000.0
        private const val MS_PER_S_LONG = 1000L

        private fun seconds(ms: Long) = String.format(Locale.US, "%.1f s", ms.coerceAtLeast(0L) / MS_PER_S)

        /**
         * The line's stacks from [all] (name and stack of each thread of the process): for each watched thread, the top frames as `Class.method:line`, `<`-separated;
         * a thread that is not there says so.
         */
        internal fun stackText(all: List<Pair<String, List<StackTraceElement>>>): String =
            WATCHED.joinToString(" | ") { name ->
                val found = all.filter { it.first == name }
                if (found.isEmpty()) {
                    "$name: none"
                } else {
                    found.joinToString(" / ") { "$name: " + it.second.take(STACK_FRAMES).joinToString(" < ") { e -> frameText(e) } }
                }
            }

        private fun frameText(e: StackTraceElement) = "${e.className.substringAfterLast('.')}.${e.methodName}:${e.lineNumber}"

        private fun threadStacksText(): String = stackText(Thread.getAllStackTraces().map { (thread, frames) -> thread.name to frames.toList() })
    }
}

/** What the session fails with when the way out of the video stood still ([OutputWatch.StallReaction]). */
internal object OutputStall {
    const val FAILURE = "The video stopped leaving the phone — reconnecting"

    /** The line of the ride log for the session's end: [stalledMs] is how long the way out stood still. */
    fun line(stalledMs: Long): String =
        String.format(Locale.US, "output watchdog: no video left the phone for %.1f s with the dash alive → link lost", stalledMs / 1000.0)
}
