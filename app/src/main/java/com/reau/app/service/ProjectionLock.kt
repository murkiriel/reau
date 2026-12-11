package com.reau.app.service

import android.system.ErrnoException
import android.system.OsConstants
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.net.BindException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket

/**
 * "One projection at a time" between two REau apps installed on the same phone (the published one, `com.reau.app`, and the Dev build beside it,
 * `com.reau.app.dev`). Both want the same things: the dash's Wi-Fi, its UDP ports and Android Auto's head unit server, and a second one that joins
 * the dash's network while the first projects takes it from the first. So a projection holds this lock from the moment it prepares until it is released,
 * and the other app, finding it held, refuses to start and says why (the rider's problem text), before it touches the Wi-Fi, the dash or Android Auto.
 *
 * The lock is a TCP socket listening on the phone's own loopback address, on a port that is the same in both apps ([PORT]). A port can be bound by one
 * socket only, whichever app owns it, so the second bind fails at once with a [BindException]. And it cannot go stale: the kernel closes the socket when its process
 * ends, however it ends (a force stop, the system's kill, a crash), so a dead projection never leaves the other app locked out. Only a refusal for "address already in use"
 * ([isAddressInUse]) can mean "the other one holds it": any other failure to open it says nothing about the other app (on Android the same [BindException] also carries
 * EADDRNOTAVAIL, EPERM and EACCES, and a phone that refuses the loopback bind is not a phone with another REau projecting), and the projection goes on as it always did
 * ([Outcome.UNAVAILABLE]): the lock is there to avoid a clash, never to stop the rider.
 *
 * A port in use is not yet proof of the other REau: any other app that listens on that port (on the loopback or on every address) would make both REau apps refuse for good
 * with a text that blames a projection that does not exist. So the holder answers: a thread of its own accepts the connections and writes one short line, [TOKEN], and
 * closes; the one that lost the bind connects, reads it with a short timeout ([PROBE_TIMEOUT_MS]) and only with the token says "the other REau is projecting"
 * ([Outcome.OTHER_HOLDS]). No token (a silent socket, garbage, a refused connection, a timeout) is [Outcome.UNAVAILABLE]: the projection goes on without the lock and the log says so.
 * The server closes with the lock, so the accepting thread ends with it and the port is free for the same process to take again at once.
 *
 * Who holds it is a token ([acquire]'s `owner`, one per service instance): only the one that took the lock lets it go, so a late release of an old instance of this same
 * app (the service destroyed a moment ago, letting go of its sides for seconds) does not close the lock of the instance that took it after.
 *
 * Both apps carry this same code, so the published one holds it too: that is its only change for this feature. A version without it (0.4.0 and earlier) does not take the
 * lock, so it is not kept out by it, nor does it keep this one out.
 */
class ProjectionLock(
    /** Whether whoever holds the port answers with the [TOKEN] (it is the other REau). Asked only after a bind refused for "address in use", off the main thread: it may wait up to [PROBE_DEADLINE_MS] in all. */
    private val probe: () -> Boolean = { probeLoopback(PORT) },
    private val open: () -> Closeable = { openLoopback(PORT) },
) {
    /** What an [acquire] found. */
    enum class Outcome {
        /** This app took the lock now: the projection may go on. */
        ACQUIRED,

        /** This app already held it (a start right after a stop, in the same process) and keeps it for this start: the projection may go on. */
        KEPT,

        /** Another app holds it, and answered with the token: the other REau is projecting. */
        OTHER_HOLDS,

        /** The lock could not be opened for a reason that is not "the other REau holds it" (an error, or a port held by something that is not REau): the projection goes on without it. */
        UNAVAILABLE,
    }

    private var held: Closeable? = null
    private var heldBy: Any? = null

    /**
     * Takes the lock for [owner]; one already held by this app (a start right after a stop, in the same process) stays held and passes to [owner] ([Outcome.KEPT]): the earlier one's
     * late [release] then lets nothing go. The answer is the fact itself, told by this very call (no state to read after it that another instance could have changed).
     * With the port in use the probe runs outside the lock's own synchronization, so a release is never kept waiting for it.
     */
    fun acquire(owner: Any): Outcome = openOrKeep(owner) ?: whoHolds(owner)

    /**
     * The port is in use: the holder's token says it is the other REau. Without it the one that held the port may simply have let go between the refused bind and the probe (the
     * probe found nothing to connect to), so the bind is tried once more before concluding that something that is not REau has the port.
     */
    private fun whoHolds(owner: Any): Outcome {
        if (probe()) return Outcome.OTHER_HOLDS
        return openOrKeep(owner) ?: Outcome.UNAVAILABLE.also {
            lastError = IOException("the lock's port is in use by something that is not a REau app (it did not answer with the token)")
        }
    }

    /** [Outcome.KEPT], [Outcome.ACQUIRED] or [Outcome.UNAVAILABLE]; null when the port is in use, for [acquire] to ask who holds it. */
    @Synchronized
    private fun openOrKeep(owner: Any): Outcome? {
        val before = held
        if (before != null && isServing(before)) {
            heldBy = owner
            return Outcome.KEPT
        }
        if (before != null) {
            // what was held is not answering any more (its thread died and closed the server): the lock is not held, whoever says so; it is let go and taken again
            held = null
            heldBy = null
            runCatching { before.close() }
        }
        return try {
            held = open()
            heldBy = owner
            Outcome.ACQUIRED
        } catch (e: BindException) {
            if (isAddressInUse(e)) null else Outcome.UNAVAILABLE.also { lastError = e }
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
    fun holds(): Boolean = held?.let(::isServing) == true

    /** Whether what is held still answers: a [TokenServer] whose thread died has closed its server and holds nothing; any other [Closeable] (the tests') is held while it is not let go. */
    private fun isServing(lock: Closeable): Boolean = lock !is TokenServer || lock.isServing()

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

        /**
         * The line the holder answers with. It must never change between versions: a new version that asked for another token would see the old one's lock as a stranger's (it answers with the
         * old token), would not refuse to start, and the two apps would project together, which is what the lock is for. A change of the protocol needs another way (a second line, a new port).
         */
        internal const val TOKEN = "REAU1"

        /** The wait of the probe for the connection: a holder on this phone accepts at once. */
        internal const val PROBE_TIMEOUT_MS = 300

        /**
         * The whole time of a probe, from the start of the connect to the end of the reading: a holder on this phone answers at once, and a silent or slow socket (one that sends a byte now
         * and then) must not hold the start longer than this, whatever the number of its reads. A start that finds the port in use waits this long at most for the answer, and one more
         * bind follows ([ProjectionLock.acquire]).
         */
        internal const val PROBE_DEADLINE_MS = 600

        /**
         * The lock: the loopback server and the thread that answers with the [TOKEN]; closing it closes the server, which ends the thread. The socket is made unbound, with
         * SO_REUSEADDR set on purpose before the bind: the holder closes first after writing the token, so every probe leaves a TIME_WAIT on its side for about a minute, and a Ligar
         * soon after a release must not find the port refused for that (whether the platform turns the option on by itself or not is not left to chance).
         */
        internal fun openLoopback(port: Int, newServer: () -> ServerSocket = { ServerSocket() }): Closeable {
            val server = newServer()
            var bound = false
            try {
                server.reuseAddress = true
                server.bind(InetSocketAddress(InetAddress.getByAddress(LOOPBACK), port), ACCEPT_BACKLOG)
                bound = true
            } finally {
                if (!bound) runCatching { server.close() }
            }
            return TokenServer(server)
        }

        /**
         * The queue of connections the holder has not accepted yet. One was too short: a flood of connections (a stranger's, or the probes of a restarting service) filled it, the probe's
         * connect then waited for room and the probe ran out of its time, which would say "no token" of a legitimate holder. Sixteen is far over what the probes ever queue.
         */
        internal const val ACCEPT_BACKLOG = 16

        /** The most the probe reads: the token's line is six bytes, and anything longer is not it. */
        private const val PROBE_MAX_BYTES = 8

        /** The answer of the holder: the [TOKEN] and a newline, exactly. */
        private val ANSWER = "$TOKEN\n".toByteArray(Charsets.US_ASCII)

        /**
         * Whether what holds [port] on the loopback answers with the [TOKEN] and a newline as its first line, all within [PROBE_DEADLINE_MS] from the start of the connect (the connect itself
         * waits at most [PROBE_TIMEOUT_MS]): the time is one for the whole probe, not one for each read, so a stranger that drips a byte every few hundred milliseconds does not stretch it. The
         * reading stops at the newline (it does not wait for the holder to close the connection, which a slow but legitimate holder may take its time to do) or at [PROBE_MAX_BYTES]: a stranger
         * that floods the connection is stopped there, and one whose first line is anything but those six bytes is not the other REau. The answer may come in pieces. Any error is "no".
         */
        internal fun probeLoopback(port: Int): Boolean = try {
            Socket().use { socket ->
                val endNs = System.nanoTime() + PROBE_DEADLINE_MS * NS_PER_MS
                socket.connect(InetSocketAddress(InetAddress.getByAddress(LOOPBACK), port), PROBE_TIMEOUT_MS)
                readAnswer(socket.getInputStream(), { socket.soTimeout = it }, endNs).contentEquals(ANSWER)
            }
        } catch (_: IOException) {
            false
        } catch (_: SecurityException) {
            false
        }

        private const val NS_PER_MS = 1_000_000L

        /**
         * The first line the holder sent, newline included, or what came before [PROBE_MAX_BYTES] bytes or the end of the connection when there was no newline, in as many reads as it takes and
         * before [endNs] (the time of [System.nanoTime]): each read waits only what is left of it ([setTimeout] gives that to the socket), and none is left to wait: a
         * [java.net.SocketTimeoutException]. It stops at the first newline without waiting for more: a TCP stream has no message boundaries, so whether bytes after the newline arrive in the
         * same read or later is only timing, and the answer must not depend on it; what follows the first line is not part of it and is never looked at.
         */
        internal fun readAnswer(input: InputStream, setTimeout: (Int) -> Unit, endNs: Long): ByteArray {
            val answer = ByteArray(PROBE_MAX_BYTES)
            var got = 0
            while (got < PROBE_MAX_BYTES) {
                val leftMs = (endNs - System.nanoTime()) / NS_PER_MS
                if (leftMs <= 0) throw java.net.SocketTimeoutException("the probe's time is over")
                setTimeout(leftMs.toInt())
                val n = input.read(answer, got, PROBE_MAX_BYTES - got)
                if (n < 0) break
                got += n
                val end = answer.indexOf('\n'.code.toByte())
                if (end in 0 until got) return answer.copyOfRange(0, end + 1)
            }
            return answer.copyOfRange(0, got)
        }

        private const val DEPTH = 5

        /** The ride log's line when this app takes the lock. */
        internal const val TAKEN_LINE = "projection: the one-projection lock was taken"

        /** The ride log's line when this app still held the lock from an instance that just stopped (a Ligar right after a Desligar) and keeps it for this start. */
        internal const val KEPT_LINE = "projection: the one-projection lock was already held by this app, kept for this start"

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

/**
 * The lock's server: a listening loopback socket and a daemon thread that accepts each connection, writes [ProjectionLock.TOKEN] and a newline, and closes it (so the holder is the side
 * that closes first). Nothing is read from the client, the line is a few bytes that the socket buffers, so no client can hold the thread. [close] closes the server socket: the thread's `accept` then fails and the thread
 * ends (nothing holds the port, the thread does not leak), and the port is free again at once for the same process.
 */
internal class TokenServer(
    private val server: ServerSocket,
    /** How long [close] waits for the thread to end; the tests give a long one, so that what they look at does not depend on the speed of the machine. */
    private val joinMs: Long = JOIN_MS,
    /** Makes the answering thread; the tests give one that cannot start. */
    threadFactory: (Runnable) -> Thread = { Thread(it, "projection-lock-${server.localPort}").apply { isDaemon = true } },
) : Closeable {
    /** The listening socket, for the tests that look at where the lock listens. */
    internal val socket: ServerSocket get() = server

    private val thread: Thread = startThread(threadFactory)

    /**
     * Makes and starts the answering thread. One that cannot be made or started (no memory, an Error too) leaves a listening port that nobody answers: the port is let go and the open
     * fails as an IOException, which the lock takes as "could not be opened" and the projection goes on without it.
     */
    @Suppress("TooGenericExceptionCaught")
    private fun startThread(threadFactory: (Runnable) -> Thread): Thread = try {
        threadFactory(::serve).also { it.start() }
    } catch (e: Throwable) {
        runCatching { server.close() }
        throw IOException("the lock's answering thread could not be started", e)
    }

    /**
     * Accepts, writes the token and closes, until the server is closed. Anything unexpected ends it and closes the server (a port freed is better than a port held with nobody to answer
     * at it, which would make the other app take a held port for a stranger's): a runtime exception of the accept, or an interrupt of the wait between two failed accepts. Nothing
     * escapes the thread, so nothing reaches the app's uncaught-exception handler.
     */
    private fun serve() {
        try {
            while (!server.isClosed) answerOne()
        } catch (_: InterruptedException) {
            // told to stop: the server is closed below
        } catch (_: RuntimeException) {
            // unexpected: the server is closed below
        } finally {
            runCatching { server.close() }
        }
    }

    /** One connection: accepts it, writes the token and closes it. A failure of the accept or of the write waits a moment and goes on, unless the server is closed (the end). */
    private fun answerOne() {
        try {
            server.accept().use { it.getOutputStream().write(ANSWER_BYTES) }
        } catch (_: IOException) {
            // closed (the end) or one connection that went wrong: the next accept tells which
            if (!server.isClosed) Thread.sleep(RETRY_MS)
        }
    }

    internal fun isServing(): Boolean = thread.isAlive && !server.isClosed

    /**
     * Closes the server and waits (at most [joinMs], [JOIN_MS] by default) for the thread to end: the JDK closes a listening socket for good only when the thread blocked in its `accept` has left it, so
     * without the wait the port could still be taken a moment after the release, and the same process taking the lock again at once would find it "in use".
     */
    override fun close() {
        server.close()
        if (Thread.currentThread() === thread) return
        try {
            thread.join(joinMs)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        }
    }

    private companion object {
        const val RETRY_MS = 50L
        const val JOIN_MS = 500L
        val ANSWER_BYTES = "${ProjectionLock.TOKEN}\n".toByteArray(Charsets.US_ASCII)
    }
}
