package com.reau.app.card.motion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.ByteBuffer

/** GIF and animated WebP all the way into a pack; the encoder and the phone's WebP decoder are stood in for. */
class AnimationsTest {
    @get:Rule val folder = TemporaryFolder()

    /** A "JPEG" that is its own picture: width, height and pixels. */
    private val encoder = MotionEncoder { pixels, w, h, _ ->
        ByteBuffer.allocate(8 + 4 * pixels.size).apply {
            putInt(w)
            putInt(h)
            pixels.forEach(::putInt)
        }.array()
    }

    private fun run(progress: (Int) -> Unit = {}) = MotionRun(File(folder.root, "part"), MotionWatch({ false }, progress))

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
        val info = Animations.gif(file(gif.bytes()), encoder, run(said::add))!!
        assertEquals(MotionInfo("image/gif", 1, 1, 1, 1, 3, false, "gif"), info)
        val (frameMs, out) = pictures()
        assertEquals(250, frameMs)
        assertEquals(listOf(red, green, green), out.map { it.single() })
        assertEquals(said.sorted(), said)
    }

    @Test
    fun `a fast gif is kept at twelve a second`() {
        val gif = GifBytes(1, 1)
        repeat(50) { gif.frame(intArrayOf(1 + it % 2), delayCs = 2) }
        assertEquals(13, Animations.gif(file(gif.bytes()), encoder, run())!!.frames)
        assertEquals(83, pictures().first)
    }

    @Test
    fun `a long gif is cut at thirty seconds and says so`() {
        val gif = GifBytes(1, 1)
        repeat(40) { gif.frame(intArrayOf(1), delayCs = 100) }
        val info = Animations.gif(file(gif.bytes()), encoder, run())!!
        assertEquals(30, info.frames)
        assertTrue(info.cut)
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
        assertEquals(MotionInfo("image/webp", 32, 24, 32, 24, 6, false, "webp"), info)
        for (still in seen) {
            assertEquals("RIFF", String(still, 0, 4))
            assertEquals("WEBPVP8L", String(still, 8, 8))
        }
        val (frameMs, out) = pictures()
        assertEquals(100, frameMs)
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
    fun `a still webp is a photo, and a cut or damaged one never breaks the reading`() {
        assertNull(Animations.webp(resource("still.webp"), encoder, run(), webpPixels(mutableListOf())))
        val whole = resource("lossless.webp").readBytes()
        for (end in 0..whole.size) {
            Animations.webp(file(whole.copyOf(end)), encoder, run()) { _, w, h -> IntArray(w * h) }
        }
        for (i in whole.indices) {
            val bytes = whole.copyOf().also { it[i] = 0xFF.toByte() }
            runCatching { Animations.webp(file(bytes), encoder, run()) { _, w, h -> IntArray(w * h) } }
                .onFailure { assertTrue("byte $i: $it", it is com.reau.app.card.WallpaperFailure) }
        }
    }

    @Test
    fun `a half transparent colour goes over what is there`() {
        assertEquals(0xFF80007F.toInt(), Animations.over(0x80FF0000.toInt(), 0xFF0000FF.toInt()))
        assertEquals(0x80FF0000.toInt(), Animations.over(0x80FF0000.toInt(), 0))
        assertEquals(red, Animations.over(0, red))
    }
}
