package com.reau.app.service

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * A reading that waits for a burst of events to settle, takes its time off the main thread, and hands the answer back where it was asked for.
 * The Bluetooth sound's watch reads the route (the audio service's binder calls: the music's devices, the communication device, the mode) a moment after
 * the last of a burst of events; those calls once held the main thread for 2.9 s at the end of a call (ride log of 14/12/2026, `main thread not answering
 * for 1.0 s ... AudioManager.getCommunicationDevice < AudioDeviceWatch.routeNow`), so only the cheap parts are left to the main thread: [ask] (a
 * schedule) and [deliver] (a line for the log), while [read] runs on [scope]'s own thread. Each [ask] restarts the wait, so a burst is one reading;
 * [cancel] drops what waits or reads, and what a reading answers after it is never delivered (the check and the delivery are one step under the lock,
 * so no line is written once [cancel] has returned). [read] returning null (nothing to say) delivers nothing; a [read] that throws is the same.
 *
 * [handoff] says where [deliver] runs (the main thread's handler in the app, anything in the tests).
 */
internal class SettledRead<T : Any>(
    private val scope: CoroutineScope,
    private val settleMs: Long,
    private val read: () -> T?,
    private val handoff: (Runnable) -> Unit,
    private val deliver: (T) -> Unit,
) {
    private val lock = Any()
    private var job: Job? = null
    private var generation = 0L

    /** Asks for a reading [settleMs] from now; an earlier ask that has not been read yet is dropped for this one. Cheap: only schedules. */
    fun ask() {
        synchronized(lock) {
            job?.cancel()
            val mine = ++generation
            job = scope.launch {
                delay(settleMs)
                val answer = runCatching { read() }.getOrNull() ?: return@launch
                runCatching { handoff(Runnable { synchronized(lock) { if (mine == generation) deliver(answer) } }) }
            }
        }
    }

    /** Drops the waiting or running reading; nothing it answers is delivered after this returns. */
    fun cancel() {
        synchronized(lock) {
            generation++
            job?.cancel()
            job = null
        }
    }
}
