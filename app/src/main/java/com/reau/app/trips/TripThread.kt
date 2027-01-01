package com.reau.app.trips

import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.Process
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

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

    override fun erase(id: Long?): Boolean? = erasing(END_MS) { recorder.erase(id) }

    // Many files take longer than the wait for one: it is waited for to its end.
    override fun erase(ids: List<Long>, after: (TripStore) -> Boolean): Boolean? = erasing(Long.MAX_VALUE) { recorder.erase(ids, after) }

    private fun erasing(waitMs: Long, work: () -> Boolean): Boolean? {
        val done = FutureTask(work)
        if (turns.put { done.run() }) return runCatching { done.get(waitMs, TimeUnit.MILLISECONDS) }.getOrDefault(false)
        // It is ending: what it still writes comes before the erasing.
        turns.close(END_MS)
        return null
    }

    override fun mark(): TripMarking {
        // Taken by whoever comes first: the recorder that begins it, or the wait that gives it up, and then it never begins.
        val taken = AtomicBoolean()
        val notKept = TripMarking(TripMarked.NOT_KEPT)
        val done = FutureTask { if (taken.compareAndSet(false, true)) recorder.mark() else notKept }
        if (!turns.put { done.run() }) return notKept
        return runCatching { done.get(markWaitMs, TimeUnit.MILLISECONDS) }.getOrElse {
            // Begun, it may be writing by now: what it answers is what was done, and is waited for.
            if (taken.compareAndSet(false, true)) notKept else runCatching { done.get() }.getOrDefault(notKept)
        }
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
