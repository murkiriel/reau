package com.reau.app.stream

import com.reau.app.dash.SendPacer
import com.reau.app.dash.video.BigFrames
import java.util.concurrent.atomic.AtomicLong
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The big frames' containment (R01, 11/12/2026), the way out: a frame over the ceiling (a P frame as much as a keyframe) leaves with its packets further apart, the extra gap going into the pacer's own slot
 * (the review of 11/12/2026: a wait before the pacer's is eaten by it, and the real gap stayed at 2 ms); every other frame, and every frame with the switch off, leaves exactly as it did. Nothing is dropped,
 * changed or reordered: the same bytes in the same order, a little later. The gaps below are the REAL ones, measured on a real [SendPacer] with a clock of the test's own.
 */
class RtpOutputBigFramesTest {
    private val ms = 1_000_000L
    private val encoder = Any()
    private val config = bytes(0, 0, 0, 1, 0x67, 0x42, 0xC0, 0x29, 0x11, 0, 0, 0, 1, 0x68, 0x22)
    private val idr = bytes(0, 0, 0, 1, 0x65, 0x33, 0x34)
    private val packets = mutableListOf<ByteArray>()
    private val extras = mutableListOf<Long>()
    private val departures = mutableListOf<Long>()
    private val lines = mutableListOf<String>()
    private var nowMs = 10_000L
    private val clock = AtomicLong(0L)

    /** The real pacer, with the fake clock: its wait moves the clock to the packet's slot, as a real wait does. */
    private val pacer = SendPacer(nanoTime = { clock.get() }, waitUntil = { clock.set(maxOf(clock.get(), it)) })

    private fun send(packet: ByteArray, extra: Long) {
        pacer.pace(extra)
        packets += packet
        extras += extra
        departures += clock.get()
    }

    private fun output(space: Boolean) = RtpOutput(
        sendSpaced = if (space) { packet, extra -> send(packet, extra) } else null,
        log = { lines += it }, clockMs = { nowMs }, nanoTime = { clock.get() },
    ) { send(it, 0L) }.also { it.switchTo(encoder) }

    private fun bytes(vararg values: Int) = ByteArray(values.size) { values[it].toByte() }
    private fun frame(header: Int, size: Int) = bytes(0, 0, 0, 1, header) + ByteArray(size - 5) { (it * 7).toByte() }

    private fun opened(out: RtpOutput) {
        out.onEncoded(encoder, config, isKey = false, ptsMs = 0)
        out.onEncoded(encoder, idr, isKey = true, ptsMs = 0)
        packets.clear(); extras.clear(); departures.clear(); lines.clear()
        clock.addAndGet(1_000 * ms)
    }

    private fun gaps() = departures.zipWithNext { a, b -> b - a }

    @Test
    fun `a big P frame leaves 4 ms apart for real, the first packet at once, and goes out whole and in order`() {
        val out = output(space = true)
        opened(out)
        val big = frame(0x41, 40_000)
        out.onEncoded(encoder, big, isKey = false, ptsMs = 100)
        val n = packets.size
        assertTrue("about the packets the size says: $n", n in (BigFrames.packetsOf(40_000) - 2)..BigFrames.packetsOf(40_000))
        assertEquals("the first packet asks nothing, every other one asks the frame's extra", 0L, extras.first())
        assertEquals(List(n - 1) { BigFrames.extraGapNs(big.size) }, extras.drop(1))
        assertEquals("the real gaps, from the pacer's slots: 2 ms and the 2 ms asked", List(n - 1) { 4 * ms }, gaps())
    }

    @Test
    fun `a frame of 55 kB takes 130 ms at the most, the pacer's gaps and the extra together`() {
        val out = output(space = true)
        opened(out)
        out.onEncoded(encoder, frame(0x41, 55_000), isKey = false, ptsMs = 100)
        val took = departures.last() - departures.first()
        assertTrue("took $took ns", took in 125 * ms..130 * ms)
        assertTrue("every real gap is over the pacer's 2 ms and under 4: ${gaps().toSet()}", gaps().all { it in (2 * ms + 1)..(4 * ms) })
        assertTrue("the line of the ride log says what really took place: ${lines.single()}", "sent in 12" in lines.single() || "sent in 129" in lines.single())
    }

    @Test
    fun `a normal frame leaves 2 ms apart and a big keyframe 4 ms, in the same stream`() {
        val out = output(space = true)
        opened(out)
        out.onEncoded(encoder, frame(0x41, 9_000), isKey = false, ptsMs = 100)
        assertTrue(packets.size >= 6)
        assertEquals("a normal frame is paced as always", List(packets.size - 1) { 2 * ms }, gaps())
        assertTrue(extras.all { it == 0L })
        packets.clear(); extras.clear(); departures.clear()
        clock.addAndGet(1_000 * ms)
        out.onEncoded(encoder, frame(0x65, 33_000), isKey = true, ptsMs = 200)
        assertEquals(List(packets.size - 1) { 4 * ms }, gaps())
    }

    @Test
    fun `the packets are the same with the spacing on and off, byte for byte but for the numbers the packetizer draws for itself`() {
        fun payloads(space: Boolean): List<List<Byte>> {
            val out = output(space)
            opened(out)
            for (i in 0 until 3) out.onEncoded(encoder, frame(0x41, 33_000 + i * 11_000), isKey = false, ptsMs = 100L + i)
            return packets.map { it.drop(12) }
        }
        val on = payloads(space = true)
        val off = payloads(space = false)
        assertEquals(off, on)
        assertTrue(on.size > 60)
    }

    @Test
    fun `a frame of the ceiling or under, and the parameter sets, ask for nothing`() {
        val out = output(space = true)
        opened(out)
        out.onEncoded(encoder, frame(0x41, BigFrames.CEILING_BYTES), isKey = false, ptsMs = 100)
        out.onEncoded(encoder, frame(0x41, 5_000), isKey = false, ptsMs = 200)
        out.onEncoded(encoder, config, isKey = false, ptsMs = 300)
        out.onEncoded(encoder, idr, isKey = true, ptsMs = 300)
        assertTrue(packets.size > 4)
        assertTrue(extras.all { it == 0L })
        assertEquals(emptyList<String>(), lines)
        assertNull(out.bigFramesLine())
    }

    @Test
    fun `a P frame of 17 kB is spaced and one of 16000 B is not`() {
        val out = output(space = true)
        opened(out)
        out.onEncoded(encoder, frame(0x41, 16_000), isKey = false, ptsMs = 100)
        assertEquals(List(packets.size - 1) { 2 * ms }, gaps())
        packets.clear(); extras.clear(); departures.clear()
        clock.addAndGet(1_000 * ms)
        out.onEncoded(encoder, frame(0x41, 17_000), isKey = false, ptsMs = 200)
        assertEquals(List(packets.size - 1) { 4 * ms }, gaps())
    }

    @Test
    fun `with no spaced path a big frame goes out as it always did, 2 ms apart, with no extra and no line`() {
        val out = output(space = false)
        opened(out)
        out.onEncoded(encoder, frame(0x41, 55_000), isKey = false, ptsMs = 100)
        assertTrue(packets.size >= 30)
        assertTrue(extras.all { it == 0L })
        assertEquals(List(packets.size - 1) { 2 * ms }, gaps())
        assertEquals(emptyList<String>(), lines)
        assertNull(out.bigFramesLine())
    }

    @Test
    fun `by default the output is the one of always`() {
        val plain = RtpOutput { send(it, 0L) }.also { it.switchTo(encoder) }
        plain.onEncoded(encoder, config, isKey = false, ptsMs = 0)
        plain.onEncoded(encoder, idr, isKey = true, ptsMs = 0)
        plain.onEncoded(encoder, frame(0x41, 55_000), isKey = false, ptsMs = 100)
        assertTrue(extras.all { it == 0L })
    }

    @Test
    fun `a big frame is told to the ride log with its size and its real time, once a second at the most, and counted for the closing line`() {
        val out = output(space = true)
        opened(out)
        out.onEncoded(encoder, frame(0x41, 33_000), isKey = false, ptsMs = 100)
        assertEquals(1, lines.size)
        assertTrue(lines.single(), lines.single().startsWith("big frame contained: P frame of 33000 B over the 16000 B ceiling"))
        assertTrue(lines.single(), Regex("""asked 2000 us further apart than the pacer's 2000 us, sent in (8|9)\d ms \(longest gap 4000 us\)""").containsMatchIn(lines.single()))
        nowMs += 300
        out.onEncoded(encoder, frame(0x41, 55_000), isKey = false, ptsMs = 200)
        nowMs += 300
        out.onEncoded(encoder, frame(0x41, 33_000), isKey = false, ptsMs = 300)
        assertEquals("the other two came inside the second", 1, lines.size)
        nowMs += 1_000
        out.onEncoded(encoder, frame(0x65, 40_000), isKey = true, ptsMs = 400)
        assertEquals(2, lines.size)
        assertTrue(lines[1], "keyframe of 40000 B" in lines[1] && lines[1].endsWith("(and 2 more since the last of these lines)"))
        assertEquals("big frames contained: 4 frames over the 16000 B ceiling went with their packets spaced, the largest 55000 B", out.bigFramesLine())
    }

    @Test
    fun `a frame the gate holds back and a held output ask for nothing`() {
        val out = output(space = true)
        out.onEncoded(encoder, frame(0x41, 55_000), isKey = false, ptsMs = 0) // before any keyframe: held by the gate
        assertEquals(0, packets.size)
        opened(out)
        out.suspend()
        out.onEncoded(encoder, frame(0x41, 55_000), isKey = false, ptsMs = 100) // the dash is quiet: whole frames dropped
        assertEquals(0, packets.size)
        assertFalse(out.bigFramesLine() != null)
    }

    @Test
    fun `the extra of a frame does not spill into the next one`() {
        val out = output(space = true)
        opened(out)
        out.onEncoded(encoder, frame(0x41, 55_000), isKey = false, ptsMs = 100)
        extras.clear()
        out.onEncoded(encoder, frame(0x41, 3_000), isKey = false, ptsMs = 200)
        assertTrue(extras.all { it == 0L })
    }
}
