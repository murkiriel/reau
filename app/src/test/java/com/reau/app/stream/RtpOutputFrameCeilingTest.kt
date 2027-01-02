package com.reau.app.stream

import com.reau.app.dash.video.FrameCeiling
import com.reau.app.dash.video.RtpContinuity
import com.reau.app.dash.video.RtpNumbers
import java.io.File
import java.util.Random
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The frame over the ceiling on the way out of the encoder ([FrameCeiling] in [RtpOutput]): what is held never goes, in whole or in part, nor anything that refers to it. */
class RtpOutputFrameCeilingTest {
    private var now = 0L
    private val encoder = Any()
    private var heard = encoder
    private val packets = mutableListOf<ByteArray>()
    private val cuts = mutableListOf<Int>()
    private val lines = mutableListOf<String>()
    private val keys = mutableListOf<Int>()
    private var cutSawWanted = false
    private val output: RtpOutput = RtpOutput(
        onKeyframe = { bytes, _ -> keys += bytes },
        clockMs = { now },
        log = { lines += it },
        ceiling = FrameCeiling(),
        onHeld = { from, bytes ->
            assertTrue(from === heard)
            cutSawWanted = takeWanted()
            cuts += bytes
        },
        sendRtp = { packets += it },
    ).also { it.switchTo(encoder) }

    private fun takeWanted() = output.takeSmallerKeyframeWanted()

    private fun bytes(vararg values: Int) = ByteArray(values.size) { values[it].toByte() }

    // SPS of 5 bytes and PPS of 2: with their start codes they add 15 bytes to each keyframe that goes out.
    private val config = bytes(0, 0, 0, 1, 0x67, 0x42, 0xC0, 0x29, 0x11, 0, 0, 0, 1, 0x68, 0x22)

    /** A frame of [size] bytes as the encoder gives it (start code included). */
    private fun frame(nalHeader: Int, size: Int) = bytes(0, 0, 0, 1, nalHeader) + ByteArray(size - 5) { 0x11 }

    private fun idr(size: Int, from: Any = encoder, to: RtpOutput = output) = to.onEncoded(from, frame(0x65, size), true, now)

    private fun p(size: Int = 3_000, from: Any = encoder) = output.onEncoded(from, frame(0x41, size), false, now)

    private fun config(from: Any = encoder) = output.onEncoded(from, config, false, now)

    /** The NAL type of each whole unit sent: its first packet tells it. */
    private fun units(): List<Int> = packets.map { it.copyOfRange(12, it.size) }.mapNotNull {
        val type = it[0].toInt() and 0x1F
        if (type != 28) type else (it[1].toInt() and 0x1F).takeIf { _ -> it[1].toInt() and 0x80 != 0 }
    }

    @Test
    fun `a big keyframe is held whole, the P frames after it too, and the keyframe that fits opens the picture`() {
        config()
        idr(80_000)
        assertEquals("not one byte of it", 0, packets.size)
        assertEquals(listOf(80_015), cuts)
        assertFalse("the bitrate goes down before the keyframe is wanted", cutSawWanted)
        assertTrue(takeWanted())
        now = 100
        p()
        p()
        assertEquals("nothing that refers to it", 0, packets.size)
        now = 300
        idr(40_000)
        p()
        assertEquals("SPS (the bundle), then the P frame", listOf(7, 1), units())
        assertEquals(listOf(40_000), keys)
        assertEquals("first sequence number of the stream, no hole before", 1, packets.map { it.sequence() }.zipWithNext().map { (a, b) -> (b - a) and 0xFFFF }.distinct().single())
        assertEquals(1, lines.count { it.startsWith("frame ceiling: keyframe of 80015 B") })
    }

    private fun ByteArray.sequence() = ((this[2].toInt() and 0xFF) shl 8) or (this[3].toInt() and 0xFF)

    @Test
    fun `the parameter sets count for a keyframe`() {
        config()
        idr(59_986)
        assertEquals("60001 with them", listOf(60_001), cuts)
        idr(59_985)
        assertEquals("60000 with them goes", listOf(59_985), keys)
    }

    @Test
    fun `parameter sets in front of the keyframe itself are counted once`() {
        output.onEncoded(encoder, config + frame(0x65, 59_985), true, now)
        assertEquals(emptyList<Int>(), cuts)
        assertEquals(1, keys.size)
    }

    @Test
    fun `two big ones in a row are dropped, the third goes as it is, and a minute later it holds again`() {
        config()
        idr(3_000)
        packets.clear()
        repeat(2) {
            now += 200
            idr(62_000)
            assertEquals(0, packets.size)
            assertTrue(takeWanted())
        }
        now += 200
        idr(62_000)
        assertEquals(listOf(7), units())
        assertFalse(takeWanted())
        now += 200
        idr(62_000)
        assertEquals("no holding in the rest", listOf(7, 7), units())
        assertEquals(2, cuts.size)
        assertEquals(1, lines.count { "given up" in it })
        now += 60_000
        idr(62_000)
        assertEquals(3, cuts.size)
    }

    @Test
    fun `a second and a half after the first held one, the next keyframe goes whatever its size, never a P frame`() {
        config()
        idr(3_000)
        packets.clear()
        p(60_001)
        now = 1_500
        p()
        p(62_000)
        assertEquals(0, packets.size)
        idr(62_000)
        assertEquals(listOf(7), units())
        p()
        assertEquals(listOf(7, 1), units())
        assertEquals(listOf(60_001), cuts)
    }

    @Test
    fun `a big P frame is held, no P frame goes until the next keyframe, and the next big one within ten seconds goes`() {
        config()
        idr(3_000)
        p()
        packets.clear()
        p(60_001)
        p()
        assertEquals(0, packets.size)
        assertTrue(takeWanted())
        now = 200
        idr(3_000)
        p()
        assertEquals(listOf(7, 1), units())
        now = 10_199
        p(60_001)
        assertEquals(listOf(7, 1, 1), units())
        now = 10_200
        p(60_001)
        assertEquals(listOf(7, 1, 1), units())
        assertEquals(listOf(60_001, 60_001), cuts)
    }

    @Test
    fun `with no keyframe coming it is asked every half second by the poll alone, and the codec's own one brings the picture back`() {
        config()
        idr(3_000)
        packets.clear()
        p(60_001)
        var asks = 0
        // The poll of the video loop, every 250 ms, with not one frame from the codec.
        while (now <= 30_000) {
            if (takeWanted()) asks++
            now += 250
        }
        assertEquals(61, asks)
        repeat(20) { p() }
        assertEquals("nothing goes without a keyframe: there is no other way out", 0, packets.size)
        idr(3_000)
        assertEquals(listOf(7), units())
        assertFalse(takeWanted())
    }

    @Test
    fun `a suspension, a restart and another encoder forget the hold and the rests`() {
        val fresh = Any()
        val events = listOf<Pair<String, () -> Unit>>(
            "suspend" to {
                output.suspend()
                output.resume()
            },
            "suspend alone" to { output.suspend() },
            "resume" to { output.resume() },
            "restart" to { output.holdUntilKeyframe() },
            "another encoder" to {
                heard = fresh
                output.switchTo(fresh)
            },
        )
        for ((name, event) in events) {
            heard = encoder
            output.resume()
            output.switchTo(encoder)
            config()
            // In the middle of a hold: nothing is asked for it any more.
            idr(62_000)
            event()
            assertFalse(name, takeWanted())
            // In the rest after a hold that ended well.
            heard = encoder
            output.resume()
            output.switchTo(encoder)
            config()
            idr(62_000)
            idr(3_000)
            val before = cuts.size
            event()
            output.resume()
            packets.clear()
            idr(62_000, from = heard)
            assertEquals("$name: held again", before + 1, cuts.size)
            assertEquals(name, 0, packets.size)
        }
    }

    /** The sizes of a ride with the map still: held twice, and then they went out one a second, for a minute. */
    @Test
    fun `the still map's keyframes over the second ceiling stop going out, and the small one the codec makes at last brings the picture back`() {
        config()
        idr(48_198)
        packets.clear()
        for ((i, size) in listOf(62_389, 70_755, 70_755, 69_965, 70_875).withIndex()) {
            now = 1_000L + i * 500
            idr(size)
            p(28_368)
        }
        assertEquals("not one byte", 0, packets.size)
        assertEquals(5, cuts.size)
        now = 3_500
        idr(9_024)
        assertEquals(listOf(7), units())
        now = 8_000
        idr(101_332)
        assertEquals(listOf(7), units())
        assertEquals(listOf(48_198, 9_024), keys)
    }

    /** The loop builds the encoder anew in the middle of a stop: the stream is the same one, and the ride log says how long the picture stood. */
    @Test
    fun `an encoder built anew in a stop keeps the numbering, the old one is not heard, and the stop's length is logged once`() {
        config()
        idr(3_000)
        now = 1_000
        idr(70_000)
        idr(70_000)
        assertEquals(2, output.hardHeld)
        val fresh = Any()
        heard = fresh
        output.switchTo(fresh)
        assertEquals(0, output.hardHeld)
        idr(3_000, from = encoder)
        assertEquals("the old one is over", 1, keys.size)
        config(from = fresh)
        p(from = fresh)
        assertEquals("nothing before its keyframe", 1, keys.size)
        now = 1_700
        idr(3_000, from = fresh)
        assertEquals(2, keys.size)
        val numbers = packets.map { it.sequence() }
        assertEquals("no hole and no start over", List(numbers.size - 1) { 1 }, numbers.zipWithNext().map { (a, b) -> (b - a) and 0xFFFF })
        idr(3_000, from = fresh)
        assertEquals(listOf("frame ceiling: the picture was stopped for 700 ms"), lines.filter { "stopped for" in it })
    }

    @Test
    fun `a stop cut short by a suspension is not logged as the ceiling's, nor a stream with nothing held`() {
        config()
        idr(3_000)
        idr(59_000)
        assertFalse(lines.any { "stopped for" in it })
        idr(70_000)
        output.suspend()
        output.resume()
        now = 30_000
        idr(3_000)
        assertFalse(lines.any { "stopped for" in it })
    }

    @Test
    fun `the loop restarts the software encoder from its poll, by name, and opens it first`() {
        val loop = File("src/main/java/com/reau/app/stream/VideoLoop.kt").readText()
        val ask = loop.substringAfter("private fun askForSmallerKeyframe(").substringBefore("\n    }\n")
        assertTrue(ask, "if (restartForBigFrames(out, g, nowMs)) return" in ask)
        val restart = loop.substringAfter("private fun restartForBigFrames(").substringBefore("\n    }\n")
        assertTrue(restart, "FrameCeiling.restartDue(held, running.softwareInUse, nowMs, lastCeilingRestartMs)" in restart)
        assertTrue(restart, "lastCeilingRestartMs = nowMs" in restart)
        assertTrue(restart, "rebuild(g.rebuildAction(), same = running.openedName)" in restart)
        assertTrue("buildEncoder(out, wanted.fps, wanted.bitrateBps, wanted.encoderKeyframeSec, same)" in loop)
        assertTrue("        created.openFirst = openFirst\n" in loop)
        val encoder = File("src/main/java/com/reau/app/dash/video/DashEncoder.kt").readText()
        assertTrue("val pick = encoderNames().let { it.copy(names = EncoderOrder.startingWith(openFirst, it.names)) }" in encoder)
    }

    @Test
    fun `while suspended nothing is held or asked`() {
        config()
        idr(3_000)
        output.suspend()
        idr(62_000)
        p(62_000)
        assertEquals(emptyList<Int>(), cuts)
        assertFalse(takeWanted())
    }

    @Test
    fun `whatever comes, no P frame goes after a dropped frame before a keyframe does`() {
        for (seed in 0 until 500) {
            val random = Random(seed.toLong())
            var clock = 0L
            var broken = false
            val sent = mutableListOf<Int>()
            lateinit var out: RtpOutput
            out = RtpOutput(clockMs = { clock }, ceiling = FrameCeiling(), onHeld = { _, _ -> broken = true }, sendRtp = { packet ->
                val type = packet[12].toInt() and 0x1F
                sent += if (type == 28) packet[13].toInt() and 0x1F else type
            })
            out.switchTo(encoder)
            out.onEncoded(encoder, config, false, 0)
            repeat(200) {
                clock += random.nextInt(2_000)
                val key = random.nextInt(5) == 0
                val size = if (random.nextInt(3) == 0) 61_000 else 500
                sent.clear()
                out.onEncoded(encoder, frame(if (key) 0x65 else 0x41, size), key, clock)
                // A small keyframe goes in one unit with its parameter sets, which is what its first packet names.
                if (5 in sent || 7 in sent) broken = false
                assertFalse("seed $seed", broken && 1 in sent)
            }
        }
    }

    @Test
    fun `with every frame up to 60000 bytes the packets are the same, byte for byte, and nothing is asked`() {
        fun run(ceiling: FrameCeiling?): List<ByteArray> {
            val sent = mutableListOf<ByteArray>()
            var clock = 0L
            val out = RtpOutput(clockMs = { clock }, ceiling = ceiling, rtp = RtpContinuity.Start(RtpNumbers(Random(7L)), false), sendRtp = { sent += it })
            out.switchTo(encoder)
            out.onEncoded(encoder, config, false, 0)
            out.onEncoded(encoder, frame(0x65, 59_985), true, 0)
            for (i in 1..8) {
                clock += 250
                out.onEncoded(encoder, frame(0x41, if (i == 4) 60_000 else 3_000), false, clock)
            }
            out.onEncoded(encoder, frame(0x65, 9_000), true, clock)
            assertFalse(out.takeSmallerKeyframeWanted())
            assertFalse(out.takeKeyframeWanted())
            return sent
        }
        val with = run(FrameCeiling())
        val without = run(null)
        assertEquals(without.size, with.size)
        without.zip(with).forEach { (a, b) -> assertArrayEquals(a, b) }
    }

    @Test
    fun `the loop hands the ceiling to the output, lowers the bitrate of the encoder that made the frame and asks without the wait`() {
        val loop = File("src/main/java/com/reau/app/stream/VideoLoop.kt").readText()
        assertTrue("            ceiling = FrameCeiling(),\n" in loop)
        assertTrue("onHeld = { from, bytes -> (from as? DashEncoder)?.frameHeld(bytes, FrameCeiling.LIMIT_BYTES) }," in loop)
        assertTrue("        askForSmallerKeyframe(out, g, nowMs)\n" in loop)
        val ask = loop.substringAfter("private fun askForSmallerKeyframe(").substringBefore("\n    }\n")
        assertTrue(ask, "if (!out.takeSmallerKeyframeWanted()) return" in ask)
        val gradualOff = ask.indexOf("if (running.gradualOn) running.beginTransition(TransitionKind.RECONNECTION, ramp = false)")
        assertTrue("a gradual refresh is turned off first: a whole keyframe", gradualOff in 0 until ask.indexOf("running.requestSyncFrame()"))
    }

    @Test
    fun `the encoder does not tell a held frame to the regulators of what went out`() {
        val encoderSource = File("src/main/java/com/reau/app/dash/video/DashEncoder.kt").readText()
        val emit = encoderSource.substringAfter("private fun emitOutput(").substringBefore("fun requestBitrate")
        assertTrue(emit, "held = false\n                onFrame(data, isKeyFrame(info.flags), lastPtsMs)\n                tellRegulators(isFrame, info, data)" in emit)
        assertTrue(emit, "if (held) return\n        if (regulates(" in emit)
        val held = encoderSource.substringAfter("fun frameHeld(").substringBefore("\n    }\n")
        assertTrue(held, "held = true" in held && "keyframeCap.onOversizeFrame(bytes, limit, held = true)" in held && "applyBitrate()" in held)
    }
}
