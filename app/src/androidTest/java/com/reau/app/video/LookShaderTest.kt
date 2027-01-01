package com.reau.app.video

import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.media.ImageReader
import android.opengl.GLES20
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.view.Surface
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.reau.app.aa.AaHighRes
import com.reau.app.aa.AaVideo
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import kotlin.random.Random

/**
 * The look's short shader against the full filters' one it came out of, on the phone's own OpenGL: the pixels read are the same, byte by byte (the classifier sees no change), and how long
 * each takes to compile with nothing in the driver's cache. Run it on a phone:
 * `adb shell am instrument -w -e class com.reau.app.video.LookShaderTest com.reau.app.dev.test/com.reau.app.KeepAppStateRunner`
 */
@RunWith(AndroidJUnit4::class)
class LookShaderTest {
    private val thread = HandlerThread("look-shader-test").apply { start() }
    private val handler = Handler(thread.looper)

    @After
    fun tearDown() {
        thread.quitSafely()
    }

    private fun <T> onGl(block: () -> T): T {
        var result: Result<T>? = null
        val done = CountDownLatch(1)
        handler.post {
            result = runCatching(block)
            done.countDown()
        }
        assertTrue("the graphics thread did not answer", done.await(GL_WAIT_S, TimeUnit.SECONDS))
        return checkNotNull(result).getOrThrow()
    }

    /** A compositor's OpenGL with [boxSource], its input [width]×[height] wide, handed to [use] with the way to put a picture on that input. */
    private fun <T> withGl(boxSource: String, width: Int, height: Int, use: (CompositorGl, (Bitmap) -> Unit) -> T): T {
        val gl = CompositorGl(boxSource)
        val arrived = Semaphore(0)
        val input: Surface = onGl {
            gl.start()
            gl.content = AaHighRes.windowFor(width)
            gl.createInput(width, height, handler) { arrived.release() }
        }
        try {
            return use(gl) { picture ->
                arrived.drainPermits()
                val canvas = input.lockCanvas(null)
                canvas.drawBitmap(picture, 0f, 0f, null)
                input.unlockCanvasAndPost(canvas)
                assertTrue("no picture arrived", arrived.tryAcquire(10, TimeUnit.SECONDS))
                onGl { check(gl.latch()) { "latch failed" } }
            }
        } finally {
            onGl { gl.release() }
        }
    }

    /** Pictures that leave the average with every kind of fraction: noise pixel by pixel, fine stripes and a slow ramp. */
    private fun pictures(width: Int, height: Int): List<Bitmap> {
        val random = Random(30_122_026)
        val noise = IntArray(width * height) { random.nextInt() or OPAQUE }
        val stripes = IntArray(width * height) { if ((it % width) % 3 == 0 || (it / width) % 5 == 0) -1 else OPAQUE or 0x203060 }
        val ramp = IntArray(width * height) { OPAQUE or ((it % width) * 255 / width shl 16) or ((it / width) * 255 / height shl 8) or 0x40 }
        return listOf(noise, stripes, ramp).map { Bitmap.createBitmap(it, width, height, Bitmap.Config.ARGB_8888) }
    }

    private fun looks(boxSource: String, width: Int, height: Int): List<ByteArray> = withGl(boxSource, width, height) { gl, show ->
        pictures(width, height).map { picture ->
            show(picture)
            onGl { checkNotNull(gl.look()) { "no look" } }
        }
    }

    private fun assertSameLooks(width: Int, height: Int) {
        val before = looks(CompositorGl.FILTER_FRAGMENT_SOURCE, width, height)
        val now = looks(CompositorGl.BOX_FRAGMENT_SOURCE, width, height)
        before.indices.forEach { i ->
            assertTrue("picture $i read as one flat colour: nothing was compared", now[i].toSet().size > 2)
            assertArrayEquals("picture $i at ${width}x$height", before[i], now[i])
        }
    }

    @Test
    fun theLookReadsTheSameBytes() = assertSameLooks(AaVideo.WIDTH, AaVideo.HEIGHT)

    @Test
    fun theLookInHighResolutionReadsTheSameBytes() = assertSameLooks(AaHighRes.SIZE.width, AaHighRes.SIZE.height)

    /** What the high resolution draws for the dash, read back through the phone's preview, which is drawn by the same code. */
    @Test
    fun theHighResolutionPictureHasTheSameBytes() {
        val width = AaHighRes.SIZE.width
        val height = AaHighRes.SIZE.height
        fun drawn(boxSource: String): List<ByteArray> = withGl(boxSource, width, height) { gl, show ->
            val reader = ImageReader.newInstance(DashGlass.FRAME_W, DashGlass.FRAME_H, PixelFormat.RGBA_8888, 2)
            val image = Semaphore(0)
            reader.setOnImageAvailableListener({ image.release() }, handler)
            try {
                onGl { gl.attachPreview(reader.surface) }
                pictures(width, height).map { picture ->
                    show(picture)
                    val whole = RectPx(0, 0, DashGlass.FRAME_W, DashGlass.FRAME_H)
                    onGl {
                        check(gl.drawPreview(whole.w, whole.h, whole)) { "not drawn" }
                        // Some phones hand the picture over while it is still being drawn, and what the buffer had before was read.
                        GLES20.glFinish()
                    }
                    assertTrue("no frame came out", image.tryAcquire(10, TimeUnit.SECONDS))
                    checkNotNull(reader.acquireLatestImage()).use { frame ->
                        val buffer = frame.planes[0].buffer
                        ByteArray(buffer.remaining()).also { buffer.get(it) }
                    }
                }
            } finally {
                onGl { gl.detachPreview() }
                reader.close()
            }
        }
        val before = drawn(CompositorGl.FILTER_FRAGMENT_SOURCE)
        val now = drawn(CompositorGl.BOX_FRAGMENT_SOURCE)
        before.indices.forEach { i -> assertArrayEquals("picture $i", before[i], now[i]) }
    }

    /** [source] made new to the driver's cache: a uniform of its own name, added to the colour and left at zero. */
    private fun cold(source: String, name: String): String {
        val made = source
            .replace("uniform vec2 uDestStep;", "uniform vec2 uDestStep;\nuniform float $name;")
            .replace("clamp(c.rgb, 0.0, 1.0)", "clamp(c.rgb + $name, 0.0, 1.0)")
        check(Regex(name).findAll(made).count() == 2) { "the shader changed and this no longer makes it new" }
        return made
    }

    /** The first look with a shader nobody compiled before: compile, link, draw and read. */
    private fun firstLookMs(source: String): Long = withGl(source, AaVideo.WIDTH, AaVideo.HEIGHT) { gl, show ->
        show(pictures(AaVideo.WIDTH, AaVideo.HEIGHT).first())
        onGl {
            val start = System.nanoTime()
            checkNotNull(gl.look()) { "no look" }
            (System.nanoTime() - start) / NS_PER_MS
        }
    }

    @Test
    fun theShortShaderCompilesInUnderASecondWithAnEmptyCache() {
        val nonce = System.nanoTime()
        // The short one first, so that the long compile cannot be in its way.
        val now = firstLookMs(cold(CompositorGl.BOX_FRAGMENT_SOURCE, "uColdBox$nonce"))
        val before = firstLookMs(cold(CompositorGl.FILTER_FRAGMENT_SOURCE, "uColdFull$nonce"))
        val said = "first look with an empty cache: short shader $now ms, full filters' shader $before ms"
        Log.i("LookShaderTest", said)
        InstrumentationRegistry.getInstrumentation().sendStatus(0, Bundle().apply { putString("stream", "\n$said\n") })
        assertTrue(said, now < LIMIT_MS)
    }

    private companion object {
        const val GL_WAIT_S = 120L
        const val NS_PER_MS = 1_000_000L
        const val OPAQUE = 0xFF shl 24
        const val LIMIT_MS = 1_000L
    }
}
