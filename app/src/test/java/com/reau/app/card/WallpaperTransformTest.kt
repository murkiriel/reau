package com.reau.app.card

import com.reau.app.video.DashGlass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.random.Random

class WallpaperTransformTest {
    // The parameters are kept to four places, which moves an edge by a few hundredths of a pixel: never a pixel centre, which is half a pixel from the edge.
    private companion object {
        const val EDGE = 0.05
    }

    /** The sizes of photos that matter: the dash's own, the ratios of the ten pictures made for it, a phone's 4:3 and 16:9, a square, a portrait, a panorama. */
    private val shapes = listOf(
        526 to 300, 1635 to 962, 1672 to 941, 1600 to 900, 2048 to 1536, 1000 to 1000, 1536 to 2048, 2048 to 600, 400 to 2048, 80 to 60,
    )

    private fun placement(w: Int, h: Int, p: WallpaperParams = WallpaperParams.DEFAULT) = WallpaperTransform.placement(p, w, h)

    @Test
    fun `the whole photo is centred, as large as the frame lets it, as the placement of the frame says`() {
        for ((w, h) in shapes) {
            val at = placement(w, h)
            val expected = PicturePlacement.inFrame(w, h)
            assertEquals("$w x $h left", expected.x.toDouble(), at.left, 1.0)
            assertEquals("$w x $h top", expected.y.toDouble(), at.top, 1.0)
            assertEquals("$w x $h width", expected.w.toDouble(), at.width, 1.0)
            assertEquals("$w x $h height", expected.h.toDouble(), at.height, 1.0)
        }
    }

    @Test
    fun `the cover fills the whole frame, and with it all that the glass shows, for every shape`() {
        for ((w, h) in shapes) {
            val params = WallpaperTransform.fitted(WallpaperParams.DEFAULT, WallpaperFit.COVER, w, h)
            val at = placement(w, h, params)
            assertTrue("$w x $h covers the frame", at.left <= EDGE && at.top <= EDGE && at.right >= 526 - EDGE && at.bottom >= 300 - EDGE)
            assertTrue("$w x $h covers the glass", WallpaperTransform.coversGlass(at))
        }
    }

    @Test
    fun `the glass's visible part reaches the four sides of the frame, so covering it is covering the frame`() {
        assertTrue(DashGlass.isVisible(263.0, 0.0))
        assertTrue(DashGlass.isVisible(0.0, 263.0))
        assertTrue(DashGlass.isVisible(526.0, 263.0))
        assertTrue(DashGlass.isVisible(263.0, 300.0))
        assertFalse("the top corners are hidden", DashGlass.isVisible(10.0, 10.0))
    }

    @Test
    fun `the height fits the photo to 300 px, the cover or the whole photo, whichever is the taller one`() {
        for ((w, h) in shapes) {
            val at = placement(w, h, WallpaperTransform.fitted(WallpaperParams.DEFAULT, WallpaperFit.HEIGHT, w, h))
            assertEquals("$w x $h", 300.0, at.height, EDGE)
        }
        // A photo wider than the frame: the height is the cover (the width is cut); a taller one: it is the whole photo, black on the sides.
        assertEquals(WallpaperFit.COVER, WallpaperTransform.fitOf(WallpaperTransform.fitted(WallpaperParams.DEFAULT, WallpaperFit.HEIGHT, 1600, 900), 1600, 900))
        assertEquals(WallpaperFit.WHOLE, WallpaperTransform.fitOf(WallpaperTransform.fitted(WallpaperParams.DEFAULT, WallpaperFit.HEIGHT, 1000, 1000), 1000, 1000))
    }

    @Test
    fun `the whole photo of the ratio of the pictures made for the dash leaves 2 px above and below, and the cover cuts 3 and a half at each side`() {
        val whole = placement(1672, 941)
        assertEquals("above and below the whole photo", 2.0, (300 - whole.height) / 2, 0.1)
        val cover = placement(1672, 941, WallpaperTransform.fitted(WallpaperParams.DEFAULT, WallpaperFit.COVER, 1672, 941))
        assertEquals("cut at each side by the cover", 3.5, -cover.left, 0.1)
        assertFalse("the whole photo does leave its edge on the glass", WallpaperTransform.coversGlass(whole))
        assertTrue(WallpaperTransform.coversGlass(cover))
    }

    @Test
    fun `no limit is ever left behind by a pinch or a drag, whatever the photo`() {
        val random = Random(7)
        for ((w, h) in shapes) {
            var p = WallpaperParams.DEFAULT
            repeat(300) {
                p = if (random.nextBoolean()) {
                    WallpaperTransform.pannedBy(p, w, h, random.nextDouble(-400.0, 400.0), random.nextDouble(-400.0, 400.0))
                } else {
                    WallpaperTransform.zoomedAround(p, w, h, random.nextDouble(0.5, 2.0), random.nextDouble(0.0, 526.0), random.nextDouble(0.0, 300.0))
                }
                val at = WallpaperTransform.placement(p, w, h)
                if (at.width >= 526 - EDGE && at.height >= 300 - EDGE) {
                    assertTrue("$w x $h: the photo covers the frame", at.left <= EDGE && at.top <= EDGE && at.right >= 526 - EDGE && at.bottom >= 300 - EDGE)
                    assertTrue("$w x $h: no hole on the glass", WallpaperTransform.coversGlass(at))
                } else {
                    // The photo is smaller than the frame on an axis: it stays centred on that axis, and no edge crosses the middle of the frame.
                    if (at.width < 526) assertEquals("$w x $h centred across", (526 - at.width) / 2, at.left, 1e-6)
                    if (at.height < 300) assertEquals("$w x $h centred down", (300 - at.height) / 2, at.top, 1e-6)
                }
                assertTrue("$w x $h: the zoom stays in its range", p.zoom >= 1.0 - 1e-9 && p.zoom <= WallpaperTransform.maxZoom(w, h) + 1e-9)
            }
        }
    }

    @Test
    fun `a photo that fills the frame cannot be dragged past its edge, either way`() {
        val (w, h) = 2048 to 1536
        val zoomed = WallpaperTransform.fitted(WallpaperParams.DEFAULT, WallpaperFit.COVER, w, h)
        val farRight = WallpaperTransform.placement(WallpaperTransform.pannedBy(zoomed, w, h, 5000.0, 5000.0), w, h)
        assertEquals(0.0, farRight.left, 1e-6)
        assertEquals(0.0, farRight.top, 1e-6)
        val farLeft = WallpaperTransform.placement(WallpaperTransform.pannedBy(zoomed, w, h, -5000.0, -5000.0), w, h)
        assertEquals(526.0, farLeft.right, 1e-6)
        assertEquals(300.0, farLeft.bottom, 1e-6)
    }

    @Test
    fun `the zoom stops at the whole photo and at a pixel of the photo to a pixel of the frame`() {
        val (w, h) = 2048 to 1152
        val out = WallpaperTransform.zoomedAround(WallpaperParams.DEFAULT, w, h, 0.1, 263.0, 150.0)
        assertEquals(1.0, out.zoom, 1e-9)
        val far = WallpaperTransform.zoomedAround(WallpaperParams.DEFAULT, w, h, 1e6, 263.0, 150.0)
        val scale = WallpaperTransform.placement(far, w, h).scale
        assertEquals("a photo pixel is a frame pixel at most", 1.0, scale, 1e-4)
        // A photo as small as the frame itself has room for twice the frame.
        assertEquals(2.0, WallpaperTransform.maxZoom(526, 300), 1e-9)
    }

    @Test
    fun `a pinch keeps the point of the photo under the fingers where it was`() {
        val (w, h) = 2048 to 1536
        // Zoomed and moved, so that the photo's corner is neither at the frame's corner nor centred: both axes have an offset to keep.
        val zoomed = WallpaperTransform.zoomedAround(WallpaperTransform.fitted(WallpaperParams.DEFAULT, WallpaperFit.COVER, w, h), w, h, 2.0, 263.0, 150.0)
        val start = WallpaperTransform.pannedBy(zoomed, w, h, 90.0, 40.0)
        val before = WallpaperTransform.placement(start, w, h)
        assertTrue("the photo's corner is off the frame's, on both axes", before.left < -50 && before.top < -50)
        val fx = 300.0
        val fy = 120.0
        val u = (fx - before.left) / before.scale
        val v = (fy - before.top) / before.scale
        val after = WallpaperTransform.placement(WallpaperTransform.zoomedAround(start, w, h, 1.5, fx, fy), w, h)
        assertEquals(fx, after.left + u * after.scale, EDGE)
        assertEquals(fy, after.top + v * after.scale, EDGE)
        assertTrue(after.scale > before.scale)
    }

    @Test
    fun `a drag moves the photo by what the fingers moved`() {
        val (w, h) = 2048 to 1536
        val start = WallpaperTransform.fitted(WallpaperParams.DEFAULT, WallpaperFit.COVER, w, h)
        val zoomedIn = WallpaperTransform.zoomedAround(start, w, h, 2.0, 263.0, 150.0)
        val before = WallpaperTransform.placement(zoomedIn, w, h)
        val after = WallpaperTransform.placement(WallpaperTransform.pannedBy(zoomedIn, w, h, 30.0, -20.0), w, h)
        assertEquals(before.left + 30, after.left, EDGE)
        assertEquals(before.top - 20, after.top, EDGE)
    }

    @Test
    fun `the double tap goes from the cover to the whole photo and back, and from a free place to the nearest fit`() {
        val (w, h) = 1600 to 900
        val cover = WallpaperTransform.fitted(WallpaperParams.DEFAULT, WallpaperFit.COVER, w, h)
        val whole = WallpaperTransform.doubleTapped(cover, w, h)
        assertEquals(WallpaperFit.WHOLE, WallpaperTransform.fitOf(whole, w, h))
        assertEquals(WallpaperFit.COVER, WallpaperTransform.fitOf(WallpaperTransform.doubleTapped(whole, w, h), w, h))
        val free = WallpaperTransform.pannedBy(WallpaperTransform.zoomedAround(cover, w, h, 3.0, 100.0, 100.0), w, h, 10.0, 10.0)
        assertEquals(WallpaperFit.FREE, WallpaperTransform.fitOf(free, w, h))
        assertEquals("three times the cover is nearer to the cover than to the whole photo", WallpaperFit.COVER, WallpaperTransform.fitOf(WallpaperTransform.doubleTapped(free, w, h), w, h))
    }

    @Test
    fun `the double tap on a photo as big as the frame zooms to twice and back`() {
        val twice = WallpaperTransform.doubleTapped(WallpaperParams.DEFAULT, 526, 300)
        assertEquals(2.0, twice.zoom, 1e-9)
        assertEquals(WallpaperFit.WHOLE, WallpaperTransform.fitOf(WallpaperTransform.doubleTapped(twice, 526, 300), 526, 300))
    }

    @Test
    fun `a fit is exactly the photo centred at its zoom, and nothing else is`() {
        val (w, h) = 1635 to 962
        for (fit in listOf(WallpaperFit.WHOLE, WallpaperFit.COVER)) {
            val p = WallpaperTransform.fitted(WallpaperParams.DEFAULT, fit, w, h)
            assertTrue(fit.name, WallpaperTransform.matches(p, fit, w, h))
        }
        // The cover of this photo fills the width and has 4 px to spare above and below: moved by 3 px it is no longer the cover, it is free.
        val cover = WallpaperTransform.fitted(WallpaperParams.DEFAULT, WallpaperFit.COVER, w, h)
        assertFalse(WallpaperTransform.matches(WallpaperTransform.pannedBy(cover, w, h, 0.0, 3.0), WallpaperFit.COVER, w, h))
        assertEquals(WallpaperFit.FREE, WallpaperTransform.fitOf(WallpaperTransform.pannedBy(cover, w, h, 0.0, 3.0), w, h))
        assertTrue(WallpaperTransform.matches(WallpaperParams.DEFAULT, WallpaperFit.WHOLE, w, h))
        assertFalse(WallpaperTransform.matches(WallpaperParams.DEFAULT, WallpaperFit.COVER, w, h))
        // The height shortcut of a wide photo is the cover; of a tall one, the whole photo.
        assertTrue(WallpaperTransform.matches(WallpaperTransform.fitted(WallpaperParams.DEFAULT, WallpaperFit.HEIGHT, w, h), WallpaperFit.HEIGHT, w, h))
        assertTrue(WallpaperTransform.matches(WallpaperParams.DEFAULT, WallpaperFit.HEIGHT, 1000, 2000))
    }

    @Test
    fun `fitting keeps the turns`() {
        val before = WallpaperParams(turns = 2)
        val after = WallpaperTransform.fitted(before, WallpaperFit.COVER, 1600, 900)
        assertEquals(2, after.turns)
    }

    @Test
    fun `the magnet takes the middle of an axis within 6 px and no further`() {
        val (w, h) = 2048 to 1536
        val zoomed = WallpaperTransform.zoomedAround(WallpaperTransform.fitted(WallpaperParams.DEFAULT, WallpaperFit.COVER, w, h), w, h, 2.0, 263.0, 150.0)
        val width = WallpaperTransform.placement(zoomed, w, h).width
        val near = zoomed.copy(cx = 0.5 + 5.0 / width)
        val snapNear = WallpaperTransform.snapped(near, w, h)
        assertTrue(snapNear.centredX)
        assertEquals(0.5, snapNear.params.cx, 1e-9)
        val far = zoomed.copy(cx = 0.5 + 8.0 / width)
        val snapFar = WallpaperTransform.snapped(far, w, h)
        assertFalse(snapFar.centredX)
        assertNotEquals(0.5, snapFar.params.cx, 1e-6)
    }

    @Test
    fun `the magnet takes a zoom within 3 percent of the cover or of the whole photo to it`() {
        val (w, h) = 1600 to 900
        val cover = WallpaperTransform.zoomOf(WallpaperFit.COVER, w, h)!!
        val near = WallpaperTransform.snapped(WallpaperParams(zoom = cover * 1.02), w, h)
        assertEquals(WallpaperFit.COVER, near.zoomFit)
        assertEquals(cover, near.params.zoom, 1e-4)
        val far = WallpaperTransform.snapped(WallpaperParams(zoom = cover * 1.1), w, h)
        assertEquals(null, far.zoomFit)
        assertEquals(WallpaperFit.WHOLE, WallpaperTransform.snapped(WallpaperParams(zoom = 1.01), w, h).zoomFit)
    }

    @Test
    fun `four quarter turns bring the parameters back, and the middle point goes with the photo`() {
        val (w, h) = 2048 to 1152
        val start = WallpaperTransform.pannedBy(WallpaperTransform.zoomedAround(WallpaperTransform.fitted(WallpaperParams.DEFAULT, WallpaperFit.COVER, w, h), w, h, 2.5, 263.0, 150.0), w, h, -40.0, 15.0)
        var p = start
        repeat(4) { p = WallpaperTransform.turned(p, w, h) }
        assertEquals(start.turns, p.turns)
        assertEquals(start.cx, p.cx, 1e-3)
        assertEquals(start.cy, p.cy, 1e-3)
    }

    @Test
    fun `a quarter turn clockwise sends the middle point (x, y) to (1 - y, x) and keeps the size of the photo on the frame`() {
        val big = WallpaperParams(zoom = 3.0, cx = 0.3, cy = 0.4)
        val before = WallpaperTransform.placement(big, 1000, 1000)
        val turned = WallpaperTransform.turned(big, 1000, 1000)
        assertEquals(1, turned.turns)
        assertEquals(0.6, turned.cx, 1e-9)
        assertEquals(0.3, turned.cy, 1e-9)
        assertEquals(before.scale, WallpaperTransform.placement(turned, 1000, 1000).scale, 1e-9)
    }

    @Test
    fun `a turned photo has the size turned, and a turn re-limits what it showed`() {
        assertEquals(WallpaperFrame.Size(900, 1600), WallpaperTransform.turnedSize(1600, 900, 1))
        assertEquals(WallpaperFrame.Size(1600, 900), WallpaperTransform.turnedSize(1600, 900, 2))
        assertEquals(WallpaperFrame.Size(900, 1600), WallpaperTransform.turnedSize(1600, 900, 3))
        assertEquals(WallpaperFrame.Size(900, 1600), WallpaperTransform.turnedSize(1600, 900, -1))
        val cover = WallpaperTransform.fitted(WallpaperParams.DEFAULT, WallpaperFit.COVER, 1600, 900)
        val turned = WallpaperTransform.turned(cover, 1600, 900)
        val after = WallpaperTransform.turnedSize(1600, 900, turned.turns)
        val at = WallpaperTransform.placement(turned, after.w, after.h)
        assertEquals("the photo keeps its size on the frame", WallpaperTransform.placement(cover, 1600, 900).scale, at.scale, 1e-6)
        assertEquals("a photo turned on its side is narrower than the frame: centred across", (526 - at.width) / 2, at.left, 1e-6)
    }

    @Test
    fun `a zoom that is not a number is not taken`() {
        val p = WallpaperTransform.fitted(WallpaperParams.DEFAULT, WallpaperFit.COVER, 1600, 900)
        assertEquals(p.sanitized(), WallpaperTransform.zoomedAround(p, 1600, 900, Double.NaN, 0.0, 0.0).sanitized())
        assertEquals(p.sanitized(), WallpaperTransform.zoomedAround(p, 1600, 900, -2.0, 0.0, 0.0).sanitized())
        assertEquals(p.sanitized(), WallpaperTransform.zoomedAround(p, 1600, 900, 0.0, 0.0, 0.0).sanitized())
        assertTrue(abs(WallpaperTransform.placement(WallpaperParams(zoom = 1e9), 2048, 2048).scale) <= 1.0 + 1e-4)
    }

    @Test
    fun `only one shortcut is marked, the first that the parameters are exactly`() {
        // A wide photo: the height is the cover, so both are the same photo and only Height (before Cover) is marked.
        val wide = WallpaperTransform.fitted(WallpaperParams.DEFAULT, WallpaperFit.COVER, 1600, 900)
        assertEquals(WallpaperFit.HEIGHT, WallpaperTransform.highlighted(wide, 1600, 900))
        // A tall photo: the height is the whole photo; the whole is marked, not the height.
        assertEquals(WallpaperFit.WHOLE, WallpaperTransform.highlighted(WallpaperParams.DEFAULT, 1000, 2000))
        assertEquals(WallpaperFit.WHOLE, WallpaperTransform.highlighted(WallpaperParams.DEFAULT, 1600, 900))
        assertEquals(WallpaperFit.COVER, WallpaperTransform.highlighted(WallpaperTransform.fitted(WallpaperParams.DEFAULT, WallpaperFit.COVER, 1635, 962), 1635, 962))
        assertEquals(WallpaperFit.FREE, WallpaperTransform.highlighted(WallpaperTransform.pannedBy(wide, 1600, 900, 0.0, 3.0).copy(zoom = 1.5), 1600, 900))
    }

    @Test
    fun `the shortcut the rider touched is the one marked, for a tall, a wide, a square and a frame-shaped photo`() {
        // Tall: the height is the whole photo; wide: the height is the cover; the frame's own shape: the three are the same picture; square: the height is the whole photo again.
        for ((pw, ph) in listOf(1000 to 2000, 1600 to 900, 1000 to 1000, 1052 to 600, 3000 to 300, 300 to 3000)) {
            for (fit in listOf(WallpaperFit.WHOLE, WallpaperFit.HEIGHT, WallpaperFit.COVER)) {
                val fitted = WallpaperTransform.fitted(WallpaperParams.DEFAULT, fit, pw, ph)
                assertEquals("$pw x $ph, touched $fit", fit, WallpaperTransform.highlighted(fitted, pw, ph, picked = fit))
            }
        }
    }

    @Test
    fun `the touched shortcut is not kept once the picture is no longer exactly it`() {
        val tall = WallpaperTransform.fitted(WallpaperParams.DEFAULT, WallpaperFit.HEIGHT, 1000, 2000)
        assertEquals(WallpaperFit.HEIGHT, WallpaperTransform.highlighted(tall, 1000, 2000, WallpaperFit.HEIGHT))
        val moved = WallpaperTransform.zoomedAround(tall, 1000, 2000, 1.5, 263.0, 150.0)
        assertEquals(WallpaperFit.FREE, WallpaperTransform.highlighted(moved, 1000, 2000, WallpaperFit.HEIGHT))
        // A shortcut that was touched but the picture is another one: the first that it is, as without a touch.
        assertEquals(WallpaperFit.WHOLE, WallpaperTransform.highlighted(tall, 1000, 2000, WallpaperFit.COVER))
        assertEquals(WallpaperFit.WHOLE, WallpaperTransform.highlighted(tall, 1000, 2000, WallpaperFit.FREE))
    }

    private fun marked(params: WallpaperParams, pw: Int, ph: Int, picked: WallpaperFit?): List<WallpaperFit> =
        WallpaperTransform.fitMarks(params, pw, ph, picked).filter { it.second }.map { it.first }

    @Test
    fun `the row of shortcuts has the three, in order, and none marked once the picture is free`() {
        val row = WallpaperTransform.fitMarks(WallpaperParams.DEFAULT, 1000, 2000, null)
        assertEquals(listOf(WallpaperFit.WHOLE, WallpaperFit.HEIGHT, WallpaperFit.COVER), row.map { it.first })
        val free = WallpaperTransform.zoomedAround(WallpaperParams.DEFAULT, 1000, 2000, 1.5, 100.0, 40.0)
        assertEquals(emptyList<WallpaperFit>(), marked(free, 1000, 2000, WallpaperFit.HEIGHT))
    }

    @Test
    fun `touching a shortcut marks that one and only that one, whatever the photo and the one touched before`() {
        val fits = listOf(WallpaperFit.WHOLE, WallpaperFit.HEIGHT, WallpaperFit.COVER)
        for ((pw, ph) in listOf(1000 to 2000, 1600 to 900, 1000 to 1000, 1052 to 600, 3000 to 300, 300 to 3000)) {
            for (before in fits) {
                for (fit in fits) {
                    // The rider touched [before], then [fit]: the row shows [fit].
                    val first = WallpaperTransform.touched(WallpaperParams.DEFAULT, before, pw, ph)
                    val touch = WallpaperTransform.touched(first.params, fit, pw, ph)
                    assertEquals(fit, touch.picked)
                    assertEquals("$pw x $ph, $before then $fit", listOf(fit), marked(touch.params, pw, ph, touch.picked))
                }
            }
        }
    }

    @Test
    fun `touching Height on a tall photo keeps Height marked and does not jump to Whole, and a free move takes the mark off`() {
        val touch = WallpaperTransform.touched(WallpaperParams.DEFAULT, WallpaperFit.HEIGHT, 1000, 2000)
        assertEquals(listOf(WallpaperFit.HEIGHT), marked(touch.params, 1000, 2000, touch.picked))
        // The same parameters with nothing touched are the first of the shortcuts they are: Whole.
        assertEquals(listOf(WallpaperFit.WHOLE), marked(touch.params, 1000, 2000, null))
        val moved = WallpaperTransform.pannedBy(WallpaperTransform.zoomedAround(touch.params, 1000, 2000, 1.4, 263.0, 150.0), 1000, 2000, 5.0, 0.0)
        assertEquals(emptyList<WallpaperFit>(), marked(moved, 1000, 2000, touch.picked))
    }
}
