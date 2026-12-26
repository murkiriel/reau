package com.reau.app.card

import com.reau.app.card.motion.MotionCut
import com.reau.app.card.motion.MotionLimits
import com.reau.app.dash.DashConfig
import com.reau.app.video.DashGlass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/** The piece of a video the rider chooses, and what continues a framed picture to the video's size. */
class WallpaperTrimTest {
    private fun assertPiece(start: Long, end: Long, trim: WallpaperTrim) = assertEquals(start to end, trim.startMs to trim.endMs)

    @Test
    fun `a shorter video comes whole and a longer one opens on its first minute`() {
        assertEquals(60_000L, MotionLimits.MAX_MS)
        assertPiece(0L, 8_000L, WallpaperTrim.of(8_000L))
        assertPiece(0L, 60_000L, WallpaperTrim.of(300_000L))
    }

    @Test
    fun `a handle never leaves less than a second nor more than a minute, the other going along`() {
        val trim = WallpaperTrim.of(300_000L)
        assertPiece(10_000L, 60_000L, trim.withStart(10_000L))
        assertPiece(70_000L, 71_000L, trim.withStart(70_000L))
        assertPiece(10_000L, 70_000L, trim.withEnd(70_000L))
        assertPiece(0L, 1_000L, trim.withEnd(-5L))
        assertPiece(299_000L, 300_000L, trim.withStart(1_000_000L))
        val later = trim.movedTo(100_000L)
        assertPiece(100_000L, 160_000L, later)
        assertPiece(50_000L, 110_000L, later.withStart(50_000L))
        assertPiece(240_000L, 300_000L, later.movedTo(999_999L))
    }

    @Test
    fun `the slider's two handles move the one that changed`() {
        val trim = WallpaperTrim.of(20_000L)
        assertPiece(3_000L, 20_000L, trim.ranged(3_000L, 20_000L))
        assertPiece(0L, 9_000L, trim.ranged(0L, 9_000L))
    }

    @Test
    fun `a video of a second or less, or of no told length, has nothing to choose`() {
        val tiny = WallpaperTrim.of(800L)
        assertFalse(tiny.choosable)
        assertPiece(0L, 800L, tiny.withStart(500L).withEnd(100L).movedTo(300L))
        assertEquals(MotionCut(0L, 800L), tiny.cut())
        assertEquals(MotionCut(), WallpaperTrim.of(0L).cut())
        assertEquals(MotionCut(2_000L, 5_000L), WallpaperTrim(2_000L, 7_000L, 9_000L).cut())
    }

    @Test
    fun `a framed picture is continued to the video's size by its own last column and row`() {
        val frame = IntArray(DashGlass.FRAME_W * DashGlass.FRAME_H) { it }
        val video = WallpaperPixels.continued(frame)
        val wide = DashConfig.VIDEO_FRAME.width
        assertEquals(528 * 304, video.size)
        fun at(x: Int, y: Int) = video[y * wide + x]
        fun of(x: Int, y: Int) = frame[y * DashGlass.FRAME_W + x]
        for (y in 0 until 304) {
            for (x in 0 until 528) assertEquals(of(minOf(x, 525), minOf(y, 299)), at(x, y))
        }
    }
}
