package com.reau.app.stream

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * The hole of 14/12/2026: the encoder's output thread sat 13 s inside [RtpOutput.onEncoded] (a send that did not return) and the video loop's poll, which asked for [RtpOutput.takeCounts] behind the same
 * monitor, stopped with it, so even the measurement stood still. The counts now live under a lock of their own that no send ever holds: the poll goes on while a frame is stuck, and what it reads is what really went out.
 */
class RtpOutputPollNeverWaitsTest {
    private val encoder = Any()
    private val config = bytes(0, 0, 0, 1, 0x67, 0x42, 0xC0, 0x29, 0x11, 0, 0, 0, 1, 0x68, 0x22)
    private val idr = bytes(0, 0, 0, 1, 0x65, 0x33, 0x34)
    private fun pFrame(marker: Int) = bytes(0, 0, 0, 1, 0x41, marker)

    @Test
    fun `the counts are read while a frame is stuck in its send, and the stuck frame is counted when it goes out`() {
        val inSend = CountDownLatch(1)
        val release = CountDownLatch(1)
        var stick = false
        val output = RtpOutput {
            if (stick) {
                inSend.countDown()
                release.await(10, TimeUnit.SECONDS)
            }
        }.also { it.switchTo(encoder) }
        output.onEncoded(encoder, config, isKey = false, ptsMs = 0)
        output.onEncoded(encoder, idr, isKey = true, ptsMs = 0)
        output.onEncoded(encoder, pFrame(1), isKey = false, ptsMs = 62)
        stick = true
        val sender = thread { output.onEncoded(encoder, pFrame(2), isKey = false, ptsMs = 124) }
        assertTrue("the send began", inSend.await(5, TimeUnit.SECONDS))

        var counts: RtpOutput.Counts? = null
        val poll = thread { counts = output.takeCounts() }
        poll.join(2_000)
        val answered = !poll.isAlive
        release.countDown()
        sender.join(5_000)
        poll.join(5_000)

        assertTrue("the poll's read waited for the stuck send", answered)
        assertEquals("the two frames that went out before the stuck one", RtpOutput.Counts(2, 13, 1, 7, 1), counts)
        assertEquals("the stuck one, once it went out", 1, output.takeCounts().frames)
        assertFalse(sender.isAlive)
    }

    @Test
    fun `everything the poll and the stop read of the output is read while a frame is stuck in its send`() {
        val inSend = CountDownLatch(1)
        val release = CountDownLatch(1)
        var stick = false
        val output = RtpOutput {
            if (stick) {
                inSend.countDown()
                release.await(10, TimeUnit.SECONDS)
            }
        }.also { it.switchTo(encoder) }
        // A keyframe withheld for lack of SPS/PPS: the poll must be told, and the counts of the stop must be readable.
        output.onEncoded(encoder, bytes(0, 0, 0, 1, 0x65, 0x33), isKey = true, ptsMs = 0)
        output.onEncoded(encoder, pFrame(1), isKey = false, ptsMs = 1)
        output.onEncoded(encoder, config, isKey = false, ptsMs = 2)
        output.onEncoded(encoder, idr, isKey = true, ptsMs = 3)
        stick = true
        val sender = thread { output.onEncoded(encoder, pFrame(2), isKey = false, ptsMs = 124) }
        assertTrue("the send began", inSend.await(5, TimeUnit.SECONDS))

        var read: List<Any>? = null
        val reader = thread { read = listOf(output.takeKeyframeWanted(), output.heldBack, output.idrWithheld) }
        reader.join(2_000)
        val answered = !reader.isAlive
        release.countDown()
        sender.join(5_000)
        reader.join(5_000)

        assertTrue("the poll's or the stop's read waited for the stuck send", answered)
        assertEquals(listOf(true, 1, 1), read)
        assertFalse("asked once, the answer starts again", output.takeKeyframeWanted())
    }

    @Test
    fun `the three lines the stop reads at the end of the stream are read while a frame is stuck in its send, with the text of the frames that went out`() {
        val inSend = CountDownLatch(1)
        val release = CountDownLatch(1)
        var stick = false
        fun made(onSend: () -> Unit): RtpOutput = RtpOutput(clockMs = { 5L }, watchFrameNums = true, sendSpaced = { _, _ -> }) { onSend() }.also {
            it.switchTo(encoder)
            it.onEncoded(encoder, config, isKey = false, ptsMs = 0)
            it.onEncoded(encoder, idr, isKey = true, ptsMs = 0)
            it.onEncoded(encoder, bigP(33_000), isKey = false, ptsMs = 62)
            it.onEncoded(encoder, pFrame(1), isKey = false, ptsMs = 124)
        }
        // The same frames with no stuck send: the text the stop must read while the next frame is stuck.
        val reference = made { }
        val expected = listOf(reference.shapeLine(), reference.bigFramesLine(), reference.frameNumGaps())
        assertTrue(expected.toString(), expected.all { it != null })

        val output = made {
            if (stick) {
                inSend.countDown()
                release.await(10, TimeUnit.SECONDS)
            }
        }
        stick = true
        val sender = thread { output.onEncoded(encoder, pFrame(2), isKey = false, ptsMs = 186) }
        assertTrue("the send began", inSend.await(5, TimeUnit.SECONDS))

        var read: List<String?>? = null
        val reader = thread { read = listOf(output.shapeLine(), output.bigFramesLine(), output.frameNumGaps()) }
        reader.join(2_000)
        val answered = !reader.isAlive
        release.countDown()
        sender.join(5_000)
        reader.join(5_000)

        assertTrue("the stop's read of the shape, big frames or frame_num lines waited for the stuck send", answered)
        assertEquals(expected, read)
        assertEquals("the stuck frame, once it went out, is in the shape", 4, Regex("frames=(\\d+)").find(output.shapeLine()!!)!!.groupValues[1].toInt())
    }

    @Test
    fun `the counts of the window start again at every read`() {
        val output = RtpOutput { }.also { it.switchTo(encoder) }
        output.onEncoded(encoder, config, isKey = false, ptsMs = 0)
        output.onEncoded(encoder, idr, isKey = true, ptsMs = 0)
        output.onEncoded(encoder, pFrame(1), isKey = false, ptsMs = 62)
        assertEquals(RtpOutput.Counts(2, 13, 1, 7, 1), output.takeCounts())
        assertEquals(RtpOutput.Counts(0, 0, 0, 0, 0), output.takeCounts())
    }

    private fun bigP(size: Int) = ByteArray(size) { if (it < 5) byteArrayOf(0, 0, 0, 1, 0x41)[it] else 0x22 }
    private fun bytes(vararg v: Int) = ByteArray(v.size) { v[it].toByte() }
}
