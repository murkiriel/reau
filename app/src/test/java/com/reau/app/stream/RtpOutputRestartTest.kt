package com.reau.app.stream

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Every way the video to the dash begins or begins again, by behaviour, with hand-made encoder buffers: the first connection, a link made again, the dash back from a
 * silence, the stream changed for another pace or the navigation, an encoder rebuilt. The dash that restarts drops the video until it is given the parameter sets, so
 * whatever the way, the first thing to go out is the parameter sets and a keyframe in one unit, and no frame that depends on an earlier one goes out before it.
 * (A keyframe with no parameter sets before it, or a P frame first, leaves the dash on a frozen picture, measured in the dash's behaviour.)
 */
class RtpOutputRestartTest {
    private val packets = mutableListOf<ByteArray>()
    private val first = Any()

    private fun bytes(vararg values: Int) = ByteArray(values.size) { values[it].toByte() }

    private val config = bytes(0, 0, 0, 1, 0x67, 0x42, 0xC0, 0x29, 0x11, 0, 0, 0, 1, 0x68, 0x22)
    private val otherConfig = bytes(0, 0, 0, 1, 0x67, 0x42, 0xC0, 0x29, 0x99, 0, 0, 0, 1, 0x68, 0x77)
    private val idr = bytes(0, 0, 0, 1, 0x65, 0x33, 0x34)
    private fun p(id: Int) = bytes(0, 0, 0, 1, 0x41, id)

    private fun newOutput() = RtpOutput { packets += it }.also { it.switchTo(first) }

    /** The payload of each packet that went out, without the 12 bytes of the RTP header. */
    private fun payloads() = packets.map { pkt -> pkt.drop(12).map { it.toInt() and 0xFF } }

    /** A stream that is going: parameter sets, a keyframe and a frame after it went out. */
    private fun running(): RtpOutput = newOutput().also {
        it.onEncoded(first, config, false, 0L)
        it.onEncoded(first, idr, true, 0L)
        it.onEncoded(first, p(1), false, 62L)
        packets.clear()
    }

    /** What the dash must see after a restart, whatever the way: frames and bare parameter sets do not go out, and the keyframe goes with its parameter sets, first. */
    private fun assertOpensWithTheParameterSetsAndAKeyframe(output: RtpOutput, encoder: Any, params: ByteArray = config, sps: List<Int> = listOf(0x67, 0x42, 0x00, 0x29, 0x11)) {
        output.onEncoded(encoder, p(2), false, 124L)
        output.onEncoded(encoder, p(3), false, 186L)
        assertEquals("a P frame is no way to begin", 0, packets.size)
        output.onEncoded(encoder, params, false, 186L)
        assertEquals("parameter sets alone are kept, not sent", 0, packets.size)
        output.onEncoded(encoder, idr, true, 248L)
        assertEquals("the keyframe, in one unit", 1, packets.size)
        val unit = payloads().single()
        assertEquals("the SPS first", sps, unit.take(sps.size))
        assertTrue("then the PPS, then the keyframe", unit.indexOf(0x68) in sps.size until unit.indexOf(0x65))
        assertEquals("the keyframe is the end of the unit", 0x65, unit[unit.size - 3])
        output.onEncoded(encoder, p(4), false, 310L)
        assertEquals("what follows the keyframe goes", 2, packets.size)
        assertEquals(0x41, payloads()[1][0])
    }

    @Test
    fun `the first connection opens with the parameter sets and a keyframe, whatever the encoder hands over before`() {
        val output = newOutput()
        assertOpensWithTheParameterSetsAndAKeyframe(output, first)
    }

    @Test
    fun `a link made again, the stream held until a keyframe, opens the same way`() {
        val output = running()
        output.holdUntilKeyframe()
        assertOpensWithTheParameterSetsAndAKeyframe(output, first)
    }

    @Test
    fun `the dash back from a silence opens with a keyframe, the frames the encoder made meanwhile never go out, not even its own keyframe`() {
        val output = running()
        output.suspend()
        output.onEncoded(first, p(5), false, 100L)
        output.onEncoded(first, idr, true, 150L)
        assertEquals("nothing while the dash is quiet", 0, packets.size)
        output.resume()
        assertOpensWithTheParameterSetsAndAKeyframe(output, first)
    }

    @Test
    fun `a stream changed for another pace or for the navigation is a new output, which knows no parameter sets of the old one`() {
        running()
        packets.clear()
        val fresh = newOutput()
        // An IDR first, before any parameter sets (the encoder's config buffer was late or never came): withheld, and the frames after it wait.
        fresh.onEncoded(first, idr, true, 0L)
        fresh.onEncoded(first, p(1), false, 62L)
        assertEquals("no keyframe without parameter sets, and no frame after it", 0, packets.size)
        assertEquals(1, fresh.idrWithheld)
        assertTrue("a new keyframe is asked for", fresh.takeKeyframeWanted())
        assertOpensWithTheParameterSetsAndAKeyframe(fresh, first)
    }

    @Test
    fun `an encoder rebuilt hands over its own parameter sets, and the dash is shown them with its first keyframe, not the old encoder's`() {
        val output = running()
        val rebuilt = Any()
        output.switchTo(rebuilt)
        output.onEncoded(first, p(9), false, 100L)
        output.onEncoded(first, idr, true, 100L)
        assertEquals("what the old encoder still hands over is not heard", 0, packets.size)
        assertOpensWithTheParameterSetsAndAKeyframe(output, rebuilt, params = otherConfig, sps = listOf(0x67, 0x42, 0x00, 0x29, 0x99))
    }

    @Test
    fun `a buffer flagged as a keyframe that holds no keyframe opens nothing`() {
        val output = newOutput()
        // Some encoders flag their parameter sets buffer as a keyframe too: it is kept, it does not open the gate.
        output.onEncoded(first, config, true, 0L)
        output.onEncoded(first, p(1), false, 62L)
        assertEquals(0, packets.size)
        // A flagged slice that is not an IDR (a recovery point) is no way to begin either: the dash is given an IDR with its parameter sets.
        output.onEncoded(first, p(2), true, 124L)
        output.onEncoded(first, p(3), false, 186L)
        assertEquals(0, packets.size)
        assertEquals("the flagged buffers are not counted as keyframes", 0, output.takeCounts().keyframes)
        assertFalse(output.takeKeyframeWanted())
        output.onEncoded(first, idr, true, 248L)
        assertEquals(1, packets.size)
        assertEquals(1, output.takeCounts().keyframes)
    }
}
