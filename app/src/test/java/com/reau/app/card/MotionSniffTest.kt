package com.reau.app.card

import com.reau.app.card.motion.MotionSniff
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MotionSniffTest {
    private fun head(text: String) = text.toByteArray(Charsets.ISO_8859_1)

    @Test
    fun `the still formats go the photo's way`() {
        for (still in listOf(
            "\u00FF\u00D8\u00FF\u00E0 jfif", "BM bitmap", "II*\u0000 raw", "MM\u0000* raw", "\u0089PNG\r\n IHDR IDAT",
            "RIFF\u0000\u0000\u0000\u0000WEBPVP8 ...........", "RIFF\u0000\u0000\u0000\u0000WEBPVP8X\n\u0000\u0000\u0000\u0010....",
            // An animated PNG is not read as a moving picture: it is its first picture, as a photo.
            "\u0089PNG\r\n IHDR acTL IDAT", "\u0000\u0000\u0000\u0018ftypheic....", "\u0000\u0000\u0000\u0018ftypmif1....", "\u0000\u0000\u0000\u0018ftypavif....", "ab", "",
        )) assertFalse(still, MotionSniff.mayMove(head(still)))
    }

    @Test
    fun `what may move is read by the decoder`() {
        for (moving in listOf(
            "GIF89a....", "RIFF\u0000\u0000\u0000\u0000WEBPVP8X\n\u0000\u0000\u0000\u0002....",
            "\u0000\u0000\u0000\u0018ftypisom....", "\u0000\u0000\u0000\u0014ftypqt  ....", "\u0000\u0000\u0000\u0018ftyphevc....", "\u001AE\u00DF\u00A3 matroska",
            "RIFF\u0000\u0000\u0000\u0000AVI LIST", "FLV\u0001....", "something else",
        )) assertTrue(moving, MotionSniff.mayMove(head(moving)))
    }

    @Test
    fun `the pace of a pack is even, never under the stream's floor and never over twelve`() {
        assertEquals(listOf(12, 10, 10, 6, 4, 4, 12), listOf(83, 100, 111, 200, 250, 1_000, 40).map(MotionStreamPace::of))
    }

    @Test
    fun `a new choice gives up the one before, and only the latest is shown`() {
        val first = WallpaperConversion.begin()
        first.moving()
        first.progress(40)
        assertEquals(40, WallpaperConversion.percent.value)
        val second = WallpaperConversion.begin()
        assertTrue(first.cancelled && first.moved)
        assertEquals(null, WallpaperConversion.percent.value)
        first.progress(90)
        assertEquals("the one given up says nothing", null, WallpaperConversion.percent.value)
        assertFalse(second.cancelled)
        second.moving()
        WallpaperConversion.cancel()
        assertTrue(second.cancelled)
        assertEquals(null, WallpaperConversion.percent.value)
        second.end()
    }
}
