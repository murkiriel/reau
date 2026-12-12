package com.reau.app.pod

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The line that says, in the ride log, how many pictures the pod's preview showed: only while it is on, every 5 s, counted from its own total. */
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
        assertNull(stats.line(14_999, 249, active = true, 720, 1280))
        assertEquals("pod-preview 5.0s: shown=150 (30.0/s) frame=720x1280", stats.line(15_000, 250, active = true, 720, 1280))
    }

    @Test
    fun `the next window counts from the last one`() {
        val stats = PodPreviewStats()
        stats.line(0, 0, active = true, 720, 1280)
        stats.line(5_000, 150, active = true, 720, 1280)
        assertNull(stats.line(9_000, 270, active = true, 720, 1280))
        assertEquals("pod-preview 5.2s: shown=78 (15.0/s) frame=1080x1920", stats.line(10_200, 228, active = true, 1080, 1920))
    }

    @Test
    fun `a preview that went off and came back starts a new window, counting nothing of the time it was off`() {
        val stats = PodPreviewStats()
        stats.line(0, 0, active = true, 720, 1280)
        assertNull(stats.line(3_000, 90, active = false, 720, 1280))
        assertNull(stats.line(20_000, 90, active = true, 720, 1280))
        assertEquals("pod-preview 5.0s: shown=40 (8.0/s) frame=720x1280", stats.line(25_000, 130, active = true, 720, 1280))
    }

    @Test
    fun `a window of another length is the length of the window`() {
        val stats = PodPreviewStats(everyMs = 1_000)
        stats.line(0, 0, active = true, 720, 1280)
        assertEquals("pod-preview 1.0s: shown=30 (30.0/s) frame=720x1280", stats.line(1_000, 30, active = true, 720, 1280))
        assertEquals(5_000L, PodPreviewStats.EVERY_MS)
    }
}
