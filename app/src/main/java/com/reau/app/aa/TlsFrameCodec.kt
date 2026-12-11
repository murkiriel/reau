// Idea from Open Headunit (AGPL-3.0), commits cfbd2cbb, 31098a93 and ae83901e: the body of one AAP frame can hold several TLS
// records and TLS 1.3 sends control records after the handshake. Written for REau's own driver, not copied.
package com.reau.app.aa

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import javax.net.ssl.SSLEngine
import javax.net.ssl.SSLEngineResult
import javax.net.ssl.SSLException

/**
 * The TLS of the application phase, one AAP frame at a time. Only TLS 1.2 has ever been negotiated (every one of the
 * recorded sessions), and there a frame is exactly one record, so the first `unwrap` or `wrap` takes the whole frame and
 * the code below it never runs. It is there for a version of Android Auto that negotiates TLS 1.3:
 *
 *  - The body of a frame can hold more than one record; the plain text of all of them is joined, in order. Bytes that do not
 *    make a whole record after the first one are dropped, as they always were, and logged.
 *  - In TLS 1.3 a frame whose records carry no application data (a NewSessionTicket, a KeyUpdate) decodes to [CONTROL_ONLY]:
 *    that is not a failure ([decode] answers null for a frame that failed). In TLS 1.2 there are no such records, so a frame
 *    with no data stays what it always was, an empty array that the readers count as a failure.
 *  - A KeyUpdate that asks for an answer leaves the engine wanting to `wrap`; the answer is made at once, so the engine's keys
 *    move on in step with the peer's, and is put in front of the next message that [encode] sends, since the peer has to read
 *    it before anything under the new keys.
 *  - A `wrap` that makes several records is run until everything is consumed.
 *
 * Every loop is bounded and ends when a round makes no progress. The caller holds the lock of the engine.
 */
internal class TlsFrameCodec(
    private val engine: SSLEngine,
    private var rx: ByteBuffer,
    private var tx: ByteBuffer,
    /**
     * Whether the session is TLS 1.3, the only version with control records after the handshake: only then is an engine that
     * wants to `wrap` outside of a handshake answered, and only then is a frame with no application data a control-only frame.
     */
    private val tls13: () -> Boolean = { engine.session.protocol == TLS_13 },
) {
    /** The records that answer the peer's control records, in the order the engine made them, until a message takes them along. */
    private val control = ByteArrayOutputStream()

    fun reset() {
        rx.clear()
        tx.clear()
        control.reset()
    }

    /**
     * The plain text of the frame at [start], [length] bytes long: [CONTROL_ONLY] (by identity) when a TLS 1.3 frame held only
     * control records, null when it failed (not a whole record, the engine closed). An exception is for the caller to log.
     */
    fun decode(start: Int, length: Int, buffer: ByteArray): ByteArray? {
        rx.clear()
        val encrypted = ByteBuffer.wrap(buffer, start, length)
        if (!unwrapAll(encrypted)) return null
        val plain = ByteArray(rx.position())
        rx.flip()
        rx.get(plain)
        return if (plain.isEmpty() && tls13()) CONTROL_ONLY else plain
    }

    /** False when the frame failed. */
    @Suppress("ReturnCount", "CyclomaticComplexMethod") // one loop with its exits: the frame's end, a failure, no progress
    private fun unwrapAll(encrypted: ByteBuffer): Boolean {
        var rounds = 0
        while (true) {
            // After the first record, what is left must be a whole record; anything else was never taken and is not now.
            if (rounds > 0 && !wholeRecordAhead(encrypted)) {
                AaLog.w("SSL Decrypt: ${encrypted.remaining()} B after a TLS record are not a whole record; dropped")
                return true
            }
            val result = engine.unwrap(encrypted, rx)
            val ranTasks = runTasks(result)
            if (AaLog.LOG_VERBOSE || result.bytesProduced() == 0) {
                AaLog.d("SSL Decrypt Status: ${result.status}, Produced: ${result.bytesProduced()}, Consumed: ${result.bytesConsumed()}")
            }
            var answered = false
            when (result.status) {
                SSLEngineResult.Status.BUFFER_OVERFLOW -> {
                    rx = grown(rx) ?: return false
                    answered = true // room made: the same bytes are tried again
                }
                SSLEngineResult.Status.BUFFER_UNDERFLOW, SSLEngineResult.Status.CLOSED -> return rx.position() > 0
                else -> answered = answerControl()
            }
            if (result.status == SSLEngineResult.Status.OK && !encrypted.hasRemaining()) return true
            val progress = result.bytesConsumed() > 0 || result.bytesProduced() > 0 || ranTasks || answered
            if (!progress || ++rounds >= MAX_ROUNDS) {
                AaLog.w("SSL Decrypt: stopped with ${encrypted.remaining()} B left (round $rounds, ${result.status}, ${result.handshakeStatus})")
                return rx.position() > 0
            }
        }
    }

    /** True when the engine's wish to `wrap` was answered (nothing to answer is false). */
    private fun answerControl(): Boolean {
        var answered = false
        var rounds = 0
        while (engine.handshakeStatus == SSLEngineResult.HandshakeStatus.NEED_WRAP && tls13()) {
            if (++rounds > MAX_CONTROL_ROUNDS) fail("TLS control answers did not settle")
            tx.clear()
            val result = engine.wrap(NO_BYTES.duplicate(), tx)
            runTasks(result)
            if (result.status == SSLEngineResult.Status.BUFFER_OVERFLOW) {
                tx = grown(tx) ?: fail("TLS control answer does not fit its buffer")
                continue
            }
            if (result.status != SSLEngineResult.Status.OK) fail("TLS control answer: ${result.status}")
            if (tx.position() == 0) return answered
            queueControl()
            answered = true
        }
        return answered
    }

    /** What the last `wrap` made goes to the queue of answers, which the next message takes along. */
    private fun queueControl() {
        val made = tx.position()
        if (control.size() + made > MAX_FRAME_BYTES) fail("TLS control answers exceed one frame")
        tx.flip()
        val record = ByteArray(made)
        tx.get(record)
        control.write(record)
        AaLog.i("SSL: answered a TLS control record with $made B (sent with the next message)")
    }

    private fun fail(why: String): Nothing = throw SSLException(why)

    /**
     * The records of the message at [offset], [length] bytes long, with [offset] bytes in front for the caller's header
     * (the answers to control records, if any are waiting, go in front of the message's own records).
     */
    @Suppress("ReturnCount") // a loop with its exits: all taken, closed, no progress
    fun encode(offset: Int, length: Int, buffer: ByteArray): ByteArray {
        tx.clear()
        val plain = ByteBuffer.wrap(buffer, offset, length)
        var rounds = 0
        while (true) {
            val result = engine.wrap(plain, tx)
            runTasks(result)
            when (result.status) {
                SSLEngineResult.Status.BUFFER_OVERFLOW -> tx = grown(tx) ?: fail("TLS output does not fit its buffer")
                SSLEngineResult.Status.CLOSED -> return assemble(offset)
                else -> if (!plain.hasRemaining()) return assemble(offset)
            }
            val progress = result.bytesConsumed() > 0 || result.bytesProduced() > 0 || result.status == SSLEngineResult.Status.BUFFER_OVERFLOW
            if (!progress || ++rounds >= MAX_ROUNDS) {
                fail("TLS wrap stopped with ${plain.remaining()} B not encrypted (${result.status}, ${result.handshakeStatus})")
            }
        }
    }

    private fun assemble(offset: Int): ByteArray {
        val waiting = control.size()
        val total = waiting + tx.position()
        if (total > MAX_FRAME_BYTES) fail("TLS output of $total B does not fit one AAP frame")
        val out = ByteArray(offset + total)
        if (waiting > 0) {
            control.toByteArray().copyInto(out, offset)
            control.reset()
        }
        tx.flip()
        tx.get(out, offset + waiting, tx.remaining())
        return out
    }

    /** Runs what the engine delegated; true when there was any. */
    private fun runTasks(result: SSLEngineResult): Boolean {
        if (result.handshakeStatus != SSLEngineResult.HandshakeStatus.NEED_TASK) return false
        var task: Runnable? = engine.delegatedTask
        while (task != null) {
            task.run()
            task = engine.delegatedTask
        }
        if (engine.handshakeStatus == SSLEngineResult.HandshakeStatus.NEED_TASK) error("handshake shouldn't need additional tasks")
        return true
    }

    /** [buffer] in a buffer twice as big, with what it held; null at the limit. */
    private fun grown(buffer: ByteBuffer): ByteBuffer? {
        if (buffer.capacity() >= MAX_BUFFER_BYTES) return null
        val bigger = ByteBuffer.allocateDirect(minOf(MAX_BUFFER_BYTES, buffer.capacity() * 2))
        buffer.flip()
        bigger.put(buffer)
        return bigger
    }

    companion object {
        const val TLS_13 = "TLSv1.3"

        /** What a TLS 1.3 frame with no application data decodes to; recognised by identity, never by size. */
        val CONTROL_ONLY = ByteArray(0)

        private val NO_BYTES = ByteBuffer.allocate(0)

        /** The AAP frame's length is two bytes. */
        const val MAX_FRAME_BYTES = 0xFFFF

        private const val MAX_BUFFER_BYTES = 1 shl 20
        private const val MAX_ROUNDS = 4096
        private const val MAX_CONTROL_ROUNDS = 16

        /** The TLS record header: type, version (two bytes), length (two bytes). */
        private const val RECORD_HEADER = 5

        /** Whether the bytes ahead start a whole TLS record: a known type, a 3.x version, and all of the length there. */
        internal fun wholeRecordAhead(bytes: ByteBuffer): Boolean {
            if (bytes.remaining() < RECORD_HEADER) return false
            val at = bytes.position()
            val type = bytes.get(at).toInt() and 0xFF
            val major = bytes.get(at + 1).toInt()
            val minor = bytes.get(at + 2).toInt()
            val size = ((bytes.get(at + 3).toInt() and 0xFF) shl 8) or (bytes.get(at + 4).toInt() and 0xFF)
            return type in 20..23 && major == 3 && minor in 0..4 && RECORD_HEADER + size <= bytes.remaining()
        }
    }
}
