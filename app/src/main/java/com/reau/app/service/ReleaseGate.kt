package com.reau.app.service

import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * The releases of the earlier instances of the projection service that are still going on, for the next start to wait for.
 *
 * The service's `onDestroy` lets go of its sides, its worker and its locks on a thread of its own ([BackgroundRelease]), up to a few seconds
 * after it returns, and Android may build the next instance in the meantime (Ligar right after Desligar: 0.1 to 0.2 s in the report of 02/12/2026, 30 times
 * in 34 s in a test). The new instance then built its sides, and opened the dash's sockets, over what the old one still held: a port said to be taken
 * by "another app", a start refused with an `IllegalStateException`, a report to an executor already gone. [begin] is called in `onDestroy`, on the main
 * thread, before the release is handed to its thread (so before any next instance exists), [end] when that release is over, and a start [await]s
 * [idle] before it builds anything. One process, one gate: [shared].
 *
 * The wait is bounded: a release that hangs holds the next start for [await]'s limit and no longer.
 */
internal class ReleaseGate(private val nowMs: () -> Long = { System.nanoTime() / NANOS_PER_MS }) {
    private val lock = ReentrantLock()
    private val over = lock.newCondition()
    private val going = mutableListOf<Any>()

    /**
     * A release begins, of [owner] (the service instance that lets go: a start of its own is not held by its own release, see [await]; with no owner the
     * release is anonymous and held for by everyone).
     */
    fun begin(owner: Any = ANONYMOUS) {
        lock.withLock { going.add(owner) }
    }

    /** The release of [owner] ended, or failed to: the starts waiting look again. */
    fun end(owner: Any = ANONYMOUS) {
        lock.withLock {
            val at = going.indexOfFirst { it === owner }
            if (at >= 0) going.removeAt(at)
            over.signalAll()
        }
    }

    /** How many releases are going on now. */
    fun going(): Int = lock.withLock { going.size }

    /** The result of [await]: how long it waited and whether the releases were over when it came back. */
    data class Waited(val ms: Long, val idle: Boolean)

    /**
     * Returns when no release is going on, or after [limitMs]; says how long it took and whether it ended on its own. The release of [ignoring] does not
     * count: an instance destroyed while its own worker waits here (a Desligar right after a Ligar) would otherwise make that worker wait for the release
     * of the very instance it belongs to, up to the limit, and hold the stop and the release behind it.
     */
    fun await(limitMs: Long, ignoring: Any? = null): Waited {
        val begun = nowMs()
        lock.withLock {
            while (going.any { it !== ignoring }) {
                val left = limitMs - (nowMs() - begun)
                if (left <= 0) return Waited(nowMs() - begun, idle = false)
                over.await(left, TimeUnit.MILLISECONDS)
            }
        }
        return Waited(nowMs() - begun, idle = true)
    }

    companion object {
        private const val NANOS_PER_MS = 1_000_000L
        private val ANONYMOUS = Any()

        /** The one gate of the process. */
        val shared = ReleaseGate()
    }
}
