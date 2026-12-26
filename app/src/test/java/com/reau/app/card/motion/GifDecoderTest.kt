package com.reau.app.card.motion

import com.reau.app.card.WallpaperFailure
import com.reau.app.card.WallpaperProblem
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.zip.GZIPInputStream
import kotlin.random.Random

class GifDecoderTest {
    private fun resource(name: String): ByteArray = checkNotNull(javaClass.getResourceAsStream("/motion/$name")) { name }.use { it.readBytes() }

    private fun decoder(bytes: ByteArray) = GifDecoder(bytes.inputStream())

    /** Every frame as the canvas is left, over black, and its time. */
    private fun frames(bytes: ByteArray): List<Pair<Int, IntArray>> {
        val gif = decoder(bytes)
        return generateSequence { gif.next() }.map { it to MotionGeometry.overBlack(gif.canvas, gif.width, gif.height, gif.width, gif.height) }.toList()
    }

    private fun rgb(pixels: IntArray): ByteArray = ByteArray(pixels.size * 3) { (pixels[it / 3] shr (16 - 8 * (it % 3))).toByte() }

    // What Pillow composes from the same files (scripts are not kept: each .rgb.gz is every frame over black, RGB, one after the other).
    @Test
    fun `each frame is, pixel by pixel, what Pillow composes`() {
        for (name in listOf("dispose1", "dispose2", "dispose3", "ffmpeg", "interlaced", "noise")) {
            val expected = GZIPInputStream(resource("$name.rgb.gz").inputStream()).readBytes()
            val frames = frames(resource("$name.gif"))
            var at = 0
            frames.forEachIndexed { i, (_, pixels) ->
                val got = rgb(pixels)
                assertArrayEquals("$name frame $i", expected.copyOfRange(at, at + got.size), got)
                at += got.size
            }
            assertEquals("$name has all its frames", expected.size, at)
        }
    }

    @Test
    fun `the times are the file's, and none or a hundredth is a tenth of a second`() {
        val gif = GifBytes(1, 1)
        for (delay in listOf(0, 1, 2, 7, 300)) gif.frame(intArrayOf(1), delayCs = delay)
        assertEquals(listOf(100, 100, 20, 70, 3000), frames(gif.bytes()).map { it.first })
    }

    @Test
    fun `a picture with a code size the format does not have ends the file there, with the frames before it`() {
        val bytes = GifBytes(2, 1).frame(intArrayOf(1, 2)).frame(intArrayOf(3, 3), minSize = 9).bytes()
        assertEquals(1, frames(bytes).size)
        assertEquals(listOf(100), GifDecoder(bytes.inputStream(), timesOnly = true).let { gif -> generateSequence { gif.next() }.toList() })
    }

    @Test
    fun `reading only the times composes nothing`() {
        val gif = GifDecoder(resource("dispose2.gif").inputStream(), timesOnly = true)
        assertEquals(listOf(100, 120, 140, 160, 180), generateSequence { gif.next() }.toList())
        assertEquals(0, gif.canvas.size)
    }

    private val black = 0xFF000000.toInt()
    private val red = 0xFFFF0000.toInt()
    private val green = 0xFF00FF00.toInt()
    private val blue = 0xFF0000FF.toInt()

    @Test
    fun `what a frame leaves is what its disposal says, inside its own area only`() {
        fun last(disposal: Int): IntArray = frames(
            GifBytes(3, 1).frame(intArrayOf(1, 1, 1)).frame(intArrayOf(2), disposal = disposal, x = 1, w = 1).frame(intArrayOf(3), x = 2, w = 1).bytes(),
        ).last().second
        assertArrayEquals(intArrayOf(red, green, blue), last(1))
        assertArrayEquals("cleared", intArrayOf(red, black, blue), last(2))
        assertArrayEquals("put back", intArrayOf(red, red, blue), last(3))
    }

    @Test
    fun `the transparent index leaves what was there, and a frame outside the screen is cut to it`() {
        val gif = GifBytes(2, 1).frame(intArrayOf(1, 2)).frame(intArrayOf(0, 3, 3, 3), transparent = 0, w = 2, h = 2)
        assertArrayEquals(intArrayOf(red, blue), frames(gif.bytes()).last().second)
    }

    @Test
    fun `a file cut anywhere gives the frames that came, never fewer as more arrives`() {
        val whole = GifBytes(8, 8).frame(IntArray(64) { 1 }).frame(IntArray(64) { 2 }).frame(IntArray(64) { 3 }).bytes()
        var before = 0
        for (end in 0..whole.size) {
            val count = try {
                frames(whole.copyOf(end)).size
            } catch (e: WallpaperFailure) {
                assertEquals(WallpaperProblem.UNSUPPORTED, e.problem)
                assertTrue("only the header may be refused, cut at $end", end < 25)
                0
            }
            assertTrue("cut at $end: $count after $before", count >= before)
            before = count
        }
        assertEquals(3, before)
    }

    @Test
    fun `a frame cut in the middle keeps the pixels that arrived`() {
        val whole = GifBytes(8, 8).frame(IntArray(64) { 1 }).frame(IntArray(64) { 2 }).bytes()
        val (_, pixels) = frames(whole.copyOf(whole.size - 14)).last()
        assertEquals(green, pixels.first())
        assertEquals(red, pixels.last())
    }

    @Test
    fun `damaged bytes never break the reading`() {
        val whole = resource("interlaced.gif")
        val random = Random(1)
        repeat(3_000) {
            val bytes = whole.copyOf()
            repeat(1 + it % 8) { bytes[random.nextInt(bytes.size)] = random.nextInt().toByte() }
            try {
                val gif = decoder(bytes)
                var n = 0
                while (n < 20 && gif.next() != null) n++
            } catch (e: WallpaperFailure) {
                assertTrue(e.problem == WallpaperProblem.UNSUPPORTED || e.problem == WallpaperProblem.TOO_BIG)
            }
        }
    }

    @Test
    fun `a screen or a frame too large is refused before its pixels are made`() {
        val screen = GifBytes(65_000, 65_000).frame(intArrayOf(1), w = 1, h = 1).bytes()
        val frame = GifBytes(2, 2).frame(intArrayOf(1), w = 60_000, h = 60_000).bytes()
        for (bytes in listOf(screen, frame)) {
            val e = assertThrows(WallpaperFailure::class.java) { decoder(bytes).next() }
            assertEquals(WallpaperProblem.TOO_BIG, e.problem)
        }
    }

    @Test
    fun `a screen of no size takes its first frame's`() {
        val gif = GifBytes(0, 0).frame(intArrayOf(1, 2), w = 2, h = 1)
        assertArrayEquals(intArrayOf(red, green), frames(gif.bytes()).single().second)
    }
}
