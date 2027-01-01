package com.reau.app.trips

import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.Process
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit

/** What the recorder runs on: one thing at a time, in order, all on one thread. */
internal interface TripTurns {
    /** Does [work] in its turn, [afterMs] from now at the earliest. False when they are closed, and then it never does it. */
    fun put(afterMs: Long = 0, work: () -> Unit): Boolean

    /** Takes nothing more, does what was to be done by now, drops what was for later, and comes back when that is over or [waitMs] have passed. */
    fun close(waitMs: Long)
}

/** The ones of the app: a thread of low priority, on which Android hands over the readings of the GPS too. */
internal class HandlerTurns : TripTurns {
    private val thread = HandlerThread("trip-recorder", Process.THREAD_PRIORITY_BACKGROUND).apply { start() }
    val looper: Looper = thread.looper
    private val handler = Handler(looper)

    override fun put(afterMs: Long, work: () -> Unit): Boolean = handler.postDelayed(work, afterMs)

    override fun close(waitMs: Long) {
        thread.quitSafely()
        thread.join(waitMs)
    }
}

/** One recording: [recorder] at work in its [turns], looking around every [periodMs], until [end] closes both. */
internal class TripThread(
    private val turns: TripTurns, private val recorder: TripRecorder, private val periodMs: Long = TripRecorder.TICK_MS, private val markWaitMs: Long = END_MS,
) : TripRun {
    override val movedMs: Long? get() = recorder.movedMs
    @Volatile private var over = false

    init {
        turns.put { recorder.begin() }
        turns.put(periodMs, ::tick)
    }

    private fun tick() {
        if (over) return
        recorder.tick()
        turns.put(periodMs, ::tick)
    }

    override fun look() {
        turns.put { recorder.look() }
    }

    override fun erase(id: Long?): Boolean? {
        val done = FutureTask { recorder.erase(id) }
        if (turns.put { done.run() }) return runCatching { done.get(END_MS, TimeUnit.MILLISECONDS) }.getOrDefault(false)
        // It is ending: what it still writes comes before the erasing.
        turns.close(END_MS)
        return null
    }

    override fun mark(): TripMarking {
        val done = FutureTask { recorder.mark() }
        val went = turns.put { done.run() }
        val marking = if (went) runCatching { done.get(markWaitMs, TimeUnit.MILLISECONDS) }.getOrNull() else null
        // Answered as not kept: what still waits for its turn must not write it afterwards.
        if (marking == null) done.cancel(false)
        return marking ?: TripMarking(TripMarked.NOT_KEPT)
    }

    override fun end() {
        over = true
        turns.put { recorder.end() }
        turns.close(END_MS)
    }

    private companion object {
        /** Closing or erasing a trip takes some milliseconds; a disk that hangs holds back only the next recording, or the page, and only this long. */
        const val END_MS = 5_000L
    }
}
