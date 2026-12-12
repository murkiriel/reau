package com.reau.app.pod

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The line that says, in the ride log, how many pictures the pod's preview showed: only for a window the preview was on in, every 5 s, at the rate of the time it was on. */
class PodPreviewStatsTest {
    @Test
    fun `no line while the preview is off, and none for the first look at it`() {
        val stats = PodPreviewStats()
        assertNull(stats.line(1_000, 0, active = false, 720, 1280))
        assertNull(stats.line(60_000, 900, active = false, 720, 1280))
        assertNull("the window starts now", stats.line(61_000, 900, active = true, 720, 1280))
    }

    @Test
    fun `a window of 5 s says what was shown and the rate, 30 a second`() {
        val stats = PodPreviewStats()
        stats.line(10_000, 100, active = true, 720, 1280)
        for (t in 1..4) assertNull(stats.line(10_000L + t * 1_000, 100 + t * 30, active = true, 720, 1280))
        assertEquals("pod-preview 5.0s: on 5.0s shown=150 (30.0/s) frame=720x1280", stats.line(15_000, 250, active = true, 720, 1280))
    }

    @Test
    fun `a look a hair before the end writes nothing`() {
        val stats = PodPreviewStats()
        stats.line(10_000, 100, active = true, 720, 1280)
        assertNull(stats.line(14_999, 249, active = true, 720, 1280))
    }

    @Test
    fun `the next window counts from the last one, with the frame size of its end`() {
        val stats = PodPreviewStats()
        stats.line(0, 0, active = true, 720, 1280)
        assertEquals("pod-preview 5.0s: on 5.0s shown=150 (30.0/s) frame=720x1280", stats.line(5_000, 150, active = true, 720, 1280))
        assertNull(stats.line(9_000, 270, active = true, 720, 1280))
        assertEquals("pod-preview 5.2s: on 5.2s shown=78 (15.0/s) frame=1080x1920", stats.line(10_200, 228, active = true, 1080, 1920))
    }

    @Test
    fun `the rate is the time the preview was on, not the window - 2 s of 5 at 30 a second say 30`() {
        val stats = PodPreviewStats()
        stats.line(0, 0, active = true, 720, 1280)
        stats.line(1_000, 30, active = true, 720, 1280)
        stats.line(2_000, 60, active = true, 720, 1280)
        // The screen is left: the next looks are off; the count stays at 60.
        stats.line(3_000, 60, active = false, 720, 1280)
        stats.line(4_000, 60, active = false, 720, 1280)
        assertEquals("pod-preview 5.0s: on 3.0s shown=60 (20.0/s) frame=720x1280", stats.line(5_000, 60, active = false, 720, 1280))
    }

    @Test
    fun `the interval that ends with the preview off counts when it began on, and one that began off counts nothing`() {
        val stats = PodPreviewStats()
        stats.line(0, 0, active = true, 720, 1280)
        stats.line(2_000, 60, active = false, 720, 1280) // the interval 0..2 s began on: 2 s, 60 pictures
        stats.line(4_000, 60, active = true, 720, 1280) // 2..4 s began off: nothing
        assertEquals("pod-preview 6.0s: on 4.0s shown=150 (37.5/s) frame=720x1280", stats.line(6_000, 150, active = true, 720, 1280))
    }

    @Test
    fun `a window the preview was never on in writes nothing and the next one starts when it comes on`() {
        val stats = PodPreviewStats()
        stats.line(0, 0, active = true, 720, 1280)
        stats.line(0, 0, active = false, 720, 1280)
        assertNull(stats.line(6_000, 0, active = false, 720, 1280))
        assertNull(stats.line(20_000, 90, active = false, 720, 1280))
        assertNull(stats.line(21_000, 90, active = true, 720, 1280))
        assertEquals("pod-preview 5.0s: on 5.0s shown=40 (8.0/s) frame=720x1280", stats.line(26_000, 130, active = true, 720, 1280))
    }

    @Test
    fun `a window of another length is the length of the window`() {
        val stats = PodPreviewStats(everyMs = 1_000)
        stats.line(0, 0, active = true, 720, 1280)
        assertEquals("pod-preview 1.0s: on 1.0s shown=30 (30.0/s) frame=720x1280", stats.line(1_000, 30, active = true, 720, 1280))
        assertEquals(5_000L, PodPreviewStats.EVERY_MS)
    }
}
