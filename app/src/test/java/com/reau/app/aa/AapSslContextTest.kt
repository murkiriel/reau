package com.reau.app.aa

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.nio.ByteBuffer
import java.security.KeyStore
import java.security.PrivateKey
import java.security.cert.X509Certificate
import java.util.ArrayDeque
import java.util.Base64
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLEngine
import javax.net.ssl.SSLEngineResult.HandshakeStatus
import javax.net.ssl.SSLEngineResult.Status

/**
 * [AapSslContext] from the handshake on, against a phone made of the JDK's TLS server that speaks the AAP framing of the handshake
 * (the unit tests have no Android Auto): that the context hands its frames to [TlsFrameCodec] and that TLS 1.2, the only version
 * ever negotiated, comes out as it always did, one record to a frame.
 */
class AapSslContextTest {
    /** A test-only EC key and self-signed certificate; it protects nothing. */
    private val keyStoreBytes = Base64.getDecoder().decode(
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

    private fun keyStore() = KeyStore.getInstance("PKCS12").apply { load(ByteArrayInputStream(keyStoreBytes), PASSWORD) }

    /** The phone: it answers the handshake frame by frame, and keeps what it says in [toClient]. */
    private inner class Phone(protocols: Array<String>) : AccessoryConnection {
        val toClient = ArrayDeque<Byte>()
        val server: SSLEngine = SSLContext.getInstance("TLS").apply {
            val keys = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply { init(keyStore(), PASSWORD) }
            init(keys.keyManagers, null, null)
        }.createSSLEngine().apply {
            useClientMode = false
            enabledProtocols = protocols
        }

        override val isSingleMessage = true
        override val isConnected = true
        override fun connect() = true
        override fun disconnect() = Unit

        init {
            server.beginHandshake()
        }

        /** The client's handshake message: its payload goes to the engine, and what the engine has to say is queued. */
        override fun sendBlocking(buf: ByteArray, length: Int, timeout: Int): Int {
            val size = ((buf[2].toInt() and 0xFF) shl 8) or (buf[3].toInt() and 0xFF)
            drive(ByteBuffer.wrap(buf, 6, size - 2))
            return length
        }

        override fun recvBlocking(buf: ByteArray, length: Int, timeout: Int, readFully: Boolean): Int {
            if (toClient.size < length) return 0
            repeat(length) { buf[it] = toClient.poll()!! }
            return length
        }

        private fun drive(input: ByteBuffer) {
            val sink = ByteBuffer.allocate(70_000)
            while (true) {
                when (server.handshakeStatus) {
                    HandshakeStatus.NEED_TASK -> server.delegatedTask?.run()
                    HandshakeStatus.NEED_WRAP -> {
                        val out = ByteBuffer.allocate(70_000)
                        server.wrap(ByteBuffer.allocate(0), out)
                        queue(out.array().copyOf(out.position()))
                    }
                    else -> {
                        if (!input.hasRemaining()) return
                        val result = server.unwrap(input, sink)
                        if (result.bytesConsumed() == 0 && result.status != Status.OK) return
                    }
                }
            }
        }

        /** [records] as a handshake message of the AAP, the way Android Auto sends them. */
        fun queue(records: ByteArray) = Messages.createRawMessage(0, 3, 3, records).forEach { toClient.add(it) }

        /** Everything queued, as the records inside the frames (what the head unit's reader takes out of each frame). */
        fun queuedFrames(): List<ByteArray> {
            val frames = mutableListOf<ByteArray>()
            while (toClient.size >= 6) {
                val header = ByteArray(6) { toClient.poll()!! }
                val size = ((header[2].toInt() and 0xFF) shl 8) or (header[3].toInt() and 0xFF)
                frames += ByteArray(size - 2) { toClient.poll()!! }
            }
            return frames
        }

        fun say(plain: ByteArray): ByteArray {
            val out = ByteBuffer.allocate(70_000)
            assertEquals(plain.size, server.wrap(ByteBuffer.wrap(plain), out).bytesConsumed())
            return out.array().copyOf(out.position())
        }

        fun hear(records: ByteArray): ByteArray {
            val plain = ByteBuffer.allocate(70_000)
            val input = ByteBuffer.wrap(records)
            while (input.hasRemaining()) server.unwrap(input, plain)
            return plain.array().copyOf(plain.position())
        }
    }

    private fun context(): AapSslContext {
        val store = keyStore()
        val certificate = store.getCertificate("t") as X509Certificate
        val key = store.getKey("t", PASSWORD) as PrivateKey
        return AapSslContext(SingleKeyKeyManager(certificate, key), providerName = null)
    }

    private fun connected(vararg protocols: String): Triple<AapSslContext, Phone, String> {
        val phone = Phone(arrayOf(*protocols))
        val ssl = context()
        assertTrue("the handshake", ssl.performHandshake(phone))
        ssl.postHandshakeReset()
        return Triple(ssl, phone, phone.server.session.protocol)
    }

    private fun decrypt(ssl: AapSslContext, records: ByteArray): ByteArray? =
        ssl.decrypt(2, records.size, ByteArray(2) + records + ByteArray(2))?.let { it.data.copyOf(it.limit) }

    @Test
    fun `TLS 1_2 a record in a frame is decrypted and a message is one record, as always`() {
        val (ssl, phone, protocol) = connected("TLSv1.2")
        assertEquals("TLSv1.2", protocol)
        val plain = ByteArray(1200) { (it % 200).toByte() }
        assertArrayEquals(plain, decrypt(ssl, phone.say(plain)))
        val message = ByteArray(4 + 700) { (it % 100).toByte() }
        val out = ssl.encrypt(4, 700, message)!!
        assertEquals("one record: the header, the nonce, the data and the tag", 4 + 5 + 8 + 700 + 16, out.limit)
        assertEquals(out.data.size, out.limit)
        assertArrayEquals(message.copyOfRange(4, 704), phone.hear(out.data.copyOfRange(4, out.limit)))
    }

    @Test
    fun `TLS 1_2 a frame cut short and a frame of garbage are failures, not empty frames`() {
        val (ssl, phone, _) = connected("TLSv1.2")
        val record = phone.say(ByteArray(200) { 1 })
        assertEquals(null, decrypt(ssl, record.copyOf(record.size - 8)))
        assertEquals(null, decrypt(ssl, ByteArray(40) { 7 }))
    }

    @Test
    fun `TLS 1_3 two records in a frame, the tickets of the phone and a message of two records`() {
        val (ssl, phone, protocol) = connected("TLSv1.3")
        assertEquals("TLSv1.3", protocol)
        // What the phone said after its handshake, as the frames that follow it: its tickets.
        val frames = phone.queuedFrames()
        assertTrue("the JDK's server sends its tickets as the handshake ends", frames.isNotEmpty())
        for (records in frames) {
            val decrypted = ssl.decrypt(2, records.size, ByteArray(2) + records + ByteArray(2))
            assertNotNull("a frame of control records is not a failure", decrypted)
            assertSame("it is told by identity", TlsFrameCodec.CONTROL_ONLY, decrypted!!.data)
        }
        val first = ByteArray(500) { 1 }
        val second = ByteArray(800) { 2 }
        assertArrayEquals(first + second, decrypt(ssl, phone.say(first) + phone.say(second)))
        val big = ByteArray(4 + 30_000) { (it % 251).toByte() }
        val out = ssl.encrypt(4, 30_000, big)!!
        assertTrue("two records", out.limit > 4 + 30_000 + 2 * 20)
        assertArrayEquals(big.copyOfRange(4, big.size), phone.hear(out.data.copyOfRange(4, out.limit)))
    }

    @Test
    fun `TLS 1_2 a record with no application data is an empty plain text, not a control-only frame`() {
        val (ssl, phone, _) = connected("TLSv1.2")
        val out = ByteBuffer.allocate(70_000)
        phone.server.wrap(ByteBuffer.allocate(0), out)
        // The JDK may make no record at all for nothing to say; then there is nothing to read, which is the point.
        if (out.position() == 0) return
        val records = out.array().copyOf(out.position())
        val decrypted = ssl.decrypt(0, records.size, records)
        assertNotNull(decrypted)
        assertEquals(0, decrypted!!.data.size)
        assertNotSame(TlsFrameCodec.CONTROL_ONLY, decrypted.data)
    }

    @Test
    fun `the reset after the handshake waits for the lock of decrypt and encrypt`() {
        val (ssl, _, _) = connected("TLSv1.2")
        val done = java.util.concurrent.CountDownLatch(1)
        val resetter = Thread { ssl.postHandshakeReset(); done.countDown() }
        synchronized(ssl) {
            resetter.start()
            assertTrue("it must wait while the lock is held", !done.await(300, java.util.concurrent.TimeUnit.MILLISECONDS))
        }
        assertTrue("and go on when it is free", done.await(5, java.util.concurrent.TimeUnit.SECONDS))
    }

    @Test
    fun `TLS 1_3 is what is negotiated when the phone offers both, and TLS 1_2 when it only has that`() {
        assertEquals("TLSv1.3", connected("TLSv1.2", "TLSv1.3").third)
        assertEquals("TLSv1.2", connected("TLSv1.2").third)
    }

    private companion object {
        val PASSWORD = "testtest".toCharArray()
    }
}
