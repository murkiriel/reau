package com.reau.app.card

import com.reau.app.card.motion.MotionLimits
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File

/** `source.txt`, the new place of a picture cut again, the piece it opens with, and that the original's address leaves the phone by no door of the app's. */
class WallpaperSourceTest {
    @Test
    fun `what is written is read back`() {
        val source = WallpaperSource(WallpaperKind.GIF, "content://a/b%20c?d=e", 1_500L, 4_000L, WallpaperParams(2.0, 0.25, 0.75, 3))
        assertEquals(source, WallpaperSource.parse(source.serialized()))
        val none = WallpaperSource(WallpaperKind.VIDEO)
        assertEquals(none, WallpaperSource.parse(none.serialized()))
    }

    @Test
    fun `a damaged file is nothing or defaults, never a failure`() {
        for (text in listOf(null, "", "source-v2\nkind=GIF", "\u0000\u0001")) assertNull(WallpaperSource.parse(text))
        assertEquals(WallpaperSource(WallpaperKind.VIDEO), WallpaperSource.parse("source-v1\nkind=IMAGE\nstart=-4\nlength=x\nframe=??\nnonsense"))
        assertEquals("content://a", WallpaperSource.parse("source-v1\naddress=content://a\nstart=")!!.address)
    }

    @Test
    fun `the kind is told by the mime type, and an address is in no description`() {
        for (mime in listOf("image/gif", "image/webp", "image/apng")) assertEquals(mime, WallpaperKind.GIF, WallpaperKind.ofMime(mime))
        for (mime in listOf("video/avc", "video/mjpeg", "video")) assertEquals(mime, WallpaperKind.VIDEO, WallpaperKind.ofMime(mime))
        assertFalse("name" in WallpaperSource(WallpaperKind.VIDEO, "content://name").toString())
    }

    @Test
    fun `replaced keeps place, number, mark and focus`() {
        var state = WallpaperGalleryState()
        for (id in listOf("u1", "u2", "u3")) state = state.withUser(id)
        state = state.toggled("u3").toggled("u2")
        val after = state.replaced("u2", "u4")
        assertEquals(listOf("u3", "u4", "u1"), after.users)
        assertEquals(state.numberOf("u2"), after.numberOf("u4"))
        assertEquals(setOf("u3", "u4"), after.marked)
        assertEquals("u4", after.focus)
        assertEquals(state.topNumber, after.topNumber)
        val other = state.focused("u1").replaced("u2", "u4")
        assertEquals("u1", other.focus)
        assertEquals("unmarked stays unmarked", setOf("u3"), state.toggled("u2").replaced("u2", "u4").marked - "u1")
    }

    @Test
    fun `replacing what is gone is taking a new picture`() {
        val state = WallpaperGalleryState().withUser("u1").onlyMarked("u1")
        assertEquals(state.adopted("u3"), state.replaced("u2", "u3"))
    }

    @Test
    fun `the piece of the last time is brought inside what the video is now`() {
        assertEquals(WallpaperTrim(2_000L, 7_000L, 90_000L), WallpaperTrim.restored(90_000L, 2_000L, 5_000L))
        assertEquals(WallpaperTrim(3_000L, 8_000L, 8_000L), WallpaperTrim.restored(8_000L, 30_000L, 5_000L))
        assertEquals(WallpaperTrim(0L, 8_000L, 8_000L), WallpaperTrim.restored(8_000L, 2_000L, 20_000L))
        assertEquals(MotionLimits.MAX_MS, WallpaperTrim.restored(900_000L, 0L, 900_000L).lengthMs)
        assertEquals(WallpaperTrim.MIN_MS, WallpaperTrim.restored(9_000L, 0L, 0L).lengthMs)
        assertEquals(WallpaperTrim.of(500L), WallpaperTrim.restored(500L, 200L, 100L))
        assertEquals(WallpaperTrim.of(0L), WallpaperTrim.restored(0L, 200L, 100L))
    }

    @Test
    fun `the diagnostics zip takes the logs and the recordings, never the wallpaper's folder`() {
        val export = File("src/main/java/com/reau/app/util/DiagnosticsExport.kt").readText()
        assertEquals(true, "private val RECORDINGS = listOf(\"video\", \"sessions\")" in export)
        assertFalse("wallpaper" in export)
    }

    @Test
    fun `a held address is held once for each holder`() {
        WallpaperHeld.hold("a")
        WallpaperHeld.hold("a")
        WallpaperHeld.done("a")
        assertEquals(true, WallpaperHeld.holds("a"))
        WallpaperHeld.done("a")
        WallpaperHeld.done("a")
        assertFalse(WallpaperHeld.holds("a"))
    }
}
