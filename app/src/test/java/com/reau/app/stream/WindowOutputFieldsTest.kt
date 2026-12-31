package com.reau.app.stream

import com.reau.app.stream.StreamGovernor.Action
import com.reau.app.video.DashCompositor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What the way out of the video measured (14/12/2026), in the window's line of 5 s, each field only when there was something to say: `send_max=` (the longest `rtpSocket.send`), `rec_max=` (the longest
 * write of the recording, only while recording) and `out_stall=` (the longest time nothing came out while the compositor drew), between `keygap_max=` and `idrcap=`.
 */
class WindowOutputFieldsTest {
    private fun lines(poll: (Int) -> StreamGovernor.Poll): List<String> {
        val g = StreamGovernor(4, bitrateCeilingBps = 200_000, keyframeSec = 1)
        g.start(0)
        return (1..61).flatMap { n -> g.onPoll(poll(n)) }.filterIsInstance<Action.Log>().map { it.line }.filter { it.startsWith("video fps") }
    }

    private fun poll(n: Int, sendMaxNs: Long = 0L, recordMaxNs: Long? = null, outStalledMs: Long = 0L, capFactor: Double? = null) = StreamGovernor.Poll(
        nowMs = n * 250L, compositor = DashCompositor.Stats(sourceFrames = 1, drawn = 1, repeated = 0, composeNs = 2_000_000L), framesOut = 1, bytesOut = 1_000L,
        lateFrames = 0, encodeNs = 8_000_000L, dashAcks = 0, firstFrameConfirmed = true, keyframeCapFactor = capFactor,
        sendMaxNs = sendMaxNs, recordMaxNs = recordMaxNs, outStalledMs = outStalledMs,
    )

    @Test
    fun `a window that sent normally says only the longest send`() {
        val line = lines { poll(it, sendMaxNs = 1_200_000L) }.first()
        assertTrue(line, line.endsWith(" keygap_max=0 send_max=1.2ms"))
    }

    @Test
    fun `a window with nothing measured has none of the fields, as the lines always were`() {
        val line = lines { poll(it) }.first()
        assertTrue(line, line.endsWith(" keygap_max=0"))
        assertTrue(line, "send_max" !in line && "rec_max" !in line && "out_stall" !in line)
    }

    @Test
    fun `the window keeps the worst of its polls and says them before idrcap`() {
        val first = lines { n -> poll(n, sendMaxNs = if (n == 7) 12_500_000_000L else 3_000_000L, recordMaxNs = if (n == 9) 40_000_000L else 1_000_000L, outStalledMs = if (n == 10) 13_300L else 0L, capFactor = 0.9) }.first()
        assertTrue(first, " keygap_max=" in first && first.endsWith(" send_max=12500.0ms rec_max=40.0ms out_stall=13.3s idrcap=0.90"))
    }

    @Test
    fun `the repeats brought forward are counted by window, and a window with none has no field`() {
        val counted = lines { n -> poll(n).let { if (n == 7 || n == 9) it.copy(compositor = it.compositor.copy(closing = 1)) else it } }
        assertTrue(counted.first(), counted.first().endsWith(" keygap_max=0 closing=2"))
        assertTrue(counted[1], "closing=" !in counted[1])
    }

    @Test
    fun `a stall that goes on is in the next window too`() {
        val all = lines { n -> poll(n, outStalledMs = 2_000L + n * 250L) }
        assertEquals(3, all.size)
        assertTrue(all[1], Regex("out_stall=\\d+\\.\\d+s").find(all[1])!!.value.removePrefix("out_stall=").removeSuffix("s").toDouble() > 6.0)
    }
}
