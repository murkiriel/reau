package com.reau.app.card

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The settings' preview: a picture, nothing to show, or a picture that could not be made, which is said and is never the picture of before. */
class WallpaperPreviewTest {
    @Test
    fun `a picture that is made is the preview`() {
        val made = WallpaperPreview.of { "frame" }
        assertEquals("frame", (made as WallpaperPreview.Ready<String>).picture)
    }

    @Test
    fun `no picture to look at is no preview and nothing to explain`() {
        assertEquals(WallpaperPreview.Empty, WallpaperPreview.of<String> { null })
    }

    @Test
    fun `running out of memory while it is made is a preview that is unavailable`() {
        assertEquals(WallpaperPreview.Unavailable, WallpaperPreview.of<String> { throw OutOfMemoryError("test") })
    }

    @Test
    fun `any other failure of the reading is a preview that is unavailable too`() {
        assertEquals(WallpaperPreview.Unavailable, WallpaperPreview.of<String> { throw WallpaperFailure(WallpaperProblem.NOT_READABLE) })
        assertEquals(WallpaperPreview.Unavailable, WallpaperPreview.of<String> { throw IllegalStateException("test") })
    }

    @Test
    fun `what failed is told for the ride log`() {
        val heard = mutableListOf<Throwable>()
        WallpaperPreview.of<String>({ heard += it }) { throw OutOfMemoryError("test") }
        WallpaperPreview.of<String>({ heard += it }) { throw IllegalStateException("test") }
        WallpaperPreview.of<String>({ heard += it }) { "fine" }
        assertEquals(listOf("OutOfMemoryError", "IllegalStateException"), heard.map { it.javaClass.simpleName })
    }

    @Test
    fun `a failure after a good preview is not that good preview`() {
        val results = listOf<() -> String?>({ "first" }, { throw OutOfMemoryError("test") }).map { WallpaperPreview.of(make = it) }
        assertTrue(results[0] is WallpaperPreview.Ready<*>)
        assertEquals("the second reading does not give the first one's picture", WallpaperPreview.Unavailable, results[1])
    }
}
