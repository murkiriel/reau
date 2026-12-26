package com.reau.app.aa

import com.reau.app.aa.proto.Control
import com.reau.app.settings.REauSettings
import com.reau.app.video.AaMargins
import com.reau.app.video.BarFrames
import com.reau.app.video.BarLook
import com.reau.app.video.CompositorMath
import com.reau.app.video.RectPx
import com.reau.app.video.ScreenNet
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.floor

class AaHighResTest {
    private fun response(config: AaConfig) = ServiceDiscoveryResponse(config).parse(Control.ServiceDiscoveryResponse.newBuilder()).build()

    private fun video(config: AaConfig) = response(config).servicesList.first { it.id == Channel.ID_VID }.mediaSinkService.getVideoConfigs(0)

    private fun screen(config: AaConfig) = response(config).servicesList.first { it.id == Channel.ID_INP }.inputSourceService.touchscreen

    private val dash = AaConfig(density = 180, touch = true)

    @Test
    fun `off, what is told is the settings' own, the same object and the bytes of before`() {
        assertSame(dash, AaHighRes.wire(dash))
        assertFalse(AaConfig().highRes)
        val v = video(dash)
        assertEquals(codecResolutionOf(AaVideoSize.LANDSCAPE_800X480), v.codecResolution)
        assertEquals(listOf(0, 0, 180), listOf(v.marginWidth, v.marginHeight, v.density))
        assertEquals(listOf(800, 480), screen(dash).let { listOf(it.width, it.height) })
    }

    @Test
    fun `on, the frame is 1280x720 with 80 of margin and the density one and a half times, and the touch screen is the frame`() {
        val on = dash.copy(highRes = true)
        val v = video(on)
        assertEquals(codecResolutionOf(AaVideoSize.LANDSCAPE_1280X720), v.codecResolution)
        assertEquals(listOf(80, 0, 270), listOf(v.marginWidth, v.marginHeight, v.density))
        assertEquals(listOf(1280, 720), screen(on).let { listOf(it.width, it.height) })
        val same = dash.copy(video = AaVideoSize.LANDSCAPE_1280X720, margins = AaMargins(80, 0), density = 270)
        assertArrayEquals(response(same).toByteArray(), response(on).toByteArray())
        for ((density, told) in listOf(200 to 300, 220 to 330)) assertEquals(told, video(on.copy(density = density)).density)
    }

    @Test
    fun `the rider's own margins go one and a half times, added to the 80`() {
        val v = video(dash.copy(margins = AaMargins(40, 20), highRes = true))
        assertEquals(listOf(140, 30), listOf(v.marginWidth, v.marginHeight))
        // The usable area of the frame is 1.5 times the one of the settings, wherever the margin put it.
        val logical = AaMargins(40, 20).contentRect(800, 480)
        val physical = AaMargins(140, 30).contentRect(1280, 720)
        assertEquals(RectPx(AaHighRes.LEFT + logical.x * 3 / 2, logical.y * 3 / 2, logical.w * 3 / 2, logical.h * 3 / 2), physical)
    }

    @Test
    fun `wiring twice changes nothing more`() {
        val once = AaHighRes.wire(dash.copy(highRes = true))
        assertSame(once, AaHighRes.wire(once))
    }

    @Test
    fun `the 800x480 sits centred in the frame, 1,5 times as large`() {
        assertEquals(RectPx(40, 0, 1200, 720), AaHighRes.content)
        assertEquals(AaMargins(AaHighRes.MARGIN_W, 0).contentRect(1280, 720), AaHighRes.content)
        assertNull(AaHighRes.windowFor(800))
        assertEquals(CompositorMath.texWindow(AaHighRes.content, 1280, 720), AaHighRes.windowFor(1280))
    }

    @Test
    fun `a touch at each corner goes to the corner of Android Auto's usable area, and off it goes as it is`() {
        val corners = listOf(0 to 0, 799 to 0, 0 to 479, 799 to 479)
        val high = listOf(0 to 0, 1198 to 0, 0 to 718, 1198 to 718)
        for ((at, told) in corners.zip(high)) {
            assertEquals(told, AaHighRes.touch(true, at.first) to AaHighRes.touch(true, at.second))
            assertEquals(at, AaHighRes.touch(false, at.first) to AaHighRes.touch(false, at.second))
            // And back: the point told is inside the usable area and lands on the point of the settings.
            assertTrue(told.first < AaHighRes.content.w && told.second < AaHighRes.content.h)
            assertEquals(at, (told.first * 2 + 2) / 3 to (told.second * 2 + 2) / 3)
        }
    }

    /** The compositor's vertex shader, in numbers: where the point ([u], [v]) of the 800×480 (0 to 1, rows from the bottom) is in the frame's texture. */
    private fun inFrame(window: CompositorMath.TexWindow, u: Float, v: Float): Pair<Float, Float> {
        val content = checkNotNull(AaHighRes.windowFor(1280))
        val x = window.offsetU + u * window.scaleU
        val y = window.offsetV + v * window.scaleV
        return content.offsetU + x * content.scaleU to content.offsetV + y * content.scaleV
    }

    @Test
    fun `every crop of the settings takes the same area of the scene in both resolutions`() {
        val settings = listOf(
            REauSettings(), REauSettings(cropPercent = 60, cropX = 100, cropY = 0), REauSettings(moveX = 40, moveY = -30, zoom = 130),
        )
        for (s in settings) {
            val source = s.mapping.source
            val window = CompositorMath.texWindow(source, 800, 480)
            val expected = CompositorMath.texWindow(RectPx(40 + source.x * 3 / 2, source.y * 3 / 2, source.w * 3 / 2, source.h * 3 / 2), 1280, 720)
            for ((u, v) in listOf(0f to 0f, 1f to 0f, 0f to 1f, 1f to 1f)) {
                val (x, y) = inFrame(window, u, v)
                // Within the pixel or two that halves of odd numbers make.
                assertEquals("$source", expected.offsetU + u * expected.scaleU, x, 2f / 1280)
                assertEquals("$source", expected.offsetV + v * expected.scaleV, y, 2f / 720)
            }
        }
    }

    @Test
    fun `the touch goes to Android Auto scaled in a session of high resolution, and as it is in the others`() {
        fun sent(highRes: Boolean): Pair<Int, Int> {
            var message: AapMessage? = null
            AaInput({ message = it }, clockUs = { 0 }, log = {}, touchClockUs = { 0 }, highRes = highRes).sendTouch(PhoneTouch.Action.DOWN, 799, 479)
            val bytes = checkNotNull(message)
            val report = com.reau.app.aa.proto.Input.InputReport.parseFrom(bytes.data.copyOfRange(bytes.dataOffset, bytes.size))
            return report.touchEvent.getPointerData(0).let { it.x to it.y }
        }
        assertEquals(1198 to 718, sent(true))
        assertEquals(799 to 479, sent(false))
    }

    // ── the same scene in both resolutions ────────────────────────────────────────────────────────────────

    /** The average of the picture over [x0, x1) × [y0, y1) (fractions of pixels counted by their share), RGBA. */
    private fun average(rgba: ByteArray, width: Int, height: Int, x0: Double, y0: Double, x1: Double, y1: Double): IntArray {
        val sum = DoubleArray(4)
        var area = 0.0
        var y = floor(y0).toInt()
        while (y < y1 && y < height) {
            var x = floor(x0).toInt()
            while (x < x1 && x < width) {
                val share = (minOf(x + 1.0, x1) - maxOf(x.toDouble(), x0)) * (minOf(y + 1.0, y1) - maxOf(y.toDouble(), y0))
                for (c in 0..3) sum[c] += share * (rgba[(y * width + x) * 4 + c].toInt() and 0xFF)
                area += share
                x++
            }
            y++
        }
        return IntArray(4) { Math.round(sum[it] / area).toInt() }
    }

    private fun shrink(rgba: ByteArray, width: Int, height: Int, from: RectPx, toW: Int, toH: Int): ByteArray {
        val out = ByteArray(toW * toH * 4)
        val stepX = from.w.toDouble() / toW
        val stepY = from.h.toDouble() / toH
        for (y in 0 until toH) {
            for (x in 0 until toW) {
                val x0 = from.x + x * stepX
                val y0 = from.y + y * stepY
                val c = average(rgba, width, height, x0, y0, x0 + stepX, y0 + stepY)
                for (i in 0..3) out[(y * toW + x) * 4 + i] = c[i].toByte()
            }
        }
        return out
    }

    /** A 64×40 bar frame drawn large: [scale] pixels for one of the 800×480, at [left] in a frame of [width]×[height], the rest black. */
    private fun scene(cells: ByteArray, width: Int, height: Int, left: Int, scale: Double): ByteArray {
        val out = ByteArray(width * height * 4)
        for (y in 0 until height) {
            for (x in 0 until width) {
                val lx = (x + 0.5 - left) / scale
                val ly = (y + 0.5) / scale
                val inside = lx >= 0 && lx < 800 && ly < 480
                val at = if (inside) ((ly * 40 / 480).toInt() * 64 + (lx * 64 / 800).toInt()) * 4 else -1
                for (c in 0..2) out[(y * width + x) * 4 + c] = if (inside) cells[at + c] else 0
                out[(y * width + x) * 4 + 3] = -1
            }
        }
        return out
    }

    @Test
    fun `the side bar and the nets read the same from the frame in high resolution as from the 800x480`() {
        for (cells in listOf(BarFrames.frame(BarFrames.DAY_MAP), BarFrames.frame(BarFrames.DAY_APP), BarFrames.frame(BarFrames.NIGHT_APP, star = BarFrames.NIGHT_STAR))) {
            val small = shrink(scene(cells, 800, 480, 0, 1.0), 800, 480, RectPx(0, 0, 800, 480), 64, 40)
            // As the compositor does it: the usable area averaged to 800×480, then read as always.
            val area = shrink(scene(cells, 1280, 720, AaHighRes.LEFT, 1.5), 1280, 720, AaHighRes.content, 800, 480)
            val big = shrink(area, 800, 480, RectPx(0, 0, 800, 480), 64, 40)
            val worst = small.indices.maxOf { abs((small[it].toInt() and 0xFF) - (big[it].toInt() and 0xFF)) }
            assertTrue("cells differ by $worst", worst <= 12)
            val read = { rgba: ByteArray -> BarLook.Result().let { r -> BarLook.read(rgba, 64, 40, r) to r.atRight } }
            assertEquals(read(small), read(big))
            for (net in listOf(ScreenNet::classify, com.reau.app.video.ScreenNetBar::classify)) {
                val a = ScreenNet.Result()
                val b = ScreenNet.Result()
                net(small, 64, 40, a)
                net(big, 64, 40, b)
                assertEquals(a.best, b.best)
            }
        }
    }
}
