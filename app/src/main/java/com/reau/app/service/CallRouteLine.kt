package com.reau.app.service

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.consumeEach
import kotlinx.coroutines.launch

/**
 * The line for where a call's sound goes, written at each change of the call. The reading is the audio service's binder calls (the mode, the
 * communication device, the volume), and the change comes on the Android Auto link's receive loop (`aa-link`): when the audio service is slow the loop
 * must not wait for it, or the whole link stops with it (ride log of 14/12/2026: the main thread was once held 2.9 s by a reading like this one).
 * So [onChange] only queues, and the readings run one after the other on [scope] (Dispatchers.IO in the app, no thread of its own): the lines come out in
 * the order of the changes, one line for each, as they always did. [close] ends it: a line whose reading was still on its way is not written once
 * [close] has returned (the check and the write are one step under the lock).
 */
internal class CallRouteLine(
    scope: CoroutineScope,
    private val read: () -> String,
    private val log: (String) -> Unit,
) {
    private val lock = Any()
    private var closed = false
    private val changes = Channel<Unit>(Channel.UNLIMITED)

    init {
        scope.launch {
            changes.consumeEach {
                if (synchronized(lock) { closed }) return@consumeEach
                val line = runCatching { read() }.getOrNull() ?: return@consumeEach
                synchronized(lock) { if (!closed) runCatching { log(line) } }
            }
        }
    }

    /** A change of the call: queues one reading and returns at once, whatever the audio service is doing. */
    fun onChange() {
        synchronized(lock) { if (closed) return }
        changes.trySend(Unit)
    }

    /** Drops what waits or reads; nothing is written after this returns. */
    fun close() {
        synchronized(lock) { closed = true }
        changes.close()
    }
}
