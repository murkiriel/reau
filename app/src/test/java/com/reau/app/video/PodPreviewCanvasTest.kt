package com.reau.app.video

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The pod's full screen never cuts Android Auto's usable rectangle (seen on a phone: at each opening the surface went 1080x2295, 1080x2190, 1080x2295 within 100 ms, and at 90 degrees 2295x1080,
 * 2295x975, 2295x1080; the picture stayed laid out for the size it was told and was cut at the bottom, where Android Auto's row of icons is). The cases are the log's: upright, the frame 1088x1920 with the usable
 * 904x1920 at x 88; and at 90 degrees, 1920x1088 with the usable 1920x904 at y 88.
 */
class PodPreviewCanvasTest {
    private val upright = RectPx(88, 0, 904, 1920)
    private val sideways = RectPx(0, 88, 1920, 904)

    /** What the preview drew before: for the size the surface was TOLD, whatever its buffer was. */
    private fun drawnBefore(told: Pair<Int, Int>, content: RectPx, frameW: Int, frameH: Int) =
        CompositorMath.previewDraw(frameW, frameH, told.first, told.second, content).viewport

    private fun drawnNow(told: Pair<Int, Int>, real: Pair<Int, Int>?, content: RectPx, frameW: Int, frameH: Int): RectPx {
        val canvas = CompositorMath.previewCanvas(told.first, told.second, real, withContent = true)
        return CompositorMath.previewDraw(frameW, frameH, canvas.first, canvas.second, content).viewport
    }

    private fun within(v: RectPx, size: Pair<Int, Int>) = v.x >= 0 && v.y >= 0 && v.right <= size.first && v.bottom <= size.second

    @Test
    fun `told 2295 while the buffer is 2190 - the old canvas outgrew the buffer and cut the bottom, the real one fits the whole usable rectangle`() {
        val told = 1080 to 2295
        val real = 1080 to 2190
        val before = drawnBefore(told, upright, 1088, 1920)
        assertFalse("before: the picture was laid out for the told size and went past the buffer ($before)", within(before, real))
        val now = drawnNow(told, real, upright, 1088, 1920)
        assertTrue("the picture lies inside the buffer ($now)", within(now, real))
        assertEquals("and it is the whole usable rectangle, of its own shape", 904.0 / 1920, now.w.toDouble() / now.h, 0.002)
    }

    @Test
    fun `at 90 degrees told 2295x1080 while the buffer is 2295x975 the whole usable rectangle lies inside the buffer too`() {
        val real = 2295 to 975
        val before = drawnBefore(2295 to 1080, sideways, 1920, 1088)
        assertFalse("before: cut at 975 ($before)", within(before, real))
        val now = drawnNow(2295 to 1080, real, sideways, 1920, 1088)
        assertTrue("$now", within(now, real))
        assertEquals(1920.0 / 904, now.w.toDouble() / now.h, 0.002)
    }

    @Test
    fun `the surfaces of the log, in any order they come, never cut the usable rectangle`() {
        val uprightSizes = listOf(1080 to 2295, 1080 to 2190, 1054 to 2150, 975 to 2400, 975 to 2295)
        for (told in uprightSizes) for (real in uprightSizes) {
            val v = drawnNow(told, real, upright, 1088, 1920)
            assertTrue("upright told $told real $real: $v", within(v, real))
            assertEquals("upright told $told real $real", 904.0 / 1920, v.w.toDouble() / v.h, 0.002)
        }
        val sidewaysSizes = listOf(2295 to 1080, 2295 to 975, 2250 to 1050, 2190 to 1080, 2400 to 975)
        for (told in sidewaysSizes) for (real in sidewaysSizes) {
            val v = drawnNow(told, real, sideways, 1920, 1088)
            assertTrue("90 degrees told $told real $real: $v", within(v, real))
            assertEquals("90 degrees told $told real $real", 1920.0 / 904, v.w.toDouble() / v.h, 0.002)
        }
    }

    @Test
    fun `the plan's own area is drawn whole and edge to edge when the buffer is what the plan was made for`() {
        val v = drawnNow(1080 to 2295, 1080 to 2295, upright, 1088, 1920)
        assertEquals(1080, v.w)
        assertTrue("the whole height but for rounding: ${v.h}", v.h in 2293..2295)
        assertEquals(0, v.x)
        assertTrue(v.y in 0..1)
    }

    @Test
    fun `the buffer's size counts only for a picture with a usable rectangle, and only when it is known`() {
        assertEquals(1080 to 2295, CompositorMath.previewCanvas(1080, 2295, 1054 to 2150, withContent = false))
        assertEquals("the dash's preview is as it always was", 800 to 480, CompositorMath.previewCanvas(800, 480, 1 to 1, withContent = false))
        assertEquals(1080 to 2295, CompositorMath.previewCanvas(1080, 2295, null, withContent = true))
        assertEquals(1080 to 2295, CompositorMath.previewCanvas(1080, 2295, 0 to 100, withContent = true))
        assertEquals(1080 to 2295, CompositorMath.previewCanvas(1080, 2295, 100 to 0, withContent = true))
        assertEquals(1054 to 2150, CompositorMath.previewCanvas(1080, 2295, 1054 to 2150, withContent = true))
    }

    @Test
    fun `the dash's preview never asks the surface for its size, and is what it always was`() {
        var asked = 0
        val probe = { asked++; 1054 to 2150 }
        val dash = CompositorMath.previewLayout(800 to 480, 800 to 480, null, probe)
        assertEquals("the probe was never asked", 0, asked)
        assertEquals(800 to 480, dash.canvasW to dash.canvasH)
        assertEquals(CompositorMath.previewDraw(800, 480, 800, 480, null), dash.draw)
        // The dash's preview is the same whatever the buffer says.
        assertEquals(dash, CompositorMath.previewLayout(800 to 480, 800 to 480, null) { 1 to 1 })
        assertEquals(0, asked)
    }

    @Test
    fun `a picture with a usable rectangle asks the surface once at each layout and is drawn for what it answers`() {
        var asked = 0
        val layout = CompositorMath.previewLayout(1088 to 1920, 1080 to 2295, upright) { asked++; 1080 to 2190 }
        assertEquals(1, asked)
        assertEquals(1080 to 2190, layout.canvasW to layout.canvasH)
        assertTrue(within(layout.draw.viewport, 1080 to 2190))
        // An answer that is none: the told size.
        val told = CompositorMath.previewLayout(1088 to 1920, 1080 to 2295, upright) { null }
        assertEquals(1080 to 2295, told.canvasW to told.canvasH)
    }

    @Test
    fun `the compositor keeps the dash's drawing to the letter and gives the rest to the layout, saying the real size once after each change`() {
        val compositor = File("src/main/java/com/reau/app/video/DashCompositor.kt").readText()
        assertTrue("val content = previewContent\n            if (content == null) {" in compositor)
        assertTrue(
            "the dash's drawing is the code of before",
            "val draw = CompositorMath.previewDraw(sourceW, sourceH, previewW, previewH, previewContent)\n                gl.drawPreview(previewW, previewH, draw.viewport, draw.window)\n            } else {" in compositor,
        )
        assertTrue("contentPreview.draw(sourceW to sourceH, previewW to previewH, content)" in compositor)
        assertTrue("a new surface says its real size again", "previewActive = true\n            contentPreview.newSurface()" in compositor)
        val preview = File("src/main/java/com/reau/app/video/ContentPreview.kt").readText()
        assertTrue("CompositorMath.previewLayout(source, told, content) { gl.previewSize().also { real = it } }" in preview)
        assertTrue("gl.drawPreview(layout.canvasW, layout.canvasH, layout.draw.viewport, layout.draw.window)" in preview)
        assertTrue("if (it != lastReal) {" in preview && "the preview's surface is really" in preview)
        assertEquals("nothing of the pod is named in the compositor", 0, Regex("(?i)pod").findAll(compositor.replace("podcast", "")).count())
        val gl = File("src/main/java/com/reau/app/video/CompositorGl.kt").readText()
        assertTrue("EGL14.eglQuerySurface(eglDisplay, previewSurface, EGL14.EGL_WIDTH, w, 0)" in gl && "EGL14.eglQuerySurface(eglDisplay, previewSurface, EGL14.EGL_HEIGHT, h, 0)" in gl)
        assertTrue("the buffer is read with the surface current", "if (!hasPreview || !EGL14.eglMakeCurrent(eglDisplay, previewSurface, previewSurface, eglContext)) return null" in gl)
    }
}
