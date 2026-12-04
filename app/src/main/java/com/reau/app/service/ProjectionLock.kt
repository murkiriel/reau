package com.reau.app.service

import android.system.ErrnoException
import android.system.OsConstants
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
 * system's kill, a crash), so a dead projection never leaves the other app locked out. Nothing ever connects to it. Only a refusal for "address already in use"
 * ([isAddressInUse]) counts as "the other one holds it": any other failure to open it says nothing about the other app (on Android the same [BindException] also carries
 * EADDRNOTAVAIL, EPERM and EACCES, and a phone that refuses the loopback bind is not a phone with another REau projecting), and the projection goes on as it always did
 * ([Outcome.UNAVAILABLE]): the lock is there to avoid a clash, never to stop the rider.
 *
 * Who holds it is a token ([acquire]'s `owner`, one per service instance): only the one that took the lock lets it go, so a late release of an old instance of this same
 * app (the service destroyed a moment ago, letting go of its sides for seconds) does not close the lock of the instance that took it after.
 *
 * Both apps carry this same code, so the published one holds it too: that is its only change for this feature. A version without it (0.4.0 and earlier) does not take the
 * lock, so it is not kept out by it, nor does it keep this one out.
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
    private var heldBy: Any? = null

    /**
     * Takes the lock for [owner]; one already held by this app (a start right after a stop, in the same process) stays held, and passes to [owner]: the earlier one's
     * late [release] then lets nothing go.
     */
    @Synchronized
    fun acquire(owner: Any): Outcome {
        keptByLastAcquire = false
        if (held != null) {
            heldBy = owner
            keptByLastAcquire = true
            return Outcome.ACQUIRED
        }
        return try {
            held = open()
            heldBy = owner
            Outcome.ACQUIRED
        } catch (e: BindException) {
            (if (isAddressInUse(e)) Outcome.OTHER_HOLDS else Outcome.UNAVAILABLE).also { lastError = e }
        } catch (e: IOException) {
            Outcome.UNAVAILABLE.also { lastError = e }
        } catch (e: SecurityException) {
            Outcome.UNAVAILABLE.also { lastError = e }
        }
    }

    /**
     * Lets the lock go when [owner] is the one that holds it; safe when it is not held, when it is another's, and safe to say twice. True only when this call
     * let it go (the service writes its line in the log then, and never for a release that had nothing to let go).
     */
    @Synchronized
    fun release(owner: Any): Boolean {
        val lock = held ?: return false
        if (heldBy !== owner) return false
        held = null
        heldBy = null
        try {
            lock.close()
        } catch (_: IOException) {
            // already closed
        }
        return true
    }

    @Synchronized
    fun holds(): Boolean = held != null

    /**
     * Whether the last [acquire] found the lock already held by this app and kept it (a start right after a stop, in the same process), instead of opening it. Set inside the same
     * synchronized step as the acquire, so the log's line is told by what that acquire did and not by a look at [holds] before it (which another thread could make stale).
     */
    @Volatile var keptByLastAcquire: Boolean = false
        private set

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

        private const val DEPTH = 5

        /** The ride log's line when this app takes the lock, [alreadyHeld] when it still held it from an instance that just stopped (a Ligar right after a Desligar). */
        internal fun takenLine(alreadyHeld: Boolean): String =
            if (alreadyHeld) {
                "projection: the one-projection lock was already held by this app, kept for this start"
            } else {
                "projection: the one-projection lock was taken"
            }

        /** The ride log's line when the lock is let go, after the sides. */
        internal const val RELEASED_LINE = "projection: the one-projection lock was let go"

        /**
         * Whether [e] says "address already in use", the one answer that means another app holds the port. On Android `IoBridge.bind` turns EADDRINUSE, EADDRNOTAVAIL, EPERM and
         * EACCES alike into a [BindException] whose cause is the `ErrnoException`: [errnoOf] reads the errno of a cause (null when it is not one) and [inUseErrno] is
         * `OsConstants.EADDRINUSE`, asked only when an errno was found; with one, it alone decides. Without one (a JVM, where the message is the system's own: "Address already
         * in use (Bind failed)") the message does: "in use" in any case, or the name EADDRINUSE.
         */
        internal fun isAddressInUse(
            e: BindException,
            errnoOf: (Throwable) -> Int? = ::androidErrno,
            inUseErrno: () -> Int = { OsConstants.EADDRINUSE },
        ): Boolean {
            val errno = generateSequence<Throwable>(e) { it.cause }.take(DEPTH).firstNotNullOfOrNull(errnoOf)
            if (errno != null) return errno == inUseErrno()
            val message = e.message.orEmpty()
            return message.contains("in use", ignoreCase = true) || message.contains("EADDRINUSE", ignoreCase = true)
        }

        private fun androidErrno(cause: Throwable): Int? = (cause as? ErrnoException)?.errno
    }
}
