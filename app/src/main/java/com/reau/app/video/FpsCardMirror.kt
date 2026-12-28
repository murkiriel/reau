package com.reau.app.video

import com.reau.app.BuildConfig
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * What the video path says about the FPS test card ([FpsTestCard]) to the phone's counter (the debug build only, "REau Dev"): the frame really handed to the encoder, so a film of the
 * dash and the phone side by side reads the delay. The video only writes numbers; the screen reads them at its own pace. With no counter open nothing is written ([publish]), and a
 * release writes nothing at all ([debugBuild]).
 */
internal class FpsCardMirror(private val debugBuild: Boolean = BuildConfig.DEBUG) {
    /** How many counters are open (the main thread's). */
    @Volatile private var watchers = 0

    /** The frame last handed to the encoder, [packed] with its pace, or [NONE]. */
    @Volatile var shown: Long = NONE
        private set

    /** "Mostrar cada imagem antes" as the video now running took it when it started; null with no video. */
    @Volatile var pictureSooner: Boolean? = null
        private set

    private var videoOwner: Any? = null

    @Synchronized
    fun open() {
        if (!debugBuild) return
        if (watchers == 0) shown = NONE
        watchers++
    }

    @Synchronized
    fun close() {
        if (watchers == 0) return
        watchers--
        if (watchers == 0) shown = NONE
    }

    /** Frame [n] of the card, at [rate] frames a second, was handed to the encoder. */
    fun publish(n: Long, rate: Int) {
        if (watchers > 0) shown = packed(n, rate)
    }

    /** No frame of the card is going out (the card or the video went off). */
    fun clear() {
        shown = NONE
    }

    /** A video started, with the trial as it took it; [owner] is the loop that says so, so an older one stopping late does not take the word of a newer one. */
    @Synchronized
    fun videoStarted(owner: Any, sooner: Boolean) {
        if (!debugBuild) return
        videoOwner = owner
        pictureSooner = sooner
    }

    @Synchronized
    fun videoStopped(owner: Any) {
        if (videoOwner !== owner) return
        videoOwner = null
        pictureSooner = null
    }

    /**
     * For the screen: what [shown] is worth at [nowMs]. A number that has not changed for [STALE_MS] is not of a running video (the dash went, the output refuses, the encoder is stuck),
     * so it is not shown as if it were.
     */
    class Watch {
        private var value = NONE
        private var sinceMs = 0L

        fun look(shown: Long, nowMs: Long): Long {
            if (shown != value) {
                value = shown
                sinceMs = nowMs
            }
            return if (nowMs - sinceMs > STALE_MS) NONE else value
        }
    }

    companion object {
        const val NONE = -1L
        const val STALE_MS = 2_000L
        private const val RATE_BITS = 8
        private const val RATE_MASK = 0xFFL

        /** One number for the frame and its pace, so the two are never read apart. */
        fun packed(n: Long, rate: Int): Long = (n shl RATE_BITS) or (rate.toLong() and RATE_MASK)

        fun frameOf(packed: Long): Long = packed shr RATE_BITS

        fun rateOf(packed: Long): Int = (packed and RATE_MASK).toInt()

        /** The app's one. */
        val shared = FpsCardMirror()
    }
}

/**
 * For the ride log (the debug build only): per frame of the FPS test card, when it was handed to the encoder and when its last packet had gone. The last few handed are matched by their
 * stamp when their packets have gone, and told a batch at a time ([sent]), up to [TIMES_LIMIT] frames each time the card goes on.
 */
internal class FpsCardTimes(private val debugBuild: Boolean = BuildConfig.DEBUG, private val wallMs: () -> Long = System::currentTimeMillis) {
    private val pendingStamp = LongArray(PENDING) { NO_STAMP }
    private val pendingN = LongArray(PENDING)
    private val pendingAt = LongArray(PENDING)
    private var pendingNext = 0
    private val batchN = LongArray(TIMES_BATCH)
    private val batchAt = LongArray(TIMES_BATCH)
    private val batchSentAfter = LongArray(TIMES_BATCH)
    private var batched = 0
    private var timed = 0

    /** Frames of the card waiting for their packets; 0 with the card off, so [sent] costs one read then. */
    @Volatile private var waiting = 0

    /** Frame [n] of the card, stamped [stampMs], is about to be handed to the encoder. No more than [TIMES_LIMIT] frames are timed each time the card goes on. */
    fun handing(n: Long, stampMs: Long) {
        if (!debugBuild) return
        synchronized(pendingStamp) {
            if (timed >= TIMES_LIMIT) return
            if (pendingStamp[pendingNext] == NO_STAMP) waiting++
            pendingStamp[pendingNext] = stampMs
            pendingN[pendingNext] = n
            pendingAt[pendingNext] = wallMs()
            pendingNext = (pendingNext + 1) % PENDING
        }
    }

    /** The last packet of the picture stamped [stampMs] has gone. The line for the ride log when a batch is full, else null. */
    fun sent(stampMs: Long): String? {
        if (waiting == 0) return null
        return synchronized(pendingStamp) { matched(pendingStamp.indexOf(stampMs)) }
    }

    /** The pending frame at [i] (below 0: none of the card's) goes to the batch; the batch's line when it is full. */
    private fun matched(i: Int): String? {
        if (i < 0) return null
        pendingStamp[i] = NO_STAMP
        waiting--
        batchN[batched] = pendingN[i]
        batchAt[batched] = pendingAt[i]
        batchSentAfter[batched] = wallMs() - pendingAt[i]
        batched++
        timed++
        return when {
            timed == TIMES_LIMIT -> takeBatch()?.plus(" (limit of $TIMES_LIMIT frames: no more until the card goes on again)")
            batched == TIMES_BATCH -> takeBatch()
            else -> null
        }
    }

    /** The card went on or off: what was left of the batch (for the ride log), and everything starts again. */
    fun restartTimes(): String? = synchronized(pendingStamp) {
        val rest = takeBatch()
        pendingStamp.fill(NO_STAMP)
        waiting = 0
        timed = 0
        rest
    }

    private fun takeBatch(): String? {
        if (batched == 0) return null
        val clock = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)
        val frames = (0 until batched).joinToString(", ") { "${batchN[it]}@${clock.format(Date(batchAt[it]))}+${batchSentAfter[it]}" }
        batched = 0
        return "fps test card times (frame@handed to the encoder+ms to its last packet sent): $frames"
    }

    companion object {
        const val TIMES_BATCH = 20
        const val TIMES_LIMIT = 1_800
        private const val PENDING = 16
        private const val NO_STAMP = Long.MIN_VALUE

        /** The app's one. */
        val shared = FpsCardTimes()
    }
}
