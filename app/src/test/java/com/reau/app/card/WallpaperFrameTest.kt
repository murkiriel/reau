package com.reau.app.card

import com.reau.app.video.DashGlass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WallpaperFrameTest {
    private val w = DashGlass.FRAME_W
    private val h = DashGlass.FRAME_H

    @Test
    fun `a photo that fits is kept as it is`() {
        assertEquals(WallpaperFrame.Size(1635, 962), WallpaperFrame.reducedSize(1635, 962))
        assertEquals(WallpaperFrame.Size(2048, 1536), WallpaperFrame.reducedSize(2048, 1536))
        assertEquals(WallpaperFrame.Size(1, 1), WallpaperFrame.reducedSize(1, 1))
    }

    @Test
    fun `a larger photo is reduced to a longer side of 2048 in its proportion, either way up`() {
        assertEquals(WallpaperFrame.Size(2048, 1536), WallpaperFrame.reducedSize(4096, 3072))
        assertEquals(WallpaperFrame.Size(1536, 2048), WallpaperFrame.reducedSize(3000, 4000))
        assertEquals(WallpaperFrame.Size(2048, 1152), WallpaperFrame.reducedSize(8000, 4500))
        assertEquals("a strip stays at least one pixel", WallpaperFrame.Size(2048, 1), WallpaperFrame.reducedSize(40_000, 3))
    }

    @Test
    fun `no pixels, or too many, are refused`() {
        assertNull(WallpaperFrame.reducedSize(0, 100))
        assertNull(WallpaperFrame.reducedSize(100, 0))
        assertNull(WallpaperFrame.reducedSize(-5, 100))
        assertNotNull("the limit itself is taken", WallpaperFrame.reducedSize(12_000, 10_000))
        assertNull(WallpaperFrame.reducedSize(12_001, 10_000))
        assertNull("a product past the range of an Int", WallpaperFrame.reducedSize(100_000, 100_000))
    }

    @Test
    fun `the picture is halved while its half still has the size the frame asks`() {
        assertEquals(0, WallpaperFrame.halvings(526, 300, 526, 300))
        assertEquals(0, WallpaperFrame.halvings(800, 480, 500, 300))
        assertEquals(1, WallpaperFrame.halvings(1052, 600, 526, 300))
        assertEquals(0, WallpaperFrame.halvings(1051, 600, 526, 300))
        assertEquals("both sides count", 0, WallpaperFrame.halvings(4000, 599, 526, 300))
        assertEquals(2, WallpaperFrame.halvings(2048, 1152, 500, 280))
        assertEquals(3, WallpaperFrame.halvings(4208, 2400, 526, 300))
    }

    @Test
    fun `the corners the glass hides are out, the picture inside and at the rim stays`() {
        assertTrue(WallpaperFrame.outsideGlass(0, 0))
        assertTrue(WallpaperFrame.outsideGlass(w - 1, 0))
        assertTrue(WallpaperFrame.outsideGlass(20, 100))
        assertFalse("the top of the circle", WallpaperFrame.outsideGlass(263, 0))
        assertFalse("the middle", WallpaperFrame.outsideGlass(263, 150))
        assertFalse("the bottom corners are seen", WallpaperFrame.outsideGlass(0, h - 1))
        assertFalse(WallpaperFrame.outsideGlass(w - 1, h - 1))
    }

    @Test
    fun `the margin of 4 px keeps what the measuring of the rim could have missed`() {
        // The first pixel of the row y = 100 that the glass shows.
        val edge = (0 until w).first { DashGlass.isVisible(it + 0.5, 100.5) }
        assertFalse("the first pixel of the glass", WallpaperFrame.outsideGlass(edge, 100))
        assertFalse("a pixel just past the rim stays", WallpaperFrame.outsideGlass(edge - 1, 100))
        assertFalse("and three more", WallpaperFrame.outsideGlass(edge - 3, 100))
        assertTrue("well past it goes", WallpaperFrame.outsideGlass(edge - 6, 100))
    }

    @Test
    fun `painting black leaves every pixel of the glass alone and takes the hidden corners`() {
        val frame = IntArray(w * h) { 0xFF336699.toInt() }
        WallpaperFrame.blackOutsideGlass(frame)
        var black = 0
        for (y in 0 until h) {
            for (x in 0 until w) {
                val pixel = frame[y * w + x]
                if (DashGlass.isVisible(x + 0.5, y + 0.5)) assertEquals("($x, $y) is seen", 0xFF336699.toInt(), pixel)
                if (pixel == WallpaperFrame.BLACK) black++
            }
        }
        // The study measured 29 756 pixels hidden by the glass; the margin of 4 px keeps a thin band of them.
        assertTrue("$black pixels black", black in 20_000..29_756)
        assertEquals(WallpaperFrame.BLACK, frame[0])
        assertEquals(WallpaperFrame.BLACK, frame[w - 1])
        assertEquals(0xFF336699.toInt(), frame[263])
    }

    @Test(expected = IllegalArgumentException::class)
    fun `a picture that is not a frame is refused`() {
        WallpaperFrame.blackOutsideGlass(IntArray(10))
    }
}
