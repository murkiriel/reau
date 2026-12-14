package com.reau.app.video

import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.hardware.HardwareBuffer
import android.media.ImageReader
import android.view.Surface
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.util.concurrent.CopyOnWriteArrayList
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The pod's full screen with a real compositor on a surface that is not the size it was told (the owner's phone, 13/12/2026: at each opening the screen's surface went 1080x2295, 1080x2190, 1080x2295 within 100 ms and
 * the picture, laid out for the size it was told, was cut at the bottom, where Android Auto's row of icons is). The surface here is an image reader's of the REAL size, so the pixels of the picture can be read.
 */
@RunWith(AndroidJUnit4::class)
class PodPreviewSurfaceSizeTest {
    private val log = CopyOnWriteArrayList<String>()
    private val compositor = DashCompositor { log += it }
    private var reader: ImageReader? = null

    @After
    fun tearDown() {
        compositor.release()
        reader?.close()
    }

    /** A frame like Android Auto's upright one: the usable 904x1920 at x 88, its first 20 rows blue and its last 20 red, the rest dark, the margins grey. */
    private fun draw(surface: Surface) {
        val canvas = surface.lockCanvas(null)
        try {
            val paint = Paint()
            canvas.drawColor(Color.rgb(60, 60, 60))
            paint.color = Color.rgb(25, 25, 25)
            canvas.drawRect(88f, 0f, 992f, 1920f, paint)
            paint.color = Color.BLUE
            canvas.drawRect(88f, 0f, 992f, 20f, paint)
            paint.color = Color.RED
            canvas.drawRect(88f, 1900f, 992f, 1920f, paint)
        } finally {
            surface.unlockCanvasAndPost(canvas)
        }
    }

    private fun picture(realW: Int, realH: Int, told: List<Pair<Int, Int>>): Pair<Int, Int> {
        val usage = HardwareBuffer.USAGE_GPU_COLOR_OUTPUT or HardwareBuffer.USAGE_CPU_READ_OFTEN
        val images = ImageReader.newInstance(realW, realH, PixelFormat.RGBA_8888, 3, usage).also { reader = it }
        assertTrue("the compositor is up: $log", compositor.start(1088, 1920) || TestPattern.startCompositor(compositor, log))
        compositor.setPreviewContent(RectPx(88, 0, 904, 1920))
        // The sizes the screen told, one after the other and at once, the last being what the screen said last.
        for ((w, h) in told) compositor.setPreview(images.surface, w, h)
        val input = checkNotNull(compositor.inputSurface)
        val end = System.currentTimeMillis() + 2_000
        while (System.currentTimeMillis() < end) {
            draw(input)
            Thread.sleep(80)
        }
        val image = checkNotNull(images.acquireLatestImage()) { "no picture reached the surface: $log" }
        image.use {
            val plane = it.planes[0]
            val buffer = plane.buffer
            fun pixel(x: Int, y: Int): Int {
                val at = y * plane.rowStride + x * plane.pixelStride
                return Color.rgb(buffer.get(at).toInt() and 0xFF, buffer.get(at + 1).toInt() and 0xFF, buffer.get(at + 2).toInt() and 0xFF)
            }
            // The picture's first rows (blue) and last rows (red) at the middle of the buffer.
            return pixel(realW / 2, 6) to pixel(realW / 2, realH - 7)
        }
    }

    private fun assertWhole(rows: Pair<Int, Int>, what: String) {
        val (top, bottom) = rows
        assertTrue("$what: the first rows of the usable rectangle are on the surface (${Integer.toHexString(top)}) $log", Color.blue(top) > 150 && Color.red(top) < 80)
        assertTrue("$what: the LAST rows of the usable rectangle are on the surface (${Integer.toHexString(bottom)}) $log", Color.red(bottom) > 150 && Color.blue(bottom) < 80)
    }

    @Test
    fun theLastRowsOfThePictureAreOnASurfaceThatIsSmallerThanTheSizeItWasToldAndAfterTheSizesThatCameQuickly() {
        assertWhole(picture(1080, 2190, listOf(1080 to 2295)), "told 2295, the buffer 2190")
    }

    @Test
    fun theLastRowsOfThePictureAreOnTheSurfaceAfterTheSizesOfTheOpening() {
        // What the phone's log said at each opening: 2295, 2190, 2295 within 100 ms, while the buffer ended up at 2190 (the last word of the screen was the old size).
        assertWhole(picture(1080, 2190, listOf(1080 to 2295, 1080 to 2190, 1080 to 2295)), "2295, 2190, 2295 and a buffer of 2190")
    }
}
