package com.reau.app.stream

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The state of the video in the seconds before a press of "Recover the dash's picture": profile, pace, bitrate and the last keyframes. */
class VideoStateTrailTest {
    /** [polls] polls of 250 ms from [fromMs], each with [frames] frames and [bytes] bytes, and a keyframe of [keyBytes] every [keyEvery] polls (0: none). */
    private fun feed(trail: VideoStateTrail, fromMs: Long, polls: Int, profile: String = "B", frames: Int = 1, bytes: Long = 6_250, keyEvery: Int = 0, keyBytes: Int = 0) {
        for (i in 1..polls) {
            val key = if (keyEvery > 0 && i % keyEvery == 0) keyBytes else 0
            trail.add(fromMs + i * 250L, profile, frames, bytes, key)
        }
    }

    @Test
    fun `it says the profile, the frames and kilobits a second over the last seconds and the last three keyframes`() {
        val t = VideoStateTrail(enabled = true)
        // 10 s: 1 frame a poll = 4 fps, 6 250 bytes a poll = 200 kbps; a keyframe every 4 polls (1 s) of growing size.
        var size = 10_000
        for (i in 1..40) t.add(i * 250L, "A", 1, 6_250, if (i % 4 == 0) size.also { size += 1_000 } else 0)
        assertEquals("profile A, 4.0 fps, 200 kbps over the last 10 s, last keyframes 17000/18000/19000 B", t.text(10_000))
    }

    @Test
    fun `the profile is the latest one and only the last 10 s count`() {
        val t = VideoStateTrail(enabled = true)
        feed(t, 0, 40, profile = "A", frames = 2, bytes = 12_500)   // 8 fps, 400 kbps
        feed(t, 10_000, 40, profile = "B", frames = 1, bytes = 6_250) // 4 fps, 200 kbps
        assertEquals("profile B, 4.0 fps, 200 kbps over the last 10 s, last keyframes none yet", t.text(20_000))
    }

    @Test
    fun `a stream with nothing out in the window says so`() {
        val t = VideoStateTrail(enabled = true)
        assertEquals("no video in the last 10 s", t.text(5_000))
        feed(t, 0, 4)
        assertEquals("no video in the last 10 s", t.text(60_000))
    }

    @Test
    fun `a release keeps nothing`() {
        val t = VideoStateTrail(enabled = false)
        feed(t, 0, 40, keyEvery = 4, keyBytes = 9_000)
        assertEquals("no video in the last 10 s", t.text(10_000))
        assertTrue(t.text(10_000).startsWith("no video"))
    }

    @Test
    fun `fewer than three keyframes are all listed`() {
        val t = VideoStateTrail(enabled = true)
        feed(t, 0, 8, keyEvery = 4, keyBytes = 11_200)
        assertTrue(t.text(2_000), t.text(2_000).endsWith("last keyframes 11200/11200 B"))
    }
}
