package com.reau.app.card

import com.reau.app.video.DashGlass
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class WallpaperPixelsTest {
    private val w = DashGlass.FRAME_W
    private val h = DashGlass.FRAME_H
    private val black = 0xFF000000.toInt()

    private fun rgb(r: Int, g: Int, b: Int) = (0xFF shl 24) or (r shl 16) or (g shl 8) or b

    private fun solid(pw: Int, ph: Int, argb: Int) = WallpaperPhoto(pw, ph, IntArray(pw * ph) { argb })

    private fun grey(argb: Int) = argb and 0xFF

    /** A picture with detail at every scale, as a photo of a landscape has: the waves of a texture and some grain; the same every run. */
    private fun detailed(pw: Int, ph: Int, grain: Int, seed: Int = 3): WallpaperPhoto {
        val random = Random(seed)
        return WallpaperPhoto(pw, ph, IntArray(pw * ph) {
            val x = it % pw
            val y = it / pw
            val wave = 45.0 * Math.sin(x / 11.0) * Math.cos(y / 16.0) + 14.0 * Math.sin((x + y) / 5.0)
            val v = (128 + wave + random.nextInt(-grain, grain + 1)).toInt().coerceIn(0, 255)
            rgb(v, (v * 0.8).toInt(), (v * 0.6).toInt())
        })
    }

    /** The frame for [photo] as [params] place it, with the blur [softness] says (the editor's own is always auto, which [WallpaperPixels.render] is). */
    private fun fixed(photo: WallpaperPhoto, softness: WallpaperSoftness, params: WallpaperParams = WallpaperParams.DEFAULT): WallpaperPixels.Rendered {
        val turned = WallpaperPixels.turned(photo, params.turns)
        return WallpaperPixels.softened(WallpaperPixels.place(turned, WallpaperTransform.placement(params, turned.w, turned.h)), softness)
    }

    @Test
    fun `a quarter turn clockwise puts the left column on top, the top row on the right`() {
        val photo = WallpaperPhoto(3, 2, intArrayOf(1, 2, 3, 4, 5, 6))
        val one = WallpaperPixels.turned(photo, 1)
        assertEquals(2, one.w)
        assertEquals(3, one.h)
        assertArrayEquals(intArrayOf(4, 1, 5, 2, 6, 3), one.argb)
        val two = WallpaperPixels.turned(photo, 2)
        assertEquals(3, two.w)
        assertArrayEquals(intArrayOf(6, 5, 4, 3, 2, 1), two.argb)
        val three = WallpaperPixels.turned(photo, 3)
        assertEquals(2, three.w)
        assertArrayEquals(intArrayOf(3, 6, 2, 5, 1, 4), three.argb)
    }

    @Test
    fun `no turn, or four, or a turn written as minus four, leaves the photo as it is`() {
        val photo = WallpaperPhoto(3, 2, intArrayOf(1, 2, 3, 4, 5, 6))
        assertSame(photo, WallpaperPixels.turned(photo, 0))
        assertSame(photo, WallpaperPixels.turned(photo, 4))
        assertArrayEquals(photo.argb, WallpaperPixels.turned(WallpaperPixels.turned(photo, 3), 1).argb)
        assertArrayEquals(WallpaperPixels.turned(photo, 3).argb, WallpaperPixels.turned(photo, -1).argb)
    }

    @Test
    fun `a photo halved is the mean of four, an odd edge is dropped and a strip stays a pixel`() {
        val photo = WallpaperPhoto(2, 2, intArrayOf(rgb(0, 0, 0), rgb(100, 0, 0), rgb(0, 100, 0), rgb(100, 100, 200)))
        val half = WallpaperPixels.halved(photo)
        assertEquals(1, half.w)
        assertEquals(rgb(50, 50, 50), half.argb[0])
        val odd = WallpaperPixels.halved(solid(5, 3, rgb(7, 8, 9)))
        assertEquals(2, odd.w)
        assertEquals(1, odd.h)
        assertEquals(rgb(7, 8, 9), odd.argb[0])
        val strip = WallpaperPixels.halved(solid(1, 1, rgb(1, 2, 3)))
        assertEquals(1, strip.w)
        assertEquals(rgb(1, 2, 3), strip.argb[0])
    }

    @Test
    fun `a photo of the frame's size is the frame as it is, pixel for pixel`() {
        val photo = detailed(w, h, 20)
        val placed = WallpaperPixels.place(photo, WallpaperTransform.placement(WallpaperParams.DEFAULT, w, h))
        assertArrayEquals(photo.argb, placed)
    }

    @Test
    fun `the whole of a wide photo is centred with black above and below`() {
        val photo = solid(1000, 200, rgb(200, 100, 50))
        val at = WallpaperTransform.placement(WallpaperParams.DEFAULT, 1000, 200)
        val placed = WallpaperPixels.place(photo, at)
        assertEquals("the middle", rgb(200, 100, 50), placed[150 * w + 263])
        assertEquals("above the photo", black, placed[10 * w + 263])
        assertEquals("below the photo", black, placed[290 * w + 263])
    }

    @Test
    fun `the whole of a tall photo is centred with black at both sides, and nothing of the photo goes past its edge`() {
        val photo = solid(200, 1000, rgb(10, 200, 30))
        val placed = WallpaperPixels.place(photo, WallpaperTransform.placement(WallpaperParams.DEFAULT, 200, 1000))
        assertEquals("the middle", rgb(10, 200, 30), placed[150 * w + 263])
        assertEquals("left of the photo", black, placed[150 * w + 100])
        assertEquals("right of the photo", black, placed[150 * w + 430])
        assertEquals("right at the far edge", black, placed[150 * w + 520])
    }

    @Test
    fun `the mean of four rounds to the nearest`() {
        val photo = WallpaperPhoto(2, 2, intArrayOf(rgb(1, 1, 0), rgb(1, 1, 0), rgb(0, 0, 0), rgb(0, 0, 0)))
        assertEquals("two of four is a half, which goes up", rgb(1, 1, 0), WallpaperPixels.halved(photo).argb[0])
    }

    @Test
    fun `a zoomed photo shows its middle, and a large one is brought down without grains`() {
        val half = WallpaperPhoto(2000, 1000, IntArray(2000 * 1000) { if (it % 2000 < 1000) rgb(255, 0, 0) else rgb(0, 0, 255) })
        val placed = WallpaperPixels.place(half, WallpaperTransform.placement(WallpaperParams.DEFAULT, 2000, 1000))
        assertEquals(rgb(255, 0, 0), placed[150 * w + 100])
        assertEquals(rgb(0, 0, 255), placed[150 * w + 400])
        // The two halves of the frame are the two halves of the photo.
        val zoomed = WallpaperParams(zoom = 3.0, cx = 0.25)
        val onLeft = WallpaperPixels.place(half, WallpaperTransform.placement(zoomed, 2000, 1000))
        assertEquals(rgb(255, 0, 0), onLeft[150 * w + 300])
    }

    @Test
    fun `a blur of nothing leaves the frame, a constant stays constant and a point is spread without gaining light`() {
        val frame = IntArray(w * h) { rgb(90, 90, 90) }
        assertSame(frame, WallpaperPixels.blur(frame, 0.0))
        assertArrayEquals(frame, WallpaperPixels.blur(frame, 1.2))
        val point = IntArray(w * h) { black }
        point[150 * w + 263] = rgb(255, 255, 255)
        val spread = WallpaperPixels.blur(point, 1.0)
        assertTrue(grey(spread[150 * w + 263]) < 255)
        assertTrue(grey(spread[150 * w + 264]) > 0)
        assertTrue(grey(spread[151 * w + 263]) > 0)
        var total = 0
        for (v in spread) total += grey(v)
        assertEquals("the light of the point is kept (to the rounding)", 255.0, total.toDouble(), 20.0)
        assertTrue(spread.all { grey(it) in 0..255 })
    }

    @Test
    fun `more blur means a smoother frame`() {
        val frame = WallpaperPixels.place(detailed(w, h, 20), WallpaperTransform.placement(WallpaperParams.DEFAULT, w, h))
        val light = WallpaperPixels.estimateBytes(WallpaperPixels.blur(frame, 0.8))
        val strong = WallpaperPixels.estimateBytes(WallpaperPixels.blur(frame, 1.8))
        assertTrue(WallpaperPixels.estimateBytes(frame) > light)
        assertTrue(light > strong)
    }

    @Test
    fun `an all black frame weighs what an empty one does, and a frame of grain weighs far more than a smooth one`() {
        val empty = IntArray(w * h) { black }
        assertEquals(1_500, WallpaperPixels.estimateBytes(empty))
        val smooth = IntArray(w * h) { rgb(it % w / 4, it % w / 4, it % w / 4) }
        val grain = Random(1).let { r -> IntArray(w * h) { val v = r.nextInt(256); rgb(v, v, v) } }
        assertTrue(WallpaperPixels.estimateBytes(grain) > 10 * WallpaperPixels.estimateBytes(smooth))
    }

    @Test
    fun `only the glass the rider sees is counted`() {
        val grain = Random(1).let { r -> IntArray(w * h) { val v = r.nextInt(256); rgb(v, v, v) } }
        val corner = IntArray(w * h) { black }
        // The same grain, but in the top left corner alone, where the glass hides it.
        for (y in 0 until 30) for (x in 0 until 30) corner[y * w + x] = grain[y * w + x]
        assertEquals(1_500, WallpaperPixels.estimateBytes(corner))
        val middle = IntArray(w * h) { black }
        for (y in 120 until 180) for (x in 230 until 290) middle[y * w + x] = grain[y * w + x]
        assertTrue(WallpaperPixels.estimateBytes(middle) > 5_000)
    }

    @Test
    fun `the estimate refuses what is not a frame`() {
        val failure = runCatching { WallpaperPixels.estimateBytes(IntArray(10)) }.exceptionOrNull()
        assertTrue(failure is IllegalArgumentException)
    }

    @Test
    fun `the frame is black where the glass hides it and where the photo does not reach`() {
        val rendered = fixed(solid(w, h, rgb(255, 255, 255)), WallpaperSoftness.OFF)
        assertEquals("the top left corner is hidden by the glass", black, rendered.frame[0])
        assertEquals("the top right corner is hidden by the glass", black, rendered.frame[w - 1])
        assertEquals("the middle is the photo", rgb(255, 255, 255), rendered.frame[150 * w + 263])
        assertEquals("the glass's rim is the photo's", rgb(255, 255, 255), rendered.frame[299 * w + 263])
        assertEquals(w * h, rendered.frame.size)
    }

    /** Grain of the given amplitude round the middle grey: the heavier the bigger it is. */
    private fun grain(amplitude: Int): WallpaperPhoto {
        val random = Random(5)
        return WallpaperPhoto(w, h, IntArray(w * h) { val v = 128 + random.nextInt(-amplitude, amplitude + 1); rgb(v, v, v) })
    }

    @Test
    fun `a photo that is light is left as it is by auto`() {
        val smooth = WallpaperPhoto(w, h, IntArray(w * h) { rgb(it % w / 3, 40, 90) })
        val kept = WallpaperPixels.render(smooth, WallpaperParams())
        assertEquals(0.0, kept.sigma, 0.0)
        assertTrue(kept.bytes <= WallpaperPixels.SHARP_BYTES)
    }

    @Test
    fun `a photo that weighs up to the video's cap goes original, and not softened`() {
        // About 28 kB: well over what the wallpaper used to be held to (16 kB) and under the 50 kB cap.
        val photo = detailed(1600, 900, 14)
        val off = fixed(photo, WallpaperSoftness.OFF)
        val auto = WallpaperPixels.render(photo, WallpaperParams())
        assertTrue("it is heavier than the old target and lighter than the cap: ${off.bytes}", off.bytes in 20_000..WallpaperPixels.CEILING_BYTES)
        assertEquals(0.0, auto.sigma, 0.0)
        assertEquals(off.bytes, auto.bytes)
        assertEquals(WallpaperPixels.CEILING_BYTES, WallpaperPixels.SHARP_BYTES)
    }

    @Test
    fun `a photo over the cap is softened with the least blur that brings it under`() {
        val heavy = detailed(w, h, 30)
        val off = fixed(heavy, WallpaperSoftness.OFF)
        val auto = WallpaperPixels.render(heavy, WallpaperParams())
        assertTrue("the photo is over the cap as it is: ${off.bytes}", off.bytes > WallpaperPixels.CEILING_BYTES)
        assertEquals("the first blur is enough", WallpaperPixels.AUTO_SIGMAS.first(), auto.sigma, 0.0)
        assertTrue("and it fits: ${auto.bytes}", auto.bytes <= WallpaperPixels.CEILING_BYTES)
        // Grain that 0.8 px leaves over the cap: the next blur is tried, and it is the least that fits.
        val grainy = grain(128)
        val more = WallpaperPixels.render(grainy, WallpaperParams())
        assertTrue("0.8 px leaves it over the cap", fixed(grainy, WallpaperSoftness.LIGHT).bytes > WallpaperPixels.CEILING_BYTES)
        assertTrue("a heavier blur was needed: ${more.sigma}", more.sigma > WallpaperPixels.AUTO_SIGMAS.first())
        assertTrue("and it fits: ${more.bytes}", more.bytes <= WallpaperPixels.CEILING_BYTES)
    }

    @Test
    fun `auto goes on to the strong blur only when 1_2 px leaves the frame over the cap`() {
        // Black and white grain, the worst a picture can be: even 1.2 px of blur leaves it far over the cap.
        val noise = Random(5).let { r -> WallpaperPhoto(w, h, IntArray(w * h) { val v = if (r.nextBoolean()) 255 else 0; rgb(v, v, v) }) }
        val auto = WallpaperPixels.render(noise, WallpaperParams())
        assertEquals(1.8, auto.sigma, 0.0)
        val medium = fixed(noise, WallpaperSoftness.MEDIUM)
        assertTrue("the medium blur leaves it over the cap: ${medium.bytes}", medium.bytes > WallpaperPixels.CEILING_BYTES)
        assertTrue("and the strong one is lighter: ${auto.bytes} < ${medium.bytes}", auto.bytes < medium.bytes)
    }

    @Test
    fun `a fixed softness never goes on to another, however heavy the frame stays`() {
        val noise = Random(5).let { r -> WallpaperPhoto(w, h, IntArray(w * h) { val v = r.nextInt(256); rgb(v, v, v) }) }
        assertEquals(1.2, fixed(noise, WallpaperSoftness.MEDIUM).sigma, 0.0)
        assertEquals(0.0, fixed(noise, WallpaperSoftness.OFF).sigma, 0.0)
    }

    @Test
    fun `a fixed softness is the blur it says, whatever the weight`() {
        val smooth = WallpaperPhoto(w, h, IntArray(w * h) { rgb(it % w / 3, 40, 90) })
        assertEquals(0.8, fixed(smooth, WallpaperSoftness.LIGHT).sigma, 0.0)
        assertEquals(1.2, fixed(smooth, WallpaperSoftness.MEDIUM).sigma, 0.0)
        assertEquals(1.8, fixed(smooth, WallpaperSoftness.STRONG).sigma, 0.0)
        assertEquals(0.0, fixed(detailed(w, h, 30), WallpaperSoftness.OFF).sigma, 0.0)
    }

    @Test
    fun `a turned photo is turned on the frame`() {
        // Red on the top half, blue on the bottom: turned a quarter clockwise, red is on the right.
        val photo = WallpaperPhoto(300, 300, IntArray(300 * 300) { if (it / 300 < 150) rgb(255, 0, 0) else rgb(0, 0, 255) })
        val rendered = WallpaperPixels.render(photo, WallpaperParams(turns = 1))
        assertEquals("two flat colours weigh little: auto leaves them sharp", 0.0, rendered.sigma, 0.0)
        assertEquals(rgb(0, 0, 255), rendered.frame[150 * w + 200])
        assertEquals(rgb(255, 0, 0), rendered.frame[150 * w + 330])
    }
}
