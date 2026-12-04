package com.reau.app.stream

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The video held while the dash is quiet ([RtpOutput.suspend], [RtpOutput.resume]; ride of 04/12/2026), by behaviour, with an encoder that emits P, P, IDR... and frames of three RTP
 * packets each: no frame that refers to one the dash did not get goes out between the hold and the first keyframe after the resume, a frame being sent when the hold comes goes out whole,
 * and nothing dropped counts as sent. (The dash that is shown a P frame after a hole in the frame numbers freezes its decoder, measured in the dash's behaviour.)
 */
class RtpOutputSuspendTest {
    private val packets = mutableListOf<ByteArray>()
    private val encoder = Any()
    private var onPacket: (ByteArray) -> Unit = {}
    private val keyframesTold = mutableListOf<Int>()
    private val framesTold = mutableListOf<Boolean>()
    private val output = RtpOutput(
        onKeyframe = { bytes, _ -> keyframesTold += bytes },
        onFrame = { _, _, key, _ -> framesTold += key },
    ) { packets += it; onPacket(it) }.also { it.switchTo(encoder) }

    private fun bytes(vararg values: Int) = ByteArray(values.size) { values[it].toByte() }

    private val config = bytes(0, 0, 0, 1, 0x67, 0x42, 0xC0, 0x29, 0x11, 0, 0, 0, 1, 0x68, 0x22)

    /** An IDR, or a P frame, of 3 000 bytes: three RTP packets, the last with the marker bit. [id] is the first payload byte, to tell the frames apart. */
    private fun big(nalHeader: Int, id: Int) = bytes(0, 0, 0, 1, nalHeader, id) + ByteArray(3_000) { 0x11 }

    private fun idr(id: Int) = big(0x65, id)
    private fun p(id: Int) = big(0x41, id)

    /** The frames whole: the packets with the marker bit, the last of each frame. */
    private fun markers() = packets.count { it[1].toInt() and 0x80 != 0 }

    private fun feedLive(data: ByteArray, key: Boolean) = output.onEncoded(encoder, data, key, 0L)

    @Test
    fun `the hold closes the gate whole frames at a time, and no P frame goes out between it and the first keyframe after the resume`() {
        feedLive(config, false)
        feedLive(idr(1), true)
        feedLive(p(2), false)
        assertEquals("an IDR and a P frame, three packets each", 6, packets.size)
        output.suspend()
        val sentBeforeTheHold = packets.size

        // The encoder goes on: P frames and, by its own interval, a keyframe, all while the dash is quiet.
        feedLive(p(3), false)
        feedLive(p(4), false)
        feedLive(idr(5), true)
        feedLive(p(6), false)
        assertEquals("nothing went out, not even the keyframe the encoder made by itself", sentBeforeTheHold, packets.size)

        // The dash speaks again: the output is heard, the gate stays closed until the keyframe that was asked for.
        assertEquals("the frames dropped while held", 4, output.resume())
        feedLive(p(7), false)
        feedLive(p(8), false)
        assertEquals("a P frame after the resume still has no keyframe before it", sentBeforeTheHold, packets.size)
        feedLive(idr(9), true)
        feedLive(p(10), false)
        assertEquals("the keyframe and the P frame that follows it", sentBeforeTheHold + 6, packets.size)
        assertEquals("every frame went out whole: its last packet has the marker", 4, markers())
        assertEquals("what was told as sent is what went out", listOf(true, false, true, false), framesTold)
        assertEquals("a keyframe made while held is not a keyframe sent", 2, keyframesTold.size)
    }

    @Test
    fun `a frame being sent when the hold comes goes out whole, and the next one is the first dropped`() {
        feedLive(config, false)
        feedLive(idr(1), true)
        val holder = Thread { output.suspend() }
        var started = false
        onPacket = {
            if (!started && packets.size == 5) {
                // The hold is asked for in the middle of the second frame's packets (the second packet of it), from another thread, as the heartbeat's is.
                started = true
                holder.start()
                val deadline = System.currentTimeMillis() + 3_000
                while (holder.state != Thread.State.BLOCKED && System.currentTimeMillis() < deadline) Thread.sleep(1)
                assertEquals("the hold waits for the frame that is being sent", Thread.State.BLOCKED, holder.state)
            }
        }
        feedLive(p(2), false)
        assertEquals("the IDR's three packets and the three of the frame the hold came in the middle of", 6, packets.size)
        holder.join(3_000)
        assertFalse(holder.isAlive)
        feedLive(p(3), false)
        feedLive(p(4), false)
        feedLive(idr(5), true)
        assertEquals("nothing after the hold, not even the keyframe", 6, packets.size)
        assertEquals("both frames whole, each with its marker", 2, markers())
    }

    @Test
    fun `a resume with no keyframe made yet sends nothing, and the keyframe asked for is the first thing to go out`() {
        feedLive(config, false)
        feedLive(idr(1), true)
        output.suspend()
        assertEquals(0, output.resume())
        feedLive(p(2), false)
        assertEquals(3, packets.size)
        feedLive(idr(3), true)
        assertEquals(6, packets.size)
        assertEquals("the keyframe is the last of the packets", true, packets.last()[1].toInt() and 0x80 != 0)
    }

    @Test
    fun `the parameter sets that come while held are kept for the keyframe that follows`() {
        // A fresh output: the only SPS and PPS it ever hears come while it is held.
        val sent = mutableListOf<ByteArray>()
        val fresh = RtpOutput { sent += it }.also { it.switchTo(encoder) }
        fresh.suspend()
        fresh.onEncoded(encoder, config, false, 0L)
        fresh.resume()
        fresh.onEncoded(encoder, idr(2), true, 0L)
        assertEquals("the keyframe went out with its parameter sets, not withheld", 0, fresh.idrWithheld)
        assertEquals(3, sent.size)
    }

    @Test
    fun `the frames dropped are counted for each hold, not for all of them together`() {
        feedLive(config, false)
        feedLive(idr(1), true)
        output.suspend()
        feedLive(p(2), false)
        feedLive(p(3), false)
        assertEquals(2, output.resume())
        feedLive(idr(4), true)
        output.suspend()
        feedLive(p(5), false)
        assertEquals(1, output.resume())
    }

    @Test
    fun `a loop built after the session fell with the video held starts with an output that is not held, its gate closed until the keyframe`() {
        feedLive(config, false)
        feedLive(idr(1), true)
        output.suspend()
        feedLive(p(2), false)
        assertEquals("the old output holds", 3, packets.size)

        // The session falls, the loop is built again: a new output, as VideoLoop.start makes it, for a new encoder.
        val sent = mutableListOf<ByteArray>()
        val fresh = Any()
        val reborn = RtpOutput { sent += it }.also { it.switchTo(fresh) }
        reborn.onEncoded(fresh, config, false, 0L)
        reborn.onEncoded(fresh, p(1), false, 0L)
        assertTrue("no P frame before the keyframe: the gate starts closed", sent.isEmpty())
        reborn.onEncoded(fresh, idr(2), true, 0L)
        assertEquals("not held: the keyframe goes out at once, and so does the frame after it", 3, sent.size)
        reborn.onEncoded(fresh, p(3), false, 0L)
        assertEquals(6, sent.size)
        assertEquals("the old output is still the one held", 3, packets.size)
    }

    @Test
    fun `a switch of the encoder does not end the hold, the resume does`() {
        output.suspend()
        val fresh = Any()
        output.switchTo(fresh)
        // The hold is the output's own: a switch of the encoder does not end it (the dash is still quiet), and the resume does.
        output.onEncoded(fresh, idr(1), true, 0L)
        assertTrue("still held across the switch", packets.isEmpty())
        output.resume()
        output.onEncoded(fresh, config, false, 0L)
        output.onEncoded(fresh, idr(2), true, 0L)
        assertEquals(3, packets.size)
    }
}
