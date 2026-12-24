package com.reau.app.card

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WallpaperSlideLoopTest {
    @Test
    fun `with fewer than two marked the loop waits for the gallery, with two or more it looks again at the next tick`() {
        assertEquals(WallpaperSlideLoop.Pause.UNTIL_GALLERY_CHANGES, WallpaperSlideLoop.pauseAfter(0))
        assertEquals(WallpaperSlideLoop.Pause.UNTIL_GALLERY_CHANGES, WallpaperSlideLoop.pauseAfter(1))
        assertEquals(WallpaperSlideLoop.Pause.ONE_TICK, WallpaperSlideLoop.pauseAfter(2))
        assertEquals(WallpaperSlideLoop.Pause.ONE_TICK, WallpaperSlideLoop.pauseAfter(5))
    }

    @Test
    fun `with none marked the default road is looked at again after a while, and marked pictures come before it`() {
        assertEquals(WallpaperSlideLoop.Pause.ROAD_TICK, WallpaperSlideLoop.pauseAfter(0, road = true))
        assertEquals(WallpaperSlideLoop.Pause.ONE_TICK, WallpaperSlideLoop.pauseAfter(2, road = true))
        assertEquals(WallpaperSlideLoop.Pause.ONE_TICK, WallpaperSlideLoop.pauseAfter(null, road = true))
    }

    @Test
    fun `a round that failed and knows nothing is looked at again at the next tick, never asleep until the gallery changes`() {
        assertEquals(WallpaperSlideLoop.Pause.ONE_TICK, WallpaperSlideLoop.pauseAfter(null))
    }

    @Test
    fun `a picture is drawn only when there is one and it is not the one drawn last`() {
        assertTrue(WallpaperSlideLoop.needsDraw("b", "a"))
        assertTrue("the first one, nothing drawn yet", WallpaperSlideLoop.needsDraw("a", null))
        assertFalse(WallpaperSlideLoop.needsDraw("a", "a"))
        assertFalse("none marked", WallpaperSlideLoop.needsDraw(null, "a"))
        assertFalse(WallpaperSlideLoop.needsDraw(null, null))
    }

    @Test
    fun `the same failure at every round is told once`() {
        val failures = WallpaperSlideLoop.Failures()
        assertEquals("boom", failures.told("boom"))
        repeat(20) { assertNull(failures.told("boom")) }
    }

    @Test
    fun `another failure is told, and the first one is told again after it`() {
        val failures = WallpaperSlideLoop.Failures()
        failures.told("a")
        assertEquals("b", failures.told("b"))
        assertEquals("a", failures.told("a"))
    }

    @Test
    fun `a round that goes well ends the episode, so the same failure after it is told again`() {
        val failures = WallpaperSlideLoop.Failures()
        failures.told("boom")
        assertNull(failures.told("boom"))
        failures.recovered()
        assertEquals("boom", failures.told("boom"))
    }
}
