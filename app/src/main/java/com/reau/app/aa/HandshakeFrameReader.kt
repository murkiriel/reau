package com.reau.app.aa

/**
 * Reads the frames Android Auto answers the version request with, one whole frame at a time and no further.
 *
 * The answer used to be whatever one read returned: a read that stopped inside the frame (3 bytes of it) was taken for an answer too short
 * to mean anything, and a read that took a second frame along (a bye, a late answer) threw the second away. Here the frame's own
 * header says how long it is (bytes 2 and 3, big-endian, count the type and what follows it; the channel, the flags and those two bytes
 * come on top, so 4 more), and each read asks for exactly what is missing from it: what comes after the frame stays in the connection for
 * the step that reads next (the TLS records), and a frame that arrives in pieces is put together, also across calls.
 *
 * It keeps the half of a frame between calls, so one reader serves one handshake.
 */
internal class HandshakeFrameReader(private val buffer: ByteArray) {
    private var have = 0
    private var total = 0

    /**
     * Reads until one frame is whole in the first bytes of the buffer, and returns its size. Returns 0 when nothing (more) came before
     * [deadline] (the half that did come is kept), and -1 when the connection ended or failed: what [AccessoryConnection.recvBlocking] says.
     * [now] is the clock of [deadline]; the wait of one read is what is left of it, 100 ms at least, as the handshake always waited.
     */
    fun read(connection: AccessoryConnection, deadline: Long, now: () -> Long): Int {
        var progressed = false
        var finished = false
        var result = 0
        while (!finished && !(progressed && now() >= deadline)) {
            val want = (if (total == 0) HEADER_SIZE else total) - have
            val chunk = ByteArray(want)
            val waitMs = (deadline - now()).toInt().coerceAtLeast(MIN_WAIT_MS)
            val got = connection.recvBlocking(chunk, want, waitMs, false)
            if (got <= 0) {
                result = got.coerceAtLeast(-1)
                finished = true
            } else {
                chunk.copyInto(buffer, have, 0, got)
                have += got
                progressed = true
                if (total == 0 && have >= HEADER_SIZE) {
                    val declared = ((buffer[2].toInt() and 0xFF) shl 8) or (buffer[3].toInt() and 0xFF)
                    // A length under 2 cannot even hold the type: the header alone is the frame, as a short read was before.
                    total = maxOf(FRAME_EXTRA + declared, HEADER_SIZE)
                }
                if (total != 0 && have == total) {
                    result = total
                    have = 0
                    total = 0
                    finished = true
                }
            }
        }
        return result
    }

    private companion object {
        /** Channel, flags, length (2) and type (2). */
        const val HEADER_SIZE = 6

        /** What the length does not count: the channel, the flags and the length itself. */
        const val FRAME_EXTRA = 4

        const val MIN_WAIT_MS = 100
    }
}
