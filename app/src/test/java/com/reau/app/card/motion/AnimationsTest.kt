package com.reau.app.card.motion

import com.reau.app.card.WallpaperFailure
import com.reau.app.card.WallpaperProblem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.util.zip.CRC32
import java.util.zip.InflaterInputStream

/** GIF, animated WebP and animated PNG all the way into a pack; the encoder and the phone's decoder of still pictures are stood in for. */
class AnimationsTest {
    @get:Rule val folder = TemporaryFolder()

    /** A "JPEG" that is its own picture: width, height and pixels. */
    private val encoder = MotionEncoder { pixels, w, h ->
        val bytes = ByteBuffer.allocate(8 + 4 * pixels.size).apply {
            putInt(w)
            putInt(h)
            pixels.forEach(::putInt)
        }.array()
        MotionPicture(bytes, w, h)
    }

    private fun run(cut: MotionCut = MotionCut(), progress: (Int) -> Unit = {}) = MotionRun(File(folder.root, "part"), MotionWatch({ false }, progress), cut)

    private fun pictures(): Pair<Int, List<IntArray>> = MotionPack.Reader(File(folder.root, "part")).use { r ->
        r.frameMs to (0 until r.count).map { i ->
            val data = ByteBuffer.wrap(r.jpeg(i))
            IntArray(data.int * data.int) { data.int }
        }
    }

    private fun file(bytes: ByteArray) = folder.newFile().apply { writeBytes(bytes) }

    private fun resource(name: String) = file(checkNotNull(javaClass.getResourceAsStream("/motion/$name")).use { it.readBytes() })

    private val red = 0xFFFF0000.toInt()
    private val green = 0xFF00FF00.toInt()

    @Test
    fun `a gif keeps its own pace when it is slower than the most`() {
        val gif = GifBytes(1, 1).frame(intArrayOf(1), delayCs = 25).frame(intArrayOf(2), delayCs = 50)
        val said = mutableListOf<Int>()
        val info = Animations.gif(file(gif.bytes()), encoder, run(progress = said::add))!!
        assertEquals(MotionInfo("image/gif", 1, 1, 1, 1, 3, false, "gif"), info)
        val (frameMs, out) = pictures()
        assertEquals(250, frameMs)
        assertEquals(listOf(red, green, green), out.map { it.single() })
        assertEquals(said.sorted(), said)
    }

    @Test
    fun `a fast gif is kept at six a second`() {
        val gif = GifBytes(1, 1)
        repeat(50) { gif.frame(intArrayOf(1 + it % 2), delayCs = 2) }
        assertEquals(7, Animations.gif(file(gif.bytes()), encoder, run())!!.frames)
        assertEquals(166, pictures().first)
    }

    @Test
    fun `a long gif is cut at a minute and says so`() {
        val gif = GifBytes(1, 1)
        repeat(70) { gif.frame(intArrayOf(1), delayCs = 100) }
        val info = Animations.gif(file(gif.bytes()), encoder, run())!!
        assertEquals(60, info.frames)
        assertTrue(info.cut)
    }

    /** The colours of the pack made of the excerpt from [startMs], [lengthMs] long, of five frames of 200 ms: red, green, blue, red, green. */
    private fun excerpt(startMs: Long, lengthMs: Long, delays: List<Int> = List(5) { 20 }): Pair<MotionInfo?, List<Int>> {
        val gif = GifBytes(1, 1)
        delays.forEachIndexed { i, delay -> gif.frame(intArrayOf(1 + i % 3), delayCs = delay) }
        val info = Animations.gif(file(gif.bytes()), encoder, run(MotionCut(startMs, lengthMs)))
        return info to if (info == null) emptyList() else pictures().second.map { it.single() }
    }

    private val blue = 0xFF0000FF.toInt()

    @Test
    fun `an excerpt from the middle starts with the frame on the screen at its start`() {
        val (info, colours) = excerpt(200, 400)
        assertEquals(listOf(green, blue), colours)
        assertTrue(info!!.cut)
        // From the middle of a frame: it is on the screen at the start, and the next one at the instant after.
        assertEquals(listOf(green, blue), excerpt(300, 400).second)
    }

    @Test
    fun `an excerpt past the end is shortened, and a whole one is not called cut`() {
        assertEquals(listOf(red, green), excerpt(600, 60_000).second)
        val (info, colours) = excerpt(0, 60_000)
        assertEquals(listOf(red, green, blue, red, green), colours)
        assertFalse(info!!.cut)
        assertFalse("to the very end", excerpt(0, 1_000).first!!.cut)
        assertTrue("one frame short", excerpt(0, 800).first!!.cut)
    }

    @Test
    fun `an excerpt of a single frame is still a moving picture`() {
        assertEquals(listOf(red, red), excerpt(0, 200).second)
        assertEquals("the change in the middle of it is seen", listOf(red, green), excerpt(100, 200).second)
    }

    @Test
    fun `an excerpt too short for two pictures keeps nothing, and one that starts past the end is refused`() {
        assertNull(excerpt(0, 80).first)
        assertNull(excerpt(0, 0).first)
        for (start in listOf(1_000L, Long.MAX_VALUE)) {
            assertThrows(WallpaperFailure::class.java) { excerpt(start, 400) }
        }
    }

    @Test
    fun `frames of unequal times take the step of the shortest one inside the excerpt`() {
        val delays = listOf(10, 50, 30, 20, 40)
        val (_, colours) = excerpt(100, 800, delays)
        // 100 to 900 ms: green (to 600), blue (to 900), 300 ms being the shortest of the two.
        assertEquals(listOf(green, green, blue), colours)
        assertEquals(300, pictures().first)
        assertEquals("the whole of it: the first frame's 100 ms is under the least step", 166, excerpt(0, 60_000, delays).let { pictures().first })
    }

    @Test
    fun `the info has the size the encoder gave, and the source's own`() {
        val gif = GifBytes(2, 1).frame(intArrayOf(1, 2)).frame(intArrayOf(2, 1))
        val info = Animations.gif(file(gif.bytes()), { _, _, _ -> MotionPicture(byteArrayOf(1), 528, 304) }, run())!!
        assertEquals(listOf(2, 1, 528, 304), listOf(info.width, info.height, info.keptW, info.keptH))
    }

    @Test
    fun `a screen composes on to the instant asked, and stays on the last frame past the end`() {
        val gif = GifBytes(1, 1).frame(intArrayOf(1), delayCs = 20).frame(intArrayOf(2), delayCs = 20).bytes()
        Animations.gifScreen(file(gif)).use { screen ->
            assertEquals(0L to 200L, Animations.advance(screen, 0L to 0L, 0))
            assertEquals(red, screen.canvas.single())
            assertEquals(200L to 400L, Animations.advance(screen, 0L to 200L, 200))
            assertEquals(green, screen.canvas.single())
            assertEquals(200L to 400L, Animations.advance(screen, 200L to 400L, 9_000))
            assertEquals(green, screen.canvas.single())
        }
    }

    @Test
    fun `a gif of one frame is a photo`() {
        assertNull(Animations.gif(file(GifBytes(2, 2).frame(IntArray(4) { 1 }).bytes()), encoder, run()))
        assertEquals(false, File(folder.root, "part").exists())
    }

    /** Each frame the phone would decode: a colour of its own, its transparent part where the number of the pixel is even. */
    private fun webpPixels(seen: MutableList<ByteArray>) = Animations.WebpPixels { webp, w, h ->
        seen += webp
        val colour = listOf(red, green, 0xFF0000FF.toInt())[seen.size - 1]
        IntArray(w * h) { if (it % 2 == 0) 0 else colour }
    }

    @Test
    fun `a webp's frames come out as still webps, placed, blended and disposed`() {
        // The file (Pillow's): 32x24, three frames of 10x12 at x = 4, 10 and 16, y = 4; 100, 200 and 300 ms; flags 3 (dispose, no blend), 1 (dispose) and 0.
        val seen = mutableListOf<ByteArray>()
        val info = Animations.webp(resource("lossless.webp"), encoder, run(), webpPixels(seen))!!
        assertEquals(MotionInfo("image/webp", 32, 24, 32, 24, 4, false, "webp"), info)
        for (still in seen) {
            assertEquals("RIFF", String(still, 0, 4))
            assertEquals("WEBPVP8L", String(still, 8, 8))
        }
        val (frameMs, out) = pictures()
        assertEquals(166, frameMs)
        fun at(picture: Int, x: Int, y: Int) = out[picture][y * 32 + x]
        val black = 0xFF000000.toInt()
        assertEquals(red, at(0, 5, 4))
        assertEquals("transparent over black", black, at(0, 4, 4))
        assertEquals("the first one was disposed", black, at(1, 5, 4))
        assertEquals(green, at(1, 11, 4))
        assertEquals("and the second", black, at(3, 11, 4))
        assertEquals(0xFF0000FF.toInt(), at(3, 17, 4))
    }

    @Test
    fun `a webp with its transparency apart is wrapped with it`() {
        val seen = mutableListOf<ByteArray>()
        assertNotNull(Animations.webp(resource("alpha.webp"), encoder, run(), webpPixels(seen)))
        for (still in seen) {
            val text = String(still, Charsets.ISO_8859_1)
            assertTrue(text.startsWith("RIFF") && text.substring(8, 16) == "WEBPVP8X" && "ALPH" in text && "VP8 " in text)
            assertEquals(9, still[24].toInt()) // the frame's width less one
            assertEquals(11, still[27].toInt())
        }
    }

    @Test
    fun `a frame that does not blend takes the place of what is there, clear pixels and all`() {
        // The first frame stays (no disposal), and the second goes over its place without blending: the frames' flags are the last byte of their heads.
        val bytes = resource("lossless.webp").readBytes()
        val heads = (0 until bytes.size - 4).filter { String(bytes, it, 4, Charsets.ISO_8859_1) == "ANMF" }.map { it + 8 }
        bytes[heads[0] + 15] = 0
        bytes[heads[1]] = bytes[heads[0]]
        bytes[heads[1] + 15] = 2
        val pixels = Animations.WebpPixels { _, w, h -> IntArray(w * h) { if (it % 2 == 0) 0 else red } }
        val clear = Animations.WebpPixels { _, w, h -> IntArray(w * h) }
        var frame = 0
        Animations.webp(file(bytes), encoder, run()) { webp, w, h -> (if (frame++ == 0) pixels else clear).of(webp, w, h) }
        val (_, out) = pictures()
        assertEquals(red, out[0][4 * 32 + 5])
        assertEquals(0xFF000000.toInt(), out[1][4 * 32 + 5])
    }

    @Test
    fun `a placing that changes size on the way is refused`() {
        val gif = GifBytes(1, 1).frame(intArrayOf(1)).frame(intArrayOf(2))
        var side = 0
        val failure = assertThrows(WallpaperFailure::class.java) {
            Animations.gif(file(gif.bytes()), { _, _, _ -> MotionPicture(byteArrayOf(1), ++side, 1) }, run())
        }
        assertEquals(WallpaperProblem.DRAW_FAILED, failure.problem)
    }

    @Test
    fun `past its end a webp stays on its last frame, disposed or not`() {
        // The second file's three frames are all disposed.
        val pixels = Animations.WebpPixels { _, w, h -> IntArray(w * h) { red } }
        Animations.webpScreen(resource("alpha.webp"), pixels).use { screen ->
            Animations.advance(screen, 0L to 0L, 9_000)
            assertTrue(red in screen.canvas)
        }
    }

    @Test
    fun `a still webp is a photo, and a cut or damaged one never breaks the reading`() {
        assertNull(Animations.webp(resource("still.webp"), encoder, run(), webpPixels(mutableListOf())))
        val whole = resource("lossless.webp").readBytes()
        for (end in 0..whole.size) {
            Animations.webp(file(whole.copyOf(end)), encoder, run()) { _, w, h -> IntArray(w * h) }
        }
        for (i in whole.indices) {
            val bytes = whole.copyOf().also { it[i] = 0xFF.toByte() }
            runCatching { Animations.webp(file(bytes), encoder, run()) { _, w, h -> IntArray(w * h) } }
                .onFailure { assertTrue("byte $i: $it", it is WallpaperFailure) }
        }
    }

    /** The pixels of a still PNG of the kind the samples are (8 bits, four channels, no filter): what the phone would give. */
    private val pngPixels = Animations.WebpPixels { png, w, h ->
        val data = ByteArrayOutputStream()
        var at = 8
        while (at + 8 <= png.size) {
            val n = png.big(at, 4).toInt()
            val crc = CRC32().apply { update(png, at + 4, n + 4) }.value
            assertEquals("the chunk's check", crc, png.big(at + 8 + n, 4))
            if (png.fourcc(at + 4) == "IDAT") data.write(png, at + 8, n)
            if (png.fourcc(at + 4) == "IHDR") assertEquals(listOf(w.toLong(), h.toLong()), listOf(png.big(at + 8, 4), png.big(at + 12, 4)))
            at += 12 + n
        }
        val raw = InflaterInputStream(data.toByteArray().inputStream()).readBytes()
        assertEquals((w * 4 + 1) * h, raw.size)
        IntArray(w * h) {
            val i = (it / w) * (w * 4 + 1) + 1 + (it % w) * 4
            val rgba = raw.big(i, 4).toInt()
            (rgba shl 24) or (rgba ushr 8)
        }
    }

    private fun colours(picture: IntArray) = listOf(24 * 128 + 32, 24 * 128 + 96, 72 * 128 + 32, 72 * 128 + 96).map { picture[it] }

    private val white = -1
    private val magenta = 0xFFFF00FF.toInt()

    @Test
    fun `an animated png's frames are placed, blended and taken back`() {
        // quad.png: the four quarters; a 64x48 patch in the middle, clear but for a magenta rim, blended over and then taken back; the quarters turned, its area cleared after; and the
        // turned ones again, blended. Half a second each.
        val info = PngAnimation.read(resource("quad.png"), encoder, run(), pngPixels)!!
        assertEquals(MotionInfo("image/apng", 128, 96, 128, 96, 4, false, "apng"), info)
        val (frameMs, out) = pictures()
        assertEquals(500, frameMs)
        assertEquals(listOf(red, green, blue, white), colours(out[0]))
        assertEquals("the clear part leaves what is under it", listOf(red, green, blue, white), colours(out[1]))
        assertEquals("the rim", magenta, out[1][30 * 128 + 50])
        assertEquals("taken back", red, out[0][30 * 128 + 50])
        assertEquals(listOf(white, blue, green, red), colours(out[2]))
        assertEquals("taken back before the third", white, out[2][30 * 128 + 50])
        assertEquals(listOf(white, blue, green, red), colours(out[3]))
    }

    /** quad.png with the patch's disposal and blending as said, and nothing in the third frame, blended over: what the patch left is what shows there. */
    private fun afterThePatch(dispose: Int, blend: Int): List<IntArray> {
        val bytes = resource("quad.png").readBytes()
        val controls = (0 until bytes.size - 4).filter { String(bytes, it, 4, Charsets.ISO_8859_1) == "fcTL" }.map { it + 4 }
        assertEquals(4, controls.size)
        bytes[controls[1] + 24] = dispose.toByte()
        bytes[controls[1] + 25] = blend.toByte()
        bytes[controls[2] + 25] = 1
        var seen = 0
        File(folder.root, "part").delete()
        PngAnimation.read(file(bytes), encoder, run()) { png, w, h -> if (seen++ < 2) pngPixels.of(png, w, h) else IntArray(w * h) }
        return pictures().second
    }

    @Test
    fun `what a png's disposal and blending leave`() {
        val rim = 30 * 128 + 50
        val inside = 40 * 128 + 50
        val outside = 10 * 128 + 10
        val black = 0xFF000000.toInt()
        val restored = afterThePatch(dispose = 2, blend = 1)
        assertEquals(listOf(red, red, red), listOf(restored[2][rim], restored[2][inside], restored[2][outside]))
        val cleared = afterThePatch(dispose = 1, blend = 1)
        assertEquals(listOf(black, black, red), listOf(cleared[2][rim], cleared[2][inside], cleared[2][outside]))
        val kept = afterThePatch(dispose = 0, blend = 1)
        assertEquals(listOf(magenta, red), listOf(kept[2][rim], kept[2][inside]))
        assertEquals("not blended, its clear part takes the place of what was there", black, afterThePatch(dispose = 2, blend = 0)[1][inside])
    }

    @Test
    fun `ffmpeg's animated png is read too`() {
        val info = PngAnimation.read(resource("ffmpeg.png"), encoder, run()) { _, w, h -> IntArray(w * h) }!!
        assertEquals(listOf(128, 96, 13), listOf(info.width, info.height, info.frames))
    }

    @Test
    fun `a still png is a photo, and a cut or damaged animation never breaks the reading`() {
        val whole = resource("quad.png").readBytes()
        val still = whole.copyOf().also { it[String(it, Charsets.ISO_8859_1).indexOf("acTL")] = 'x'.code.toByte() }
        assertNull(PngAnimation.times(file(still)))
        val blank = Animations.WebpPixels { _, w, h -> IntArray(w * h) }
        val target = folder.newFile()
        for (end in 0..whole.size) {
            target.writeBytes(whole.copyOf(end))
            PngAnimation.read(target, encoder, run(), blank)
        }
        for (i in whole.indices) {
            target.writeBytes(whole.copyOf().also { it[i] = 0xFF.toByte() })
            runCatching { PngAnimation.read(target, encoder, run(), blank) }.onFailure { assertTrue("byte $i: $it", it is WallpaperFailure) }
        }
    }

    @Test
    fun `an animated png of too large a screen is refused`() {
        val bytes = resource("quad.png").readBytes()
        ByteBuffer.wrap(bytes, 16, 8).putInt(20_000).putInt(20_000)
        val failure = assertThrows(WallpaperFailure::class.java) { PngAnimation.times(file(bytes)) }
        assertEquals(WallpaperProblem.TOO_BIG, failure.problem)
    }

    @Test
    fun `a half transparent colour goes over what is there`() {
        assertEquals(0xFF80007F.toInt(), Animations.over(0x80FF0000.toInt(), 0xFF0000FF.toInt()))
        assertEquals(0x80FF0000.toInt(), Animations.over(0x80FF0000.toInt(), 0))
        assertEquals(red, Animations.over(0, red))
    }
}
