package com.reau.app.video

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

/** What the phone's preview draws: the whole picture as always in the dash's mode, and only the usable rectangle, grown from the centre to fill the surface, when a mode asks for it. */
class CompositorPreviewDrawTest {
    @Test
    fun `with no content it is exactly the whole picture in the viewport of before, whatever the sizes`() {
        for ((src, canvas) in listOf((800 to 480) to (1080 to 1920), (800 to 480) to (2400 to 1080), (720 to 1280) to (1080 to 2320), (800 to 480) to (0 to 0))) {
            val draw = CompositorMath.previewDraw(src.first, src.second, canvas.first, canvas.second)
            assertEquals(CompositorMath.previewViewport(src.first, src.second, canvas.first, canvas.second), draw.viewport)
            assertEquals(CompositorMath.TexWindow(0f, 0f, 1f, 1f), draw.window)
            assertSame(CompositorMath.WHOLE_WINDOW, draw.window)
            assertEquals(CompositorMath.previewDraw(src.first, src.second, canvas.first, canvas.second, null), draw)
        }
    }

    @Test
    fun `with the usable rectangle the window is that rectangle and it fills the surface from the centre`() {
        // 720x1280 frame, margin 124 on the width, centred: usable 596x1280 at x = 62; the surface is 1080x2320, the area the margin was made for.
        val draw = CompositorMath.previewDraw(720, 1280, 1080, 2320, RectPx(62, 0, 596, 1280))
        assertEquals(62f / 720, draw.window.offsetU, 1e-6f)
        assertEquals(0f, draw.window.offsetV, 1e-6f)
        assertEquals(596f / 720, draw.window.scaleU, 1e-6f)
        assertEquals(1f, draw.window.scaleV, 1e-6f)
        assertEquals("the surface is filled but a pixel or two of rounding", RectPx(0, 0, 1080, 2319), draw.viewport.copy(y = 0))
    }

    @Test
    fun `a surface of another shape gets the rectangle as big as fits, centred, never stretched`() {
        val tall = CompositorMath.previewDraw(720, 1280, 1080, 2600, RectPx(62, 0, 596, 1280))
        assertEquals(1080, tall.viewport.w)
        assertEquals((2600 - tall.viewport.h) / 2, tall.viewport.y)
        val wide = CompositorMath.previewDraw(720, 1280, 1200, 2320, RectPx(62, 0, 596, 1280))
        assertEquals(2320, wide.viewport.h)
        assertEquals((1200 - wide.viewport.w) / 2, wide.viewport.x)
    }

    @Test
    fun `on its side the margin is on the height and the window is cut at the top and the bottom equally`() {
        val draw = CompositorMath.previewDraw(1280, 720, 2320, 1080, RectPx(0, 62, 1280, 596))
        assertEquals(0f, draw.window.offsetU, 1e-6f)
        assertEquals("rows are counted from the bottom: 62 rows below the window as above it", 62f / 720, draw.window.offsetV, 1e-6f)
        assertEquals(1f, draw.window.scaleU, 1e-6f)
        assertEquals(596f / 720, draw.window.scaleV, 1e-6f)
    }
}
