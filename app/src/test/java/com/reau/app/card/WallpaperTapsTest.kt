package com.reau.app.card

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WallpaperTapsTest {
    @Test
    fun `two taps close in time and place are a double tap, and a third starts again`() {
        val taps = WallpaperTaps()
        assertFalse(taps.tapped(1_000, 100f, 100f))
        assertTrue(taps.tapped(1_200, 110f, 95f))
        assertFalse("the pair is spent", taps.tapped(1_300, 110f, 95f))
        assertTrue(taps.tapped(1_400, 110f, 95f))
    }

    @Test
    fun `a second tap that is late, or far, is the first of a new pair`() {
        val taps = WallpaperTaps()
        assertFalse(taps.tapped(1_000, 0f, 0f))
        assertFalse("301 ms is late", taps.tapped(1_301, 0f, 0f))
        val far = WallpaperTaps()
        far.tapped(0, 0f, 0f)
        assertFalse(far.tapped(100, 80f, 0f))
    }

    @Test
    fun `exactly the gap and the distance are still a double tap`() {
        val taps = WallpaperTaps()
        taps.tapped(0, 0f, 0f)
        assertTrue(taps.tapped(300, 60f, 0f))
    }

    @Test
    fun `a touch that moved breaks the pair`() {
        val taps = WallpaperTaps()
        taps.tapped(0, 0f, 0f)
        taps.broken()
        assertFalse(taps.tapped(100, 0f, 0f))
    }

    @Test
    fun `a tap is short and does not move past the slop`() {
        assertTrue(WallpaperTaps.isTap(120, 3f, 8f))
        assertTrue(WallpaperTaps.isTap(300, 8f, 8f))
        assertFalse(WallpaperTaps.isTap(301, 3f, 8f))
        assertFalse(WallpaperTaps.isTap(100, 8.5f, 8f))
    }

    @Test
    fun `the weight is light up to the target, medium up to twice it, heavy past that`() {
        val target = WallpaperPixels.TARGET_BYTES
        assertEquals(WallpaperWeight.LIGHT, WallpaperWeight.of(target))
        assertEquals(WallpaperWeight.MEDIUM, WallpaperWeight.of(target + 1))
        assertEquals(WallpaperWeight.MEDIUM, WallpaperWeight.of(2 * target))
        assertEquals(WallpaperWeight.HEAVY, WallpaperWeight.of(2 * target + 1))
        assertEquals(WallpaperWeight.LIGHT, WallpaperWeight.of(0))
    }

    @Test
    fun `a frame is over the cap only past 50 kB, the exact cap is not`() {
        assertFalse(WallpaperWeight.overCap(WallpaperPixels.CEILING_BYTES))
        assertTrue(WallpaperWeight.overCap(WallpaperPixels.CEILING_BYTES + 1))
        assertFalse(WallpaperWeight.overCap(0))
    }
}
