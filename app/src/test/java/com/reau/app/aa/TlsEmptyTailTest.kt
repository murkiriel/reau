package com.reau.app.aa

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A frame of TLS 1.3 control records only (a ticket, a KeyUpdate) is skipped, unless it is a middle or last piece of a message put back together
 * here (video, music and phone cards): then it goes on as an empty piece, so a LAST with nothing in it still closes the run before it (15/12/2026,
 * the third part of open-headunit's ae83901e, written again). TLS 1.2, which never has such a frame, and every other frame are as they were.
 */
class TlsEmptyTailTest {
    private class Ssl(private val answer: ByteArray) : AapSsl {
        override fun decrypt(start: Int, length: Int, buffer: ByteArray): ByteArrayWithLimit = ByteArrayWithLimit(answer, answer.size)
        override fun encrypt(offset: Int, length: Int, buffer: ByteArray): ByteArrayWithLimit? = null
        override fun postHandshakeReset() = Unit
        override fun performHandshake(connection: AccessoryConnection) = true
        override fun release() = Unit
    }

    private fun header(chan: Int, flags: Int) = AapMessageIncoming.EncryptedHeader().apply {
        byteArrayOf(chan.toByte(), flags.toByte(), 0, 4).copyInto(buf)
        decode()
    }

    private fun read(chan: Int, flags: Int, answer: ByteArray, note: ControlOnlyFrames? = ControlOnlyFrames()): AapMessage? =
        AapMessageIncoming.decrypt(header(chan, flags), 0, ByteArray(4), Ssl(answer), note)

    @Test
    fun `the empty last piece of a video frame goes on, empty, with its flags`() {
        val message = read(Channel.ID_VID, 0x0A, TlsFrameCodec.CONTROL_ONLY)
        assertNotNull(message)
        assertEquals(0x0A, message!!.flags.toInt())
        assertEquals(0, message.size)
    }

    @Test
    fun `the empty last piece closes the run that the assembler had open, as the run's own last piece would`() {
        val assembler = VideoFragmentAssembler()
        assembler.onMessage(0x09, payloadStartsAt10 = false, payloadStartsAt2 = true)
        assembler.onMessage(0x08, payloadStartsAt10 = false, payloadStartsAt2 = false)
        val tail = read(Channel.ID_VID, 0x0A, TlsFrameCodec.CONTROL_ONLY)!!
        val decision = assembler.onMessage(tail.flags.toInt(), payloadStartsAt10 = false, payloadStartsAt2 = false)
        assertEquals(VideoFragmentAssembler.Action.AppendAndDecode, decision.action)
        assertNull(decision.anomaly)
        assertTrue("no run left open", !assembler.isAssembling)
    }

    @Test
    fun `a middle piece of the music and phone cards goes on too`() {
        for (chan in listOf(Channel.ID_MPB, Channel.ID_PHONE, Channel.ID_VID)) {
            assertNotNull("channel $chan", read(chan, 0x08, TlsFrameCodec.CONTROL_ONLY))
        }
    }

    @Test
    fun `a control-only frame that starts a message or is whole is skipped, as before`() {
        for (flags in listOf(0x0B, 0x09)) assertNull("flags $flags", read(Channel.ID_VID, flags, TlsFrameCodec.CONTROL_ONLY))
    }

    @Test
    fun `a control-only continuation on a channel that does not put its pieces back together is skipped, as before`() {
        for (chan in listOf(Channel.ID_CTR, Channel.ID_INP, Channel.ID_AUD, Channel.ID_SEN)) {
            assertNull("channel $chan", read(chan, 0x0A, TlsFrameCodec.CONTROL_ONLY))
        }
    }

    @Test
    fun `a skipped control-only frame is still told to the note, and the empty piece is not`() {
        val skipped = ControlOnlyFrames()
        assertNull(read(Channel.ID_VID, 0x0B, TlsFrameCodec.CONTROL_ONLY, skipped))
        assertTrue(skipped.take())
        val goesOn = ControlOnlyFrames()
        read(Channel.ID_VID, 0x0A, TlsFrameCodec.CONTROL_ONLY, goesOn)
        assertTrue("no stale mark left for a later failure", !goesOn.take())
    }

    @Test
    fun `an empty plain text that is no control-only frame (TLS 1_2), and a read with no note for it, are dropped as before`() {
        assertNull(read(Channel.ID_VID, 0x0A, ByteArray(0)))
        assertNull(read(Channel.ID_VID, 0x0A, TlsFrameCodec.CONTROL_ONLY, note = null))
    }

    @Test
    fun `a continuation with data is the message it was`() {
        val message = read(Channel.ID_VID, 0x0A, byteArrayOf(1, 2, 3))!!
        assertEquals(3, message.size)
    }
}
