package com.reau.app.aa

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.security.KeyStore
import java.security.cert.X509Certificate
import java.util.Base64
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLEngine
import javax.net.ssl.SSLEngineResult
import javax.net.ssl.SSLEngineResult.HandshakeStatus
import javax.net.ssl.SSLEngineResult.Status
import javax.net.ssl.SSLException
import javax.net.ssl.SSLSession
import javax.net.ssl.X509TrustManager

/**
 * [TlsFrameCodec] with the JDK's real TLS (a client, REau's side, and a server, the phone's, joined in memory) and with an
 * engine that says what the test tells it, for the cases a real engine does not make on request (a KeyUpdate that wants an answer).
 */
class TlsFrameCodecTest {
    // ── real engines ───────────────────────────────────────────────────────────────────────────────────────

    /** A test-only EC key and self-signed certificate; it protects nothing. */
    private val serverKeyStore = (
            "MIID1gIBAzCCA4AGCSqGSIb3DQEHAaCCA3EEggNtMIIDaTCCASAGCSqGSIb3DQEHAaCCAREEggENMIIBCTCCAQUGCyqGSIb3" +
            "DQEMCgECoIG9MIG6MGYGCSqGSIb3DQEFDTBZMDgGCSqGSIb3DQEFDDArBBTRmrdJKsX4toLubyIv36iB31izxgICJxACASAw" +
            "DAYIKoZIhvcNAgkFADAdBglghkgBZQMEASoEEE8ezqME2tqcn/zUesQCjM8EUB/2Pe1c77xwLNDV9+RmstBeBUNqFjeU62L2" +
            "e+BTXs6pvNhsNwXjWpaB4le/hDLE8UMajqdFQEerps9lTLRdvZW1uEQjnPgqz+fAiaa1JRETMTYwEQYJKoZIhvcNAQkUMQQe" +
            "AgB0MCEGCSqGSIb3DQEJFTEUBBJUaW1lIDE3OTY5NTcxMTQ0MzEwggJBBgkqhkiG9w0BBwagggIyMIICLgIBADCCAicGCSqG" +
            "SIb3DQEHATBmBgkqhkiG9w0BBQ0wWTA4BgkqhkiG9w0BBQwwKwQULdBh1I+DYpUnpUCvo18xqbFuEfACAicQAgEgMAwGCCqG" +
            "SIb3DQIJBQAwHQYJYIZIAWUDBAEqBBDn0vHc+S+NBPyPb3wTKzo+gIIBsEsVVDAPgI3ml+oJkPTZlW6iRilexJGTUUrTMNhH" +
            "VzeNhKqwzeDL01FiLFnbytXt1OLyy0tV8QgqQU+4DxIuw3IhYB5bfdOPHPgNOALwam0I2J2nyNdUzLtpT0Ze7wBaRJZHsMH1" +
            "gh+idi+kXUY8/ei52TYYFyFfcLrQSGZhFXorDT0x8kcks4dGNKGa2ID7RZGdHA+dMNPeCKVALDQrg8SFSATtacurAzWzF9RA" +
            "B4jHm6QxZhPLGuvfRufUbDxgAThCn5kuV2RGq1mcaYoLPpHsIHvBoj/Enk2c2nsbIoSzShbJCpKmqEHmBTTtRXPwIxny78EO" +
            "jpVBYeWnlKKxt5c+EKZEEO9ZykW9tdXfoVpagXPCkk8ROLdDCvg2pZrAG8rD7P+sryEIWsW1vHdS6e0HvY9c6DTqIFiV7UHZ" +
            "w3gDHD6aMsXWsY2hQT44l72+x61RwxvU8UD/FnqoOS7uef2EIGjw8HhkMUB58GTc1L26qknGBQlCDRgWLfL+brzf6Xalzpty" +
            "h65p4fNA1gtRwb4A0OtKuw28e+O5X5TzsE+QqE8nsNQEDhfMnHJpq5256jBNMDEwDQYJYIZIAWUDBAIBBQAEIG0xdG5iNYNh" +
            "HeMBUxRB5EBRQHp4C+wFarRfRW1dfr2KBBS8MDmCnB7RzpPWSgwYvYBjxpIgOQICJxA="
        )

    private class Pair(val client: SSLEngine, val server: SSLEngine, private var pending: ByteArray) {
        val protocol: String get() = client.session.protocol

        /** What the phone sends next as records, one per `wrap`, plain text [plain]. */
        fun serverRecord(plain: ByteArray): ByteArray {
            val out = ByteBuffer.allocate(server.session.packetBufferSize)
            val result = server.wrap(ByteBuffer.wrap(plain), out)
            assertEquals(Status.OK, result.status)
            assertEquals(plain.size, result.bytesConsumed())
            // The tickets that came with the end of the handshake are read before the first message.
            return pending.also { pending = ByteArray(0) } + out.array().copyOf(out.position())
        }

        /** What the phone has to say without being asked (the tickets of TLS 1.3 after the handshake), as records. */
        fun serverOwnRecords(): ByteArray {
            val all = ByteArrayOutputStream()
            // What the phone sent as the handshake ended, which the client has not read yet (its tickets).
            all.write(pending)
            pending = ByteArray(0)
            var rounds = 0
            while (server.handshakeStatus == HandshakeStatus.NEED_WRAP && rounds++ < 8) {
                val out = ByteBuffer.allocate(server.session.packetBufferSize)
                server.wrap(ByteBuffer.allocate(0), out)
                all.write(out.array(), 0, out.position())
            }
            return all.toByteArray()
        }

        /** The client's records, as the phone reads them: its plain text. */
        fun serverReads(records: ByteArray): ByteArray {
            val plain = ByteBuffer.allocate(server.session.applicationBufferSize * 4)
            val input = ByteBuffer.wrap(records)
            while (input.hasRemaining()) {
                val result = server.unwrap(input, plain)
                assertEquals(Status.OK, result.status)
                if (result.bytesConsumed() == 0 && result.bytesProduced() == 0) break
            }
            return plain.array().copyOf(plain.position())
        }
    }

    private fun pair(protocol: String): Pair {
        val store = KeyStore.getInstance("PKCS12").apply {
            load(ByteArrayInputStream(Base64.getDecoder().decode(serverKeyStore)), "testtest".toCharArray())
        }
        val keys = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply { init(store, "testtest".toCharArray()) }
        val trustAll = object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) = Unit
            override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) = Unit
            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        }
        val serverContext = SSLContext.getInstance("TLS").apply { init(keys.keyManagers, null, null) }
        val clientContext = SSLContext.getInstance("TLS").apply { init(null, arrayOf(trustAll), null) }
        val server = serverContext.createSSLEngine().apply { useClientMode = false; enabledProtocols = arrayOf(protocol) }
        val client = clientContext.createSSLEngine("loopback", 1).apply { useClientMode = true; enabledProtocols = arrayOf(protocol) }
        return Pair(client, server, handshake(client, server))
    }

    /** The two engines talk until neither has more to say in the handshake. */
    private fun handshake(client: SSLEngine, server: SSLEngine): ByteArray {
        client.beginHandshake()
        server.beginHandshake()
        val toServer = ByteBuffer.allocate(65536).apply { flip() }
        val toClient = ByteBuffer.allocate(65536).apply { flip() }
        val sink = ByteBuffer.allocate(65536)
        var idle = 0
        var rounds = 0
        while (rounds++ < 200 && idle < 4) {
            val a = step(client, toClient, toServer, sink)
            val b = step(server, toServer, toClient, sink)
            idle = if (a || b) 0 else idle + 1
        }
        assertEquals(HandshakeStatus.NOT_HANDSHAKING, client.handshakeStatus)
        return ByteArray(toClient.remaining()).also { toClient.get(it) }
    }

    /** One step of one engine: wrap what it has to send into [out], or unwrap what is waiting in [input]. */
    private fun step(engine: SSLEngine, input: ByteBuffer, out: ByteBuffer, sink: ByteBuffer): Boolean {
        when (engine.handshakeStatus) {
            HandshakeStatus.NEED_TASK -> {
                engine.delegatedTask?.run()
                return true
            }
            HandshakeStatus.NEED_WRAP -> {
                out.compact()
                val result = engine.wrap(ByteBuffer.allocate(0), out)
                out.flip()
                return result.bytesProduced() > 0 || result.handshakeStatus != HandshakeStatus.NEED_WRAP
            }
            HandshakeStatus.NEED_UNWRAP -> {
                if (!input.hasRemaining()) return false
                sink.clear()
                val result = engine.unwrap(input, sink)
                return result.bytesConsumed() > 0
            }
            else -> return false
        }
    }

    private fun codecOf(pair: Pair, rx: Int = 131080, tx: Int = 20000) =
        TlsFrameCodec(pair.client, ByteBuffer.allocateDirect(rx), ByteBuffer.allocateDirect(tx))

    private fun frame(vararg parts: ByteArray): ByteArray = parts.fold(ByteArray(0)) { all, part -> all + part }

    private fun decode(codec: TlsFrameCodec, frame: ByteArray, lead: Int = 3): ByteArray? {
        // The frame lies inside a bigger buffer, as the read loop's does.
        val buffer = ByteArray(lead + frame.size + 7)
        frame.copyInto(buffer, lead)
        return codec.decode(lead, frame.size, buffer)
    }

    @Test
    fun `TLS 1_2 one record in the frame comes out whole, as it always did`() {
        val pair = pair("TLSv1.2")
        assertEquals("TLSv1.2", pair.protocol)
        val codec = codecOf(pair)
        val plain = ByteArray(1000) { it.toByte() }
        assertArrayEquals(plain, decode(codec, pair.serverRecord(plain)))
    }

    @Test
    fun `TLS 1_2 bytes after the record that are not a record are dropped and the data still comes`() {
        val pair = pair("TLSv1.2")
        val codec = codecOf(pair)
        val plain = ByteArray(300) { (it * 7).toByte() }
        assertArrayEquals("three bytes", plain, decode(codec, frame(pair.serverRecord(plain), byteArrayOf(1, 2, 3))))
        assertArrayEquals("twenty bytes, which the engine would refuse", plain, decode(codec, frame(pair.serverRecord(plain), ByteArray(20) { (it + 1).toByte() })))
        // And the engine is as it was: the next frame decodes.
        assertArrayEquals(plain, decode(codec, pair.serverRecord(plain)))
        assertArrayEquals("a record cut short", plain, decode(codec, frame(pair.serverRecord(plain), pair.serverRecord(plain).copyOf(30))))
    }

    @Test
    fun `TLS 1_2 a record cut short fails the frame`() {
        val pair = pair("TLSv1.2")
        val codec = codecOf(pair)
        val record = pair.serverRecord(ByteArray(300) { 5 })
        assertNull(decode(codec, record.copyOf(record.size - 10)))
    }

    @Test
    fun `TLS 1_2 a record that does not authenticate is an exception for the caller to log`() {
        val pair = pair("TLSv1.2")
        val codec = codecOf(pair)
        val record = pair.serverRecord(ByteArray(300) { 5 })
        record[record.size - 3] = (record[record.size - 3] + 1).toByte()
        try {
            decode(codec, record)
            fail("a record with a bad tag was accepted")
        } catch (_: SSLException) {
        }
    }

    @Test
    fun `TLS 1_2 the message is one record and the answer to it nothing but that record`() {
        val pair = pair("TLSv1.2")
        val codec = codecOf(pair)
        val plain = ByteArray(500) { (it % 251).toByte() }
        val buffer = ByteArray(4 + plain.size)
        plain.copyInto(buffer, 4)
        val out = codec.encode(4, plain.size, buffer)
        assertArrayEquals("the header's room is left", ByteArray(4), out.copyOf(4))
        // 5 (record header) + 8 (explicit nonce) + plain + 16 (tag) for AES-GCM.
        assertEquals(4 + 5 + 8 + plain.size + 16, out.size)
        assertArrayEquals(plain, pair.serverReads(out.copyOfRange(4, out.size)))
    }

    @Test
    fun `TLS 1_3 two records in one frame give the plain text of both, in order`() {
        val pair = pair("TLSv1.3")
        assertEquals("TLSv1.3", pair.protocol)
        val codec = codecOf(pair)
        val first = ByteArray(700) { 1 }
        val second = ByteArray(900) { 2 }
        val tickets = pair.serverOwnRecords()
        val decoded = decode(codec, frame(tickets, pair.serverRecord(first), pair.serverRecord(second)))
        assertNotNull(decoded)
        assertArrayEquals(first + second, decoded)
    }

    @Test
    fun `TLS 1_3 a frame of control records only is empty, not failed`() {
        val pair = pair("TLSv1.3")
        val codec = codecOf(pair)
        val tickets = pair.serverOwnRecords()
        assertTrue("the JDK's server sends its tickets as the handshake ends", tickets.isNotEmpty())
        val decoded = decode(codec, tickets)
        assertNotNull("a control-only frame is not a failure", decoded)
        assertSame("TLS 1.3: told by identity", TlsFrameCodec.CONTROL_ONLY, decoded)
        // The session goes on after it.
        val plain = ByteArray(64) { 9 }
        assertArrayEquals(plain, decode(codec, pair.serverRecord(plain)))
    }

    @Test
    fun `TLS 1_3 a message that is two records is read whole by the phone, with the output buffer too small for it first`() {
        val pair = pair("TLSv1.3")
        val codec = codecOf(pair, tx = 100)
        val plain = ByteArray(40000) { (it % 253).toByte() }
        val buffer = ByteArray(4 + plain.size)
        plain.copyInto(buffer, 4)
        val out = codec.encode(4, plain.size, buffer)
        assertTrue("more than one record of 16 KiB", out.size > plain.size + 2 * 20)
        assertArrayEquals(plain, pair.serverReads(out.copyOfRange(4, out.size)))
    }

    @Test
    fun `TLS 1_3 a plain text that does not fit the buffer makes the buffer bigger`() {
        val pair = pair("TLSv1.3")
        val codec = codecOf(pair, rx = 64)
        val first = ByteArray(5000) { 3 }
        val second = ByteArray(7000) { 4 }
        assertArrayEquals(first + second, decode(codec, frame(pair.serverRecord(first), pair.serverRecord(second))))
    }

    // ── scripted engine ────────────────────────────────────────────────────────────────────────────────────

    /** An engine that does what [onUnwrap] and [onWrap] say, and has the handshake status they leave. */
    private class Scripted(
        var status: HandshakeStatus = HandshakeStatus.NOT_HANDSHAKING,
        val protocol: String = "TLSv1.3",
        val onUnwrap: Scripted.(ByteBuffer, ByteBuffer) -> SSLEngineResult = { _, _ -> error("no unwrap") },
        val onWrap: Scripted.(ByteBuffer, ByteBuffer) -> SSLEngineResult = { _, _ -> error("no wrap") },
    ) : SSLEngine() {
        var unwraps = 0
        var wraps = 0
        override fun wrap(srcs: Array<ByteBuffer>, offset: Int, length: Int, dst: ByteBuffer): SSLEngineResult {
            wraps++
            return onWrap(srcs[offset], dst)
        }
        override fun unwrap(src: ByteBuffer, dsts: Array<ByteBuffer>, offset: Int, length: Int): SSLEngineResult {
            unwraps++
            return onUnwrap(src, dsts[offset])
        }
        override fun getHandshakeStatus(): HandshakeStatus = status
        override fun getDelegatedTask(): Runnable? = null
        override fun getSession(): SSLSession = java.lang.reflect.Proxy.newProxyInstance(
            SSLSession::class.java.classLoader, arrayOf(SSLSession::class.java),
        ) { _, method, _ -> if (method.name == "getProtocol") protocol else error("no ${method.name}") } as SSLSession
        override fun getPeerHost(): String? = null
        override fun getPeerPort(): Int = 0
        override fun closeInbound() = Unit
        override fun isInboundDone() = false
        override fun closeOutbound() = Unit
        override fun isOutboundDone() = false
        override fun getSupportedCipherSuites(): Array<String> = emptyArray()
        override fun getEnabledCipherSuites(): Array<String> = emptyArray()
        override fun setEnabledCipherSuites(suites: Array<String>?) = Unit
        override fun getSupportedProtocols(): Array<String> = emptyArray()
        override fun getEnabledProtocols(): Array<String> = emptyArray()
        override fun setEnabledProtocols(protocols: Array<String>?) = Unit
        override fun beginHandshake() = Unit
        override fun setUseClientMode(mode: Boolean) = Unit
        override fun getUseClientMode() = true
        override fun setNeedClientAuth(need: Boolean) = Unit
        override fun getNeedClientAuth() = false
        override fun setWantClientAuth(want: Boolean) = Unit
        override fun getWantClientAuth() = false
        override fun setEnableSessionCreation(flag: Boolean) = Unit
        override fun getEnableSessionCreation() = true
    }

    private fun result(status: Status, hs: HandshakeStatus, consumed: Int, produced: Int) = SSLEngineResult(status, hs, consumed, produced)

    /** An unwrap that eats the whole input and makes [out] plain bytes. */
    private fun Scripted.eat(src: ByteBuffer, dst: ByteBuffer, out: Int, next: HandshakeStatus): SSLEngineResult {
        val taken = src.remaining()
        src.position(src.limit())
        repeat(out) { dst.put(0x41) }
        status = next
        return result(Status.OK, next, taken, out)
    }

    /** A KeyUpdate that asks for an answer: eaten, nothing made, and the engine wants to `wrap`. */
    private fun keyUpdateEngine(answer: ByteArray = byteArrayOf(9, 9, 9)) = Scripted(
        onUnwrap = { src, dst -> eat(src, dst, 0, HandshakeStatus.NEED_WRAP) },
        onWrap = { src, dst ->
            if (status == HandshakeStatus.NEED_WRAP) {
                dst.put(answer)
                status = HandshakeStatus.NOT_HANDSHAKING
                result(Status.OK, HandshakeStatus.NOT_HANDSHAKING, 0, answer.size)
            } else {
                val n = src.remaining()
                dst.put(0x52)
                while (src.hasRemaining()) dst.put(src.get())
                result(Status.OK, HandshakeStatus.NOT_HANDSHAKING, n, n + 1)
            }
        },
    )

    private fun scripted(engine: Scripted, rx: Int = 4096, tx: Int = 4096, answers: Boolean = true) =
        TlsFrameCodec(engine, ByteBuffer.allocateDirect(rx), ByteBuffer.allocateDirect(tx)) { answers }

    @Test
    fun `by default only a TLS 1_3 engine that wants to wrap is answered`() {
        for ((protocol, answered) in listOf("TLSv1.3" to 1, "TLSv1.2" to 0)) {
            val engine = keyUpdateEngine().let { Scripted(it.status, protocol, it.onUnwrap, it.onWrap) }
            val codec = TlsFrameCodec(engine, ByteBuffer.allocateDirect(4096), ByteBuffer.allocateDirect(4096))
            assertEquals(protocol, 0, codec.decode(0, 10, ByteArray(10))!!.size)
            assertEquals(protocol, answered, engine.wraps)
        }
    }

    @Test
    fun `an unwrap that says it took bytes it did not take is stopped by the limit of rounds`() {
        val engine = Scripted(onUnwrap = { _, _ -> result(Status.OK, HandshakeStatus.NOT_HANDSHAKING, 1, 0) })
        val record = byteArrayOf(23, 3, 3, 0, 5, 0, 0, 0, 0, 0)
        assertNull(scripted(engine).decode(0, 10, record))
        assertTrue("stopped, not spinning for ever", engine.unwraps in 100..100_000)
    }

    @Test
    fun `a KeyUpdate that asks for an answer is answered at once and the answer goes before the next message`() {
        val engine = keyUpdateEngine()
        val codec = scripted(engine)
        val decoded = codec.decode(0, 10, ByteArray(10))
        assertNotNull("a control record is not a failure", decoded)
        assertSame(TlsFrameCodec.CONTROL_ONLY, decoded)
        assertEquals("answered in the same call", 1, engine.wraps)
        assertEquals(HandshakeStatus.NOT_HANDSHAKING, engine.status)
        val message = byteArrayOf(0, 0, 0, 0, 7, 8)
        assertArrayEquals(byteArrayOf(0, 0, 0, 0, 9, 9, 9, 0x52, 7, 8), codec.encode(4, 2, message))
        // The answer was sent once.
        assertArrayEquals(byteArrayOf(0, 0, 0, 0, 0x52, 7, 8), codec.encode(4, 2, message))
    }

    @Test
    fun `an engine that is not to be answered is left alone`() {
        val engine = keyUpdateEngine()
        val codec = scripted(engine, answers = false)
        val decoded = codec.decode(0, 10, ByteArray(10))!!
        assertEquals(0, decoded.size)
        assertNotSame("not TLS 1.3: an empty plain text, not a control-only frame", TlsFrameCodec.CONTROL_ONLY, decoded)
        assertEquals(0, engine.wraps)
    }

    @Test
    fun `an engine that wants to wrap and makes nothing does not hold the frame`() {
        val engine = Scripted(
            onUnwrap = { src, dst -> eat(src, dst, 0, HandshakeStatus.NEED_WRAP) },
            onWrap = { _, _ -> result(Status.OK, HandshakeStatus.NEED_WRAP, 0, 0) },
        )
        assertSame(TlsFrameCodec.CONTROL_ONLY, scripted(engine).decode(0, 10, ByteArray(10)))
        assertEquals(1, engine.wraps)
    }

    @Test
    fun `an engine that answers without end fails the frame`() {
        val engine = Scripted(
            onUnwrap = { src, dst -> eat(src, dst, 0, HandshakeStatus.NEED_WRAP) },
            onWrap = { _, dst ->
                dst.put(1)
                result(Status.OK, HandshakeStatus.NEED_WRAP, 0, 1)
            },
        )
        try {
            scripted(engine).decode(0, 10, ByteArray(10))
            fail("answers without end were accepted")
        } catch (_: SSLException) {
        }
        assertTrue("and it stopped", engine.wraps < 100)
    }

    @Test
    fun `TLS 1_2 an unwrap that is OK and makes nothing is an empty plain text, never a control-only frame`() {
        val engine = Scripted(protocol = "TLSv1.2", onUnwrap = { src, dst -> eat(src, dst, 0, HandshakeStatus.NOT_HANDSHAKING) })
        val codec = TlsFrameCodec(engine, ByteBuffer.allocateDirect(4096), ByteBuffer.allocateDirect(4096))
        val decoded = codec.decode(0, 10, ByteArray(10))
        assertNotNull(decoded)
        assertEquals(0, decoded!!.size)
        assertNotSame(TlsFrameCodec.CONTROL_ONLY, decoded)
    }

    @Test
    fun `TLS 1_2 a record with no data from the real engine, and a close alert`() {
        val pair = pair("TLSv1.2")
        val codec = codecOf(pair)
        val out = ByteBuffer.allocate(pair.server.session.packetBufferSize)
        pair.server.wrap(ByteBuffer.allocate(0), out)
        if (out.position() > 0) {
            val decoded = decode(codec, out.array().copyOf(out.position()))
            assertNotNull(decoded)
            assertEquals(0, decoded!!.size)
            assertNotSame(TlsFrameCodec.CONTROL_ONLY, decoded)
        }
        // The server says goodbye (a warning alert, close_notify): the engine answers CLOSED, which fails the frame.
        pair.server.closeOutbound()
        val alert = ByteBuffer.allocate(pair.server.session.packetBufferSize)
        pair.server.wrap(ByteBuffer.allocate(0), alert)
        assertTrue("the alert was made", alert.position() > 0)
        assertNull(decode(codec, alert.array().copyOf(alert.position())))
    }

    @Test
    fun `an unwrap that makes no progress ends the frame, it does not spin`() {
        val engine = Scripted(onUnwrap = { _, _ -> result(Status.OK, HandshakeStatus.NOT_HANDSHAKING, 0, 0) })
        assertNull(scripted(engine).decode(0, 10, ByteArray(10)))
        assertEquals(1, engine.unwraps)
    }

    @Test
    fun `an unwrap that closes or lacks bytes, with nothing made, fails the frame`() {
        for (status in listOf(Status.BUFFER_UNDERFLOW, Status.CLOSED)) {
            val engine = Scripted(onUnwrap = { _, _ -> result(status, HandshakeStatus.NOT_HANDSHAKING, 0, 0) })
            assertNull("$status", scripted(engine).decode(0, 10, ByteArray(10)))
        }
    }

    @Test
    fun `a plain text too big for the buffer grows it and keeps what was made`() {
        // Each record makes 3000 bytes, and wants room for 3000 before it starts.
        var record = 0
        val engine = Scripted(
            onUnwrap = { src, dst ->
                if (dst.remaining() < 3000) {
                    result(Status.BUFFER_OVERFLOW, HandshakeStatus.NOT_HANDSHAKING, 0, 0)
                } else {
                    record++
                    src.position(src.position() + 5)
                    repeat(3000) { dst.put(record.toByte()) }
                    result(Status.OK, HandshakeStatus.NOT_HANDSHAKING, 5, 3000)
                }
            },
        )
        // Two records of five bytes: type 23, version 3.3, length 0.
        val two = byteArrayOf(23, 3, 3, 0, 0, 23, 3, 3, 0, 0)
        val plain = scripted(engine, rx = 3000).decode(0, two.size, two)!!
        assertEquals(6000, plain.size)
        assertTrue(plain.take(3000).all { it == 1.toByte() })
        assertTrue(plain.drop(3000).all { it == 2.toByte() })
    }

    @Test
    fun `a buffer that cannot grow any more fails the frame`() {
        val engine = Scripted(onUnwrap = { _, _ -> result(Status.BUFFER_OVERFLOW, HandshakeStatus.NOT_HANDSHAKING, 0, 0) })
        assertNull(scripted(engine, rx = 1 shl 20).decode(0, 10, ByteArray(10)))
    }

    @Test
    fun `a wrap that takes the message a piece at a time is run until all of it is taken`() {
        val engine = Scripted(
            onWrap = { src, dst ->
                val n = minOf(2, src.remaining())
                repeat(n) { dst.put(src.get()) }
                result(Status.OK, HandshakeStatus.NOT_HANDSHAKING, n, n)
            },
        )
        val out = scripted(engine).encode(1, 5, byteArrayOf(0, 1, 2, 3, 4, 5))
        assertArrayEquals(byteArrayOf(0, 1, 2, 3, 4, 5), out)
        assertEquals(3, engine.wraps)
    }

    @Test
    fun `a wrap that makes bytes and takes none is stopped by the limit of rounds`() {
        val engine = Scripted(
            onWrap = { _, dst ->
                dst.put(1)
                result(Status.OK, HandshakeStatus.NOT_HANDSHAKING, 0, 1)
            },
        )
        try {
            scripted(engine).encode(0, 3, byteArrayOf(1, 2, 3))
            fail("a message that was never taken was sent")
        } catch (_: SSLException) {
        }
        assertTrue("stopped, not spinning for ever: ${engine.wraps}", engine.wraps in 100..100_000)
    }

    @Test
    fun `a wrap that takes nothing fails the message instead of sending part of it`() {
        val engine = Scripted(onWrap = { _, _ -> result(Status.OK, HandshakeStatus.NOT_HANDSHAKING, 0, 0) })
        try {
            scripted(engine).encode(0, 3, byteArrayOf(1, 2, 3))
            fail("a message that was not taken was sent")
        } catch (_: SSLException) {
        }
        assertEquals(1, engine.wraps)
    }

    @Test
    fun `a message that makes more than a frame holds fails`() {
        val engine = Scripted(
            onWrap = { src, dst ->
                val n = src.remaining()
                src.position(src.limit())
                repeat(n) { dst.put(1) }
                result(Status.OK, HandshakeStatus.NOT_HANDSHAKING, n, n)
            },
        )
        try {
            scripted(engine, tx = 1 shl 20).encode(0, 70000, ByteArray(70000))
            fail("a frame over 65535 bytes was made")
        } catch (_: SSLException) {
        }
    }

    @Test
    fun `a recognised record starts with a known type, a 3 dot x version and all of its length`() {
        fun ahead(vararg b: Int) = TlsFrameCodec.wholeRecordAhead(ByteBuffer.wrap(ByteArray(b.size) { b[it].toByte() }))
        assertTrue(ahead(23, 3, 3, 0, 2, 9, 9))
        assertTrue(ahead(22, 3, 1, 0, 0))
        assertFalse("the length goes past the end", ahead(23, 3, 3, 0, 3, 9, 9))
        assertFalse("not a record type", ahead(24, 3, 3, 0, 0))
        assertFalse("not a 3.x version", ahead(23, 2, 3, 0, 0))
        assertFalse("not a version of TLS", ahead(23, 3, 9, 0, 0))
        assertFalse("too short for a header", ahead(23, 3, 3, 0))
    }
}
