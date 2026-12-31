package com.reau.app.stream

import com.reau.app.dash.DashTrial
import com.reau.app.dash.DashTrials
import com.reau.app.dash.NoTimeTrial
import com.reau.app.dash.video.RtpContinuity
import com.reau.app.dash.video.RtpNumbers
import com.reau.app.dash.video.RtpPacketizer
import java.io.File
import java.util.Random
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** [DashTrial.VIDEO_NUMBERS]: a stream on the same link goes on with the numbers of the one before; off, every stream is numbered as always. */
class VideoNumbersTrialTest {
    @After
    fun off() = DashTrials.apply(emptySet(), NoTimeTrial.AS_NOW, debugBuild = true)

    private class Fixed(private val seq: Int, private val rest: Int) : Random() {
        override fun nextInt(bound: Int) = seq

        override fun nextInt() = rest
    }

    private val config = byteArrayOf(0, 0, 0, 1, 0x67, 0x42, 0x00, 0x29, 0x11, 0, 0, 0, 1, 0x68, 0x22)
    private val idr = byteArrayOf(0, 0, 0, 1, 0x65, 0x33, 0x34)
    private val pFrame = byteArrayOf(0, 0, 0, 1, 0x41, 7)

    private fun stream(rtp: RtpContinuity.Start, ptsMs: List<Long>): List<ByteArray> {
        val sent = mutableListOf<ByteArray>()
        val encoder = Any()
        val output = RtpOutput(rtp = rtp) { sent += it }.also { it.switchTo(encoder) }
        output.onEncoded(encoder, config, isKey = false, ptsMs = ptsMs.first())
        ptsMs.forEachIndexed { i, ms -> output.onEncoded(encoder, if (i == 0) idr else pFrame, isKey = i == 0, ptsMs = ms) }
        return sent
    }

    private fun seq(p: ByteArray) = ((p[2].toInt() and 0xFF) shl 8) or (p[3].toInt() and 0xFF)

    private fun ts(p: ByteArray) = (4..7).fold(0L) { acc, i -> (acc shl 8) or (p[i].toLong() and 0xFF) }

    private fun ssrc(p: ByteArray) = (8..11).fold(0L) { acc, i -> (acc shl 8) or (p[i].toLong() and 0xFF) }

    private fun seeded() = RtpContinuity { RtpNumbers(Random(SEED)) }

    @Test
    fun `off, every byte of a stream is what the numbers of a new stream give, and the next stream starts again`() {
        // The three draws of always, in their order: sequence, source id, time base.
        val r = Random(SEED)
        val firstSeq = r.nextInt(0xFFFF)
        val id = r.nextInt()
        val base = r.nextInt().toLong() and 0xFFFFFFFFL
        val continuity = seeded()
        repeat(2) { run ->
            // The second stream's times are earlier than the first's: with the trial off they are written as they come.
            val pts = if (run == 0) listOf(5_000L, 5_166L, 5_332L) else listOf(100L, 266L, 432L)
            val sent = stream(continuity.start(link = 1, carryOn = false), pts)
            assertEquals(3, sent.size)
            sent.forEachIndexed { i, packet ->
                val t = (base + pts[i] * 90L) and 0xFFFFFFFFL
                val s = firstSeq + i
                val header = byteArrayOf(
                    0x80.toByte(), 0xE0.toByte(), (s shr 8).toByte(), s.toByte(),
                    (t shr 24).toByte(), (t shr 16).toByte(), (t shr 8).toByte(), t.toByte(),
                    (id shr 24).toByte(), (id shr 16).toByte(), (id shr 8).toByte(), id.toByte(),
                )
                assertArrayEquals(header, packet.copyOfRange(0, 12))
            }
        }
    }

    @Test
    fun `on, the next stream of the same link goes on with sequence, source id and time`() {
        val continuity = RtpContinuity()
        val first = stream(continuity.start(1, carryOn = true), listOf(5_000, 5_166))
        val start = continuity.start(1, carryOn = true)
        assertTrue(start.continued)
        val next = stream(start, listOf(9_000, 9_166))
        val all = first + next
        all.zipWithNext { a, b ->
            assertEquals((seq(a) + 1) and 0xFFFF, seq(b))
            assertEquals(ssrc(a), ssrc(b))
        }
        assertEquals("the clock went on: 9 000 ms after 5 166 ms", (9_000 - 5_166) * 90L, (ts(next[0]) - ts(first[1])) and 0xFFFFFFFFL)
    }

    @Test
    fun `the sequence goes round after 65535 and goes on in the next stream`() {
        val continuity = RtpContinuity { RtpNumbers(Fixed(seq = 0xFFFE, rest = 7)) }
        val sent = stream(continuity.start(1, carryOn = true), listOf(0, 166, 332)) + stream(continuity.start(1, carryOn = true), listOf(500, 666))
        assertEquals(listOf(0xFFFE, 0xFFFF, 0, 1, 2), sent.map { seq(it) })
    }

    @Test
    fun `a continued stream never goes back in time, even if the clock of its frames does`() {
        // A time base at the top of the 32 bits, so the times also go round.
        val numbers = RtpNumbers(Fixed(seq = 0, rest = -1))
        val stamps = mutableListOf<Long>()
        RtpPacketizer(numbers) { stamps += ts(it) }.packetize(byteArrayOf(0x41), endOfAU = true, wallClockMs = 60_000)
        val next = RtpPacketizer(numbers, continued = true) { stamps += ts(it) }
        for (ms in listOf(10L, 176L, 342L)) next.packetize(byteArrayOf(0x41), endOfAU = true, wallClockMs = ms)
        val steps = stamps.zipWithNext { a, b -> (b - a) and 0xFFFFFFFFL }
        assertEquals("one ms after the last, then the frames' own spacing", listOf(90L, 166 * 90L, 166 * 90L), steps)
        // The same earlier time as the one before is also moved on: a new picture never carries the time of the last.
        val same = RtpPacketizer(numbers, continued = true) { stamps += ts(it) }
        same.packetize(byteArrayOf(0x41), endOfAU = true, wallClockMs = 60_333)
        assertEquals(90L, (stamps.last() - stamps[stamps.size - 2]) and 0xFFFFFFFFL)
    }

    @Test
    fun `a new link and a stream not asked to carry on take new numbers, and either can be carried on from`() {
        val continuity = RtpContinuity()
        val one = continuity.start(1, carryOn = true)
        assertFalse(one.continued)
        val otherLink = continuity.start(2, carryOn = true)
        assertFalse(otherLink.continued)
        assertNotSame(one.numbers, otherLink.numbers)
        val notAsked = continuity.start(2, carryOn = false)
        assertFalse(notAsked.continued)
        assertNotSame(otherLink.numbers, notAsked.numbers)
        // Turned on while that stream runs: the next one goes on from it.
        val turnedOn = continuity.start(2, carryOn = true)
        assertTrue(turnedOn.continued)
        assertSame(notAsked.numbers, turnedOn.numbers)
    }

    @Test
    fun `a stream reads the switch when it starts, and its line says what is being tried`() {
        assertFalse(VideoTrials.now().videoNumbers)
        DashTrials.apply(setOf(DashTrial.VIDEO_NUMBERS), NoTimeTrial.AS_NOW, debugBuild = true)
        assertTrue(VideoTrials.now().videoNumbers)
        val rtp = RtpContinuity.Start(RtpNumbers(Fixed(seq = 41, rest = 0)), continued = true)
        assertEquals("video trials: video_numbers=on picture_sooner=off second_keyframe=off closing_picture=off; rtp numbers continued, first sequence 41", VideoTrials(videoNumbers = true).startLine(rtp))
    }

    @Test
    fun `the loop asks for the numbers when it starts, and the service gives those of the loop's own link`() {
        val main = File("src/main/java/com/reau/app")
        val loop = main.resolve("stream/VideoLoop.kt").readText()
        assertTrue("trials = VideoTrials.now()" in loop)
        assertTrue("dash.rtpStart(trials.videoNumbers)" in loop)
        assertTrue("rtp = rtp," in loop)
        assertTrue("override fun rtpStart(carryOn: Boolean) = rtpContinuity.start(built, carryOn)" in main.resolve("service/LiveSides.kt").readText())
    }

    private companion object {
        const val SEED = 20261225L
    }
}
