package com.reau.app.stream

import com.reau.app.dash.PictureCloser
import com.reau.app.dash.video.RtpContinuity
import com.reau.app.dash.video.RtpNumbers
import com.reau.app.settings.REauSettings
import com.reau.app.settings.VideoPace
import java.io.File
import java.util.Random
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The small packet after each picture, on the output: without it, the packets and the calls to the socket are those of always. */
class PictureCloserPacketTest {
    private val config = byteArrayOf(0, 0, 0, 1, 0x67, 0x42, 0x00, 0x29, 0x11, 0, 0, 0, 1, 0x68, 0x22)
    private val idr = byteArrayOf(0, 0, 0, 1, 0x65) + ByteArray(3_000) { 0x33 }
    private val pFrame = byteArrayOf(0, 0, 0, 1, 0x41, 7)
    private val twoSlices = byteArrayOf(0, 0, 0, 1, 0x41, 1, 0, 0, 0, 1, 0x41, 2)

    private class Sent(val packet: ByteArray, val spaced: Boolean)

    private class Run(val sent: List<Sent>, val keyframes: List<Pair<Int, Int>>, val closed: Int)

    /** A keyframe over the big-frame ceiling, a frame, a frame of two slices and a parameter-sets buffer, with the same numbers in every run. */
    private fun run(close: Boolean): Run {
        val sent = mutableListOf<Sent>()
        val keys = mutableListOf<Pair<Int, Int>>()
        val encoder = Any()
        val output = RtpOutput(
            onKeyframe = { bytes, packets -> keys += bytes to packets },
            nanoTime = { 0L },
            rtp = RtpContinuity.Start(RtpNumbers(Random(SEED)), continued = false),
            closePictures = { close },
            sendSpaced = { packet, _ -> sent += Sent(packet, spaced = true) },
        ) { sent += Sent(it, spaced = false) }.also { it.switchTo(encoder) }
        val bigIdr = byteArrayOf(0, 0, 0, 1, 0x65) + ByteArray(40_000) { 0x33 }
        output.onEncoded(encoder, pFrame, isKey = false, ptsMs = 0) // held back: no keyframe yet
        output.onEncoded(encoder, config, isKey = false, ptsMs = 0)
        output.onEncoded(encoder, bigIdr, isKey = true, ptsMs = 166)
        output.onEncoded(encoder, pFrame, isKey = false, ptsMs = 167)
        output.onEncoded(encoder, twoSlices, isKey = false, ptsMs = 332)
        output.onEncoded(encoder, config, isKey = false, ptsMs = 332)
        output.onEncoded(encoder, idr, isKey = true, ptsMs = 498)
        return Run(sent, keys, output.picturesClosed)
    }

    private fun seq(p: ByteArray) = ((p[2].toInt() and 0xFF) shl 8) or (p[3].toInt() and 0xFF)

    private fun ts(p: ByteArray) = (4..7).fold(0L) { acc, i -> (acc shl 8) or (p[i].toLong() and 0xFF) }

    private fun isCloser(p: ByteArray) = p.size == 14 && p[12].toInt() == 0x09

    @Test
    fun `off, nothing is added to what goes to the socket`() {
        val off = run(close = false)
        assertFalse(off.sent.any { isCloser(it.packet) })
        assertEquals(0, off.closed)
    }

    @Test
    fun `on, one small packet follows each picture and the picture's own packets are the same`() {
        val off = run(close = false)
        val on = run(close = true)
        val closers = on.sent.filter { isCloser(it.packet) }
        assertEquals("four pictures: the two slices are one", 4, closers.size)
        assertEquals(4, on.closed)
        assertEquals("the keyframes' packet counts do not count it", off.keyframes, on.keyframes)
        val pictures = on.sent.filterNot { isCloser(it.packet) }
        assertEquals(off.sent.size, pictures.size)
        var before = 0
        var i = 0
        for (s in on.sent) {
            if (isCloser(s.packet)) {
                before++
                continue
            }
            val was = off.sent[i++]
            assertEquals("the same way to the socket, spaced or not", was.spaced, s.spaced)
            assertEquals("only the number moved, by the small packets before it", (seq(was.packet) + before) and 0xFFFF, seq(s.packet))
            assertArrayEquals(was.packet.copyOfRange(0, 2), s.packet.copyOfRange(0, 2))
            assertArrayEquals(was.packet.copyOfRange(4, was.packet.size), s.packet.copyOfRange(4, s.packet.size))
        }
    }

    @Test
    fun `the small packet takes the next number, the marker and a time of its own, before the next picture's`() {
        val on = run(close = true).sent
        on.zipWithNext { a, b -> assertEquals((seq(a.packet) + 1) and 0xFFFF, seq(b.packet)) }
        on.indices.filter { isCloser(on[it].packet) }.forEach { i ->
            val closer = on[i].packet
            val last = on[i - 1].packet
            assertFalse(on[i].spaced)
            assertEquals(0x80 or 96, closer[1].toInt() and 0xFF)
            assertArrayEquals(byteArrayOf(0x09, 0xF0.toByte()), closer.copyOfRange(12, closer.size))
            assertArrayEquals(last.copyOfRange(8, 12), closer.copyOfRange(8, 12))
            assertEquals("one tick after its picture", 1L, (ts(closer) - ts(last)) and 0xFFFFFFFFL)
            on.getOrNull(i + 1)?.let { assertTrue("the next picture is later still", ((ts(it.packet) - ts(closer)) and 0xFFFFFFFFL) in 1..0x7FFFFFFF) }
        }
    }

    @Test
    fun `asked at each picture, so a change of the pace in force counts from the next one`() {
        val closer = PictureCloser(log = {})
        var pace = VideoPace.ORIGINAL
        var fps = 4
        var packets = 0
        val encoder = Any()
        val output = RtpOutput(closePictures = { closer.wantsPacket(pace, fps) }) { packets++ }.also { it.switchTo(encoder) }
        output.onEncoded(encoder, config, isKey = false, ptsMs = 0)
        output.onEncoded(encoder, idr, isKey = true, ptsMs = 1)
        fun picture(ms: Long): Int {
            val before = output.picturesClosed
            output.onEncoded(encoder, pFrame, isKey = false, ptsMs = ms)
            return output.picturesClosed - before
        }
        assertEquals(1, picture(250))
        fps = 6
        assertEquals("a light screen or the test card", 0, picture(500))
        fps = 4
        assertEquals(1, picture(750))
        pace = VideoPace.REAU
        assertEquals(0, picture(1_000))
        pace = VideoPace.ORIGINAL
        fps = 2
        assertEquals(1, picture(1_500))
    }

    @Test
    fun `the loop takes the rider's pace with each stream and asks with the pace the governor has in force`() {
        for (pace in VideoPace.entries) assertEquals(pace, VideoLoop.Settings().withRider(REauSettings(videoPace = pace)).videoPace)
        assertEquals("a loop built with no rider's settings adds nothing", VideoPace.REAU, VideoLoop.Settings().videoPace)
        val loop = File("src/main/java/com/reau/app/stream/VideoLoop.kt").readText()
        assertTrue("closePictures = { closer.wantsPacket(settings.videoPace, g.fps) }," in loop)
        assertTrue("log(\"picture closer: \${CloserState.of(settings.videoPace, g.fps, closer.switchedOff).words}\")" in loop)
        assertTrue("private val closer: PictureCloser = PictureCloser.shared," in loop)
    }

    private companion object {
        const val SEED = 85L
    }
}
