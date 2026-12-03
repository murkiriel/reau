package com.reau.app.service

import java.io.Closeable
import java.io.IOException
import java.net.BindException
import java.net.InetAddress
import java.net.ServerSocket

/**
 * "One projection at a time" between two REau apps installed on the same phone (the published one, `com.reau.app`, and the Dev build beside it,
 * `com.reau.app.dev`). Both want the same things: the dash's Wi-Fi, its UDP ports and Android Auto's head unit server, and a second one that joins
 * the dash's network while the first projects takes it from the first. So a projection holds this lock from the moment it prepares until it is released,
 * and the other app, finding it held, refuses to start and says why (the rider's problem text), before it touches the Wi-Fi, the dash or Android Auto.
 *
 * The lock is a TCP socket listening on the phone's own loopback address, on a port that is the same in both apps ([PORT]). A port can be bound by one
 * socket only, whichever app owns it, so the second bind fails at once with a [BindException] and the answer needs no message between the apps, no
 * permission, no file and no clock. And it cannot go stale: the kernel closes the socket when its process ends, however it ends (a force stop, the
 * system's kill, a crash), so a dead projection never leaves the other app locked out. Nothing ever connects to it. Only a refusal by
 * [BindException] (the address is in use) counts as "the other one holds it": any other failure to open it (no permission, no network stack) says nothing about the
 * other app, and the projection goes on as it always did ([Outcome.UNAVAILABLE]): the lock is there to avoid a clash, never to stop the rider.
 *
 * Both apps carry this same code, so the published one holds it too: that is its only change for this feature.
 */
class ProjectionLock(
    private val open: () -> Closeable = { openLoopback(PORT) },
) {
    /** What an [acquire] found. */
    enum class Outcome {
        /** This app holds the lock now (or already did): the projection may go on. */
        ACQUIRED,

        /** Another app holds it: the other REau is projecting. */
        OTHER_HOLDS,

        /** The lock could not be opened for a reason that is not "in use": the projection goes on without it. */
        UNAVAILABLE,
    }

    private var held: Closeable? = null

    /** Takes the lock; one already held by this app (a start right after a stop, in the same process) stays held. */
    @Synchronized
    fun acquire(): Outcome {
        if (held != null) return Outcome.ACQUIRED
        return try {
            held = open()
            Outcome.ACQUIRED
        } catch (e: BindException) {
            Outcome.OTHER_HOLDS.also { lastError = e }
        } catch (e: IOException) {
            Outcome.UNAVAILABLE.also { lastError = e }
        } catch (e: SecurityException) {
            Outcome.UNAVAILABLE.also { lastError = e }
        }
    }

    /** Lets the lock go; safe when it is not held, and safe to say twice. */
    @Synchronized
    fun release() {
        val lock = held ?: return
        held = null
        try {
            lock.close()
        } catch (_: IOException) {
            // already closed
        }
    }

    @Synchronized
    fun holds(): Boolean = held != null

    /** Why the last [acquire] that did not take the lock failed, for the log. */
    @Volatile var lastError: Exception? = null
        private set

    companion object {
        /**
         * The port, the same in every REau package. Below the range Android gives to outgoing connections (32768 and up), so a socket of another app
         * never holds it by chance, and away from the ports of the dash (2000, 2002, 5000) and of Android Auto (5277).
         */
        const val PORT = 24_577

        /** The one lock of this process; the projection service takes and releases it. Tests replace it. */
        @Volatile internal var shared = ProjectionLock()

        private val LOOPBACK = byteArrayOf(127, 0, 0, 1)

        internal fun openLoopback(port: Int): Closeable = ServerSocket(port, 1, InetAddress.getByAddress(LOOPBACK))
    }
}
