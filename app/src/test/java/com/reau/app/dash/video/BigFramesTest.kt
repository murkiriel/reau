package com.reau.app.dash.video

import com.reau.app.dash.SendPacer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The big frames' containment (R01, the owner's decision of 11/12/2026): the pure rules of what is a big frame, how far apart its packets go, and how often the ride log speaks of them. The bitrate's dip is
 * [KeyframeCapOversizeTest]'s, the packets' real gap is [com.reau.app.stream.RtpOutputBigFramesTest]'s.
 */
class BigFramesTest {
    private val ms = 1_000_000L

    /** The time a frame of [bytes] takes to be sent: the pacer's gaps and the extra, from its first packet to its last. */
    private fun sendTimeNs(bytes: Int): Long = (BigFrames.packetsOf(bytes) - 1) * (SendPacer.GAP_NS + BigFrames.extraGapNs(bytes))

    @Test
    fun `the ceiling is the keyframe's own cap of 16 kB, over it is big, at it is not`() {
        assertEquals(16_000, BigFrames.CEILING_BYTES)
        assertEquals(KeyframeCap.CAP_BYTES, BigFrames.CEILING_BYTES)
        assertFalse(BigFrames.isBig(16_000))
        assertTrue(BigFrames.isBig(16_001))
        assertFalse(BigFrames.isBig(0))
        assertTrue("the three P frames of the ride of 10/12/2026 were 33, 55 and 33 kB", listOf(33_000, 55_000, 33_000).all(BigFrames::isBig))
        assertTrue("a P frame of 17 kB is big now", BigFrames.isBig(17_000))
    }

    @Test
    fun `packets are counted as the packetizer cuts them`() {
        assertEquals(0, BigFrames.packetsOf(0))
        assertEquals(1, BigFrames.packetsOf(1_378))
        assertEquals(2, BigFrames.packetsOf(1_379))
        assertEquals(22, BigFrames.packetsOf(30_000))
        assertEquals(40, BigFrames.packetsOf(55_000))
    }

    @Test
    fun `a frame that is not big gets no extra at all`() {
        for (size in listOf(0, 1, 800, 9_000, 15_999, 16_000)) {
            assertEquals("$size B", 0L, BigFrames.extraGapNs(size))
            assertEquals("$size B", 0L, BigFrames.extraTotalNs(size))
        }
    }

    @Test
    fun `a big frame that fits in the time asks 2 ms more between its packets, 4 ms in all with the pacer's 2 ms`() {
        assertEquals(2 * ms, BigFrames.extraGapNs(16_001))
        assertEquals(2 * ms, BigFrames.extraGapNs(30_000))
        assertEquals(2 * ms, BigFrames.extraGapNs(33_000))
        assertEquals("a frame of 33 kB: 24 packets, 46 ms of pacer and 46 more, 92 ms", 92 * ms, sendTimeNs(33_000))
    }

    @Test
    fun `a frame is sent in 130 ms at the most, the pacer's own time included`() {
        // 55 kB: 40 packets, 78 ms of pacer's gaps, so only 52 ms are left for the extra.
        assertEquals(52 * ms, BigFrames.extraTotalNs(55_000))
        assertEquals(1_333_333L, BigFrames.extraGapNs(55_000))
        assertTrue(sendTimeNs(55_000) <= 130 * ms)
        for (size in listOf(16_001, 17_000, 30_001, 33_000, 45_000, 55_000, 64_000, 80_000, 89_000, 120_000, 400_000, 2_000_000)) {
            val total = BigFrames.packetsOf(size) - 1
            val whole = total * SendPacer.GAP_NS + BigFrames.extraGapNs(size) * total
            assertTrue("$size B: $whole ns", whole <= maxOf(BigFrames.MAX_SEND_NS, total * SendPacer.GAP_NS))
            assertTrue("$size B: the extra alone stays under 100 ms", BigFrames.extraGapNs(size) * total <= BigFrames.MAX_EXTRA_NS)
            assertTrue("$size B: never negative", BigFrames.extraGapNs(size) >= 0L)
        }
    }

    @Test
    fun `a frame that the pacer's own gaps already fill gets no extra, and the bigger the frame the less each packet asks`() {
        assertEquals("66 packets: 130 ms of pacer", 0L, BigFrames.extraGapNs(66 * 1_378))
        assertEquals(0L, BigFrames.extraGapNs(400_000))
        assertEquals(0L, BigFrames.extraTotalNs(2_000_000))
        assertTrue(BigFrames.extraGapNs(60_000) < BigFrames.extraGapNs(45_000))
    }

    @Test
    fun `the extra of a frame that is only just big and has few packets is 2 ms a gap, never more`() {
        assertEquals(2 * ms, BigFrames.extraGapNs(17_000))
        assertEquals((BigFrames.packetsOf(17_000) - 1) * 2 * ms, BigFrames.extraTotalNs(17_000).also { assertTrue(it <= BigFrames.MAX_EXTRA_NS) })
    }

    @Test
    fun `a frame between 16 and 30 kB takes 22 to 42 ms longer and still fits in the interval of 6 fps`() {
        assertEquals(12, BigFrames.packetsOf(16_001))
        assertEquals(22 * ms, BigFrames.extraTotalNs(16_001))
        assertEquals(44 * ms, sendTimeNs(16_001))
        assertEquals(42 * ms, BigFrames.extraTotalNs(30_000))
        assertEquals(84 * ms, sendTimeNs(30_000))
        assertTrue(sendTimeNs(30_000) < 1_000 * ms / 6)
    }

    @Test
    fun `the line of a big frame says its size, the gap asked, how long it really took and the longest gap seen`() {
        assertEquals(
            "big frame contained: P frame of 55000 B over the 16000 B ceiling, its 40 packets asked 1333 us further apart than the pacer's 2000 us, sent in 131 ms (longest gap 3400 us)",
            BigFrames.spacedLine(55_000, key = false, packets = 40, extraNs = 1_333_333L, tookNs = 131 * ms, longestGapNs = 3_400_000L),
        )
        assertTrue(BigFrames.spacedLine(33_000, key = true, packets = 24, extraNs = 2 * ms, tookNs = 90 * ms, longestGapNs = 4 * ms).startsWith("big frame contained: keyframe of 33000 B"))
    }

    @Test
    fun `the ride log hears of big frames once a second, and the next line says how many were held back`() {
        val limiter = BigFrames.LineLimiter()
        assertEquals("first", limiter.say(1_000, "first"))
        assertNull(limiter.say(1_300, "second"))
        assertNull(limiter.say(1_999, "third"))
        assertEquals("fourth (and 2 more since the last of these lines)", limiter.say(2_000, "fourth"))
        assertEquals("a quiet second says nothing extra", "fifth", limiter.say(3_500, "fifth"))
    }
}
