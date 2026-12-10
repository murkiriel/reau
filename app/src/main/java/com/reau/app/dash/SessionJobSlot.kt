package com.reau.app.dash

import kotlinx.coroutines.Job

/**
 * Where one kind of coroutine of the dash session (its receive loop, its heartbeat, its stats line...) is kept, with the number of the session
 * that put it there. The slot is one for the whole process, and the sessions come one after another: a coroutine of a session that was
 * replaced, launched late (it was between two steps when the next link began), must not cancel the one of the session that came after it, nor
 * take its place (10/12/2026). A slot that is already held by a later session turns the older one's job away, cancelled.
 */
internal class SessionJobSlot {
    private val lock = Any()
    private var owner = NO_SESSION
    private var held: Job? = null

    /** Whether a job is stored (cancelled or not): the session coroutine that nothing has ended yet. */
    val isHeld: Boolean get() = synchronized(lock) { held != null }

    /** The number of the session that holds the slot now, or last held it (0: none yet). */
    val session: Int get() = synchronized(lock) { owner }

    /** Whether the stored job is still running. */
    val isActive: Boolean get() = synchronized(lock) { held?.isActive == true }

    /**
     * Stores [job] as the one of [session], ending the one it replaces (an earlier session's, or the same session's own again: a new stream). True when it was stored;
     * false when a later session already holds the slot, and then [job] is cancelled and the held one is left as it is.
     */
    fun take(session: Int, job: Job): Boolean = synchronized(lock) {
        if (session < owner) {
            job.cancel()
            return false
        }
        held?.cancel()
        held = job
        owner = session
        true
    }

    /** Ends the stored job, whichever session's it is, and keeps it stored (it tells a session that was never ended, see [end]). */
    fun cancel() {
        synchronized(lock) { held?.cancel() }
    }

    /** Ends the stored job and forgets it. The number of the last session stays: a launcher of an older one that comes later is still turned away. */
    fun end() {
        synchronized(lock) {
            held?.cancel()
            held = null
        }
    }

    /** Ends [job] and forgets it, only if it is still the one stored: a job a later session has already put in its place is not this one's to clear. */
    fun release(job: Job) {
        synchronized(lock) {
            job.cancel()
            if (held === job) held = null
        }
    }

    private companion object {
        const val NO_SESSION = 0
    }
}
