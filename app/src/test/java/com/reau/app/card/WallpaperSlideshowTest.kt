package com.reau.app.card

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WallpaperSlideshowTest {
    private val ids = listOf("u2", "u1", "x_dunes")
    private val interval = 30_000L

    @Test
    fun `the interval is one of four, and 30 seconds when none is chosen`() {
        assertEquals(listOf(10, 30, 60, 300), SlideInterval.entries.map { it.seconds })
        assertEquals(SlideInterval.THIRTY_SECONDS, SlideInterval.DEFAULT)
        assertEquals(30_000L, SlideInterval.DEFAULT.ms)
        assertEquals(300_000L, SlideInterval.FIVE_MINUTES.ms)
        assertEquals(SlideInterval.ONE_MINUTE, SlideInterval.ofSeconds(60))
        assertEquals(SlideInterval.DEFAULT, SlideInterval.ofSeconds(45))
        assertEquals(SlideInterval.DEFAULT, SlideInterval.ofSeconds(null))
    }

    @Test
    fun `with none marked there is nothing to show`() {
        assertNull(WallpaperSlideshow().tick(emptyList(), interval, 0, showing = true))
    }

    @Test
    fun `one marked picture is that picture and no time ever changes it`() {
        val show = WallpaperSlideshow()
        assertEquals("u1", show.tick(listOf("u1"), interval, 0, showing = true))
        assertEquals("u1", show.tick(listOf("u1"), interval, 10 * interval, showing = true))
        assertNull(show.upcoming(listOf("u1")))
        assertNull(show.leftMs(listOf("u1"), interval))
    }

    @Test
    fun `a second picture marked long after the first starts its own clock, and does not change at once`() {
        val show = WallpaperSlideshow()
        assertEquals("u1", show.tick(listOf("u1"), interval, 0, showing = true))
        assertEquals("u1", show.tick(listOf("u1"), interval, 1_800_000, showing = true))
        // An hour after the last time anything was looked at, a second picture is marked: the first tick with two is the start of the clock.
        assertEquals("u1", show.tick(listOf("u1", "u2"), interval, 3_600_000, showing = true))
        assertEquals("u1", show.tick(listOf("u1", "u2"), interval, 3_629_999, showing = true))
        assertEquals("u2", show.tick(listOf("u1", "u2"), interval, 3_630_000, showing = true))
        // The same with none marked in between.
        val other = WallpaperSlideshow()
        assertNull(other.tick(emptyList(), interval, 0, showing = true))
        assertEquals("u1", other.tick(listOf("u1", "u2"), interval, 3_600_000, showing = true))
        assertEquals("u1", other.tick(listOf("u1", "u2"), interval, 3_629_999, showing = true))
    }

    @Test
    fun `two or more begin at the first and go to the next after the interval, then round to the first`() {
        val show = WallpaperSlideshow()
        assertEquals("u2", show.tick(ids, interval, 0, showing = true))
        assertEquals("u2", show.tick(ids, interval, 29_999, showing = true))
        assertEquals("u1", show.tick(ids, interval, 30_000, showing = true))
        assertEquals("u1", show.tick(ids, interval, 59_999, showing = true))
        assertEquals("x_dunes", show.tick(ids, interval, 60_000, showing = true))
        assertEquals("u2", show.tick(ids, interval, 90_000, showing = true))
    }

    @Test
    fun `the clock walks only while the picture is on the dash`() {
        val show = WallpaperSlideshow()
        assertEquals("u2", show.tick(ids, interval, 0, showing = true))
        assertEquals("u2", show.tick(ids, interval, 20_000, showing = true))
        // A long time with the dash out of reach: none of it counts.
        assertEquals("u2", show.tick(ids, interval, 100_000, showing = false))
        assertEquals("u2", show.tick(ids, interval, 200_000, showing = false))
        // It comes back a minute later: the 20 s already counted stay, the minute out of reach is not counted at all.
        assertEquals("u2", show.tick(ids, interval, 260_000, showing = true))
        assertEquals("u2", show.tick(ids, interval, 269_000, showing = true))
        assertEquals("u1", show.tick(ids, interval, 270_000, showing = true))
    }

    @Test
    fun `a current picture that is no longer marked is left for the first, with a clock of its own`() {
        val show = WallpaperSlideshow()
        show.tick(ids, interval, 0, showing = true)
        assertEquals("u1", show.tick(ids, interval, 30_000, showing = true))
        val left = listOf("u2", "x_dunes")
        assertEquals("u2", show.tick(left, interval, 31_000, showing = true))
        assertEquals("u2", show.tick(left, interval, 60_000, showing = true))
        assertEquals("x_dunes", show.tick(left, interval, 61_000, showing = true))
    }

    @Test
    fun `the interval can change while it runs, and it is the new one that counts`() {
        val show = WallpaperSlideshow()
        show.tick(ids, 300_000, 0, showing = true)
        assertEquals("u2", show.tick(ids, 300_000, 40_000, showing = true))
        assertEquals("u1", show.tick(ids, 10_000, 41_000, showing = true))
    }

    @Test
    fun `the next picture and the time left are known to have it ready`() {
        val show = WallpaperSlideshow()
        assertNull(show.upcoming(ids))
        show.tick(ids, interval, 0, showing = true)
        assertEquals("u1", show.upcoming(ids))
        assertEquals(30_000L, show.leftMs(ids, interval))
        show.tick(ids, interval, 12_000, showing = true)
        assertEquals(18_000L, show.leftMs(ids, interval))
        show.tick(ids, interval, 30_000, showing = true)
        show.tick(ids, interval, 60_000, showing = true)
        assertEquals("the last one is followed by the first", "u2", show.upcoming(ids))
    }

    @Test
    fun `a clock that goes back changes nothing`() {
        val show = WallpaperSlideshow()
        show.tick(ids, interval, 50_000, showing = true)
        assertEquals("u2", show.tick(ids, interval, 10_000, showing = true))
        assertEquals(30_000L, show.leftMs(ids, interval))
    }

    @Test
    fun `a moving picture stays to the first end of a round at or after the interval`() {
        assertEquals("a minute of video plays whole once", 60_000L, WallpaperSlideshow.dueMs(10_000L, 60_000L))
        assertEquals("a short GIF goes round until the interval", 10_000L, WallpaperSlideshow.dueMs(10_000L, 2_000L))
        assertEquals(12_000L, WallpaperSlideshow.dueMs(10_000L, 3_000L))
        assertEquals("a photo changes at the interval", 10_000L, WallpaperSlideshow.dueMs(10_000L, null))
        val slides = WallpaperSlideshow()
        val ids = listOf("video", "photo")
        val laps = { id: String -> 30_000L.takeIf { id == "video" } }
        assertEquals("video", slides.tick(ids, 10_000L, 0L, true, laps))
        assertEquals("video", slides.tick(ids, 10_000L, 29_999L, true, laps))
        assertEquals(1L, slides.leftMs(ids, 10_000L, 30_000L))
        assertEquals("photo", slides.tick(ids, 10_000L, 30_000L, true, laps))
        assertEquals("photo", slides.tick(ids, 10_000L, 39_999L, true, laps))
        assertEquals("video", slides.tick(ids, 10_000L, 40_000L, true, laps))
        slides.tick(ids, 10_000L, 55_000L, true, laps)
        slides.restart()
        assertEquals("begun again, its round counts from there", "video", slides.tick(ids, 10_000L, 84_999L, true, laps))
        assertEquals("photo", slides.tick(ids, 10_000L, 85_000L, true, laps))
    }

    @Test
    fun `with the dash away there is nothing to wake for, and the rest is the same when it is back`() {
        val slides = WallpaperSlideshow()
        val ids = listOf("u1", "u2")
        slides.tick(ids, 10_000L, 0L, true)
        slides.tick(ids, 10_000L, 9_960L, true)
        assertEquals(40L, slides.leftMs(ids, 10_000L))
        // The time is held: the clock is not to wake every 40 ms for that rest.
        assertEquals("u1", slides.tick(ids, 10_000L, 15_000L, false))
        assertNull(slides.leftMs(ids, 10_000L))
        assertEquals("u1", slides.tick(ids, 10_000L, 20_000L, true))
        assertEquals(40L, slides.leftMs(ids, 10_000L))
    }

    @Test
    fun `a video that failed does not hold the queue`() {
        val slides = WallpaperSlideshow()
        val ids = listOf("video", "photo")
        slides.tick(ids, 10_000L, 0L, true) { null }
        assertEquals("photo", slides.tick(ids, 10_000L, 10_000L, true) { null })
    }
}
