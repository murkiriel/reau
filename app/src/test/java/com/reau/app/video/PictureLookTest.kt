package com.reau.app.video

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [PictureLook] and [ScreenNet] on synthetic pictures only (no frame of anybody's route is in the repository). The pictures are ones the study fed to its
 * independent reference implementation in C (a small program in C, same float32 sums): the expected logits and confidences below come from it, so
 * any change to a weight, a feature or the calibration shows here. What the net gets right on real screens was measured on recorded frames of the Android Auto 17 and 18 (see [PictureLook] and [ScreenNet],
 * which also have the retrainings; the four outputs of 17/11/2026 replaced the three of 10/11/2026, and the retraining of 22/11/2026, the one of 30/11/2026 and the one of 04/12/2026 changed the weights again: the expected values below are the 04/12 net's, the same pictures run through the same C reference).
 */
class PictureLookTest {
    private val w = PictureLook.SAMPLE_W
    private val h = PictureLook.SAMPLE_H

    private fun rgba(pixel: (x: Int, y: Int) -> Int): ByteArray = ByteArray(w * h * 4).also { px ->
        for (y in 0 until h) for (x in 0 until w) {
            val o = (y * w + x) * 4
            val v = pixel(x, y)
            px[o] = v.toByte(); px[o + 1] = v.toByte(); px[o + 2] = v.toByte(); px[o + 3] = 0xFF.toByte()
        }
    }

    private fun flat(v: Int) = rgba { _, _ -> v }

    private fun noise(): ByteArray {
        var s = 12345L
        val px = ByteArray(w * h * 4)
        for (i in 0 until w * h * 3) {
            s = (s * 1103515245L + 12345L) and 0x7fffffffL
            val o = (i / 3) * 4 + i % 3
            px[o] = ((s shr 16) and 0xff).toByte()
        }
        for (p in 0 until w * h) px[p * 4 + 3] = 0xFF.toByte()
        return px
    }

    private fun gradient() = rgba { x, y -> (x * 7 + y * 3) % 256 }

    /** Light squares on black, 8 pixels apart: a grid of icons, which the net reads as the app menu. */
    private fun menuGrid() = rgba { x, y -> if (x % 8 in 2..5 && y % 8 in 2..5) 240 else 0 }

    /** An olive band over olive, with a magenta square in it: a picture no app has, which the net reads as Spotify (a header and a cover in a body). */
    private fun spotifyLike(): ByteArray = ByteArray(w * h * 4).also { px ->
        for (y in 0 until h) for (x in 0 until w) {
            val o = (y * w + x) * 4
            val rgb = when {
                y < 19 -> intArrayOf(45, 81, 17)
                x in 18..44 && y >= 22 -> intArrayOf(251, 7, 234)
                else -> intArrayOf(127, 104, 18)
            }
            px[o] = rgb[0].toByte(); px[o + 1] = rgb[1].toByte(); px[o + 2] = rgb[2].toByte(); px[o + 3] = 0xFF.toByte()
        }
    }

    /** Dark on top, white below: a map for the net; turned over (white on top) it is not. */
    private fun darkOverWhite() = rgba { _, y -> if (y < h / 2) 0 else 255 }

    /** Black with bars of [bar] (200: white-ish) on the left and on top: about 80% black. With 100 the net is just under the limit of 0,9 (0.886, leaning to the other app). */
    private fun bars(bar: Int = 200) = rgba { x, y -> if (x < 8 || y < 4) bar else 0 }

    /** Gray [v] with a frame of [edge] on the left and on top: with [v] 148 and [edge] 122 the net is just over the limit of 0,9 (the map, 0.9106). */
    private fun grayWithEdge(v: Int, edge: Int = 96) = rgba { x, y -> if (x < 8 || y < 4) edge else v }

    /** Gray [v] on the top half and [v] + 40 below: well under the limit of 0,9 for the net when [v] is 48. */
    private fun darkTop(v: Int) = rgba { _, y -> if (y < h / 2) v else v + 40 }

    private class Expected(val kind: PictureLook.Kind, val screen: ScreenNet.Screen, val confidence: Float, val logits: FloatArray)

    private fun check(name: String, picture: ByteArray, expected: Expected) {
        assertEquals(name, expected.kind, PictureLook.of(picture, w, h))
        val result = ScreenNet.classify(picture, w, h)
        assertEquals("$name: the net's class", expected.screen, result.screen)
        assertEquals("$name: confidence", expected.confidence, result.confidence, 1e-3f)
        assertArrayEquals("$name: calibrated logits", expected.logits, ScreenNet.lastLogits(), 1e-4f)
    }

    @Test
    fun `the net says what the independent C reference says on twelve synthetic pictures`() {
        // values of the 04/12 weights (the net of 30/11 read the noise as unsure, 0.856; this one reads it as the menu, 0.938: a picture no screen has, so the change means nothing;
        // the gradient and white-over-dark are less sure than before); synthetic pictures, not real screens
        val nav = ScreenNet.Screen.NAV
        val menu = ScreenNet.Screen.MENU
        val spotify = ScreenNet.Screen.SPOTIFY
        val other = ScreenNet.Screen.OTHER
        val unsure = ScreenNet.Screen.UNSURE
        check("black", flat(0), Expected(PictureLook.Kind.UNSURE, unsure, 0f, floatArrayOf(0.800096929f, -0.363727123f, -4.74030113f, 4.58239698f)))
        check("white", flat(255), Expected(PictureLook.Kind.MAP, nav, 0.999616861f, floatArrayOf(6.53449202f, -3.16576838f, -4.06358099f, -1.58720481f)))
        check("gray 46", flat(46), Expected(PictureLook.Kind.APPS, other, 0.997074544f, floatArrayOf(-1.09551024f, -4.25028563f, -1.34099674f, 5.33743525f)))
        check("noise", noise(), Expected(PictureLook.Kind.MENU, menu, 0.938254058f, floatArrayOf(-2.78910494f, 6.21208096f, 3.48916507f, -6.43854427f)))
        check("gradient", gradient(), Expected(PictureLook.Kind.UNSURE, unsure, 0.598303318f, floatArrayOf(1.06728005f, 0.0920018107f, 1.79211664f, -3.65081882f)))
        check("black with bars", bars(), Expected(PictureLook.Kind.UNSURE, unsure, 0.764977634f, floatArrayOf(1.48960519f, 0.00828546286f, -6.2328825f, 2.87497902f)))
        check("dark over white", darkOverWhite(), Expected(PictureLook.Kind.MAP, nav, 0.984697938f, floatArrayOf(4.97578716f, -6.51015854f, -0.0894138813f, 0.289076477f)))
        check("white over dark", rgba { _, y -> if (y < h / 2) 255 else 0 }, Expected(PictureLook.Kind.UNSURE, unsure, 0.802433848f, floatArrayOf(1.59272563f, 1.09019399f, -7.46850395f, 3.46749592f)))
        check("gray 63 with a lighter edge", grayWithEdge(63), Expected(PictureLook.Kind.UNSURE, unsure, 0.873483419f, floatArrayOf(0.867274523f, -5.4202857f, -0.658031106f, 2.99776053f)))
        check("dark top 48", darkTop(48), Expected(PictureLook.Kind.UNSURE, unsure, 0.560320616f, floatArrayOf(1.5991993f, -7.98666286f, 2.6555047f, 1.82752359f)))
        check("menu grid", menuGrid(), Expected(PictureLook.Kind.MENU, menu, 0.999075711f, floatArrayOf(-4.84712982f, 7.10781765f, -2.52339029f, 0.0411673039f)))
        check("spotify-like", spotifyLike(), Expected(PictureLook.Kind.APPS, spotify, 0.996762335f, floatArrayOf(-3.81629705f, 0.392549247f, 6.18387413f, -2.62879324f)))
    }

    @Test
    fun `the four kinds all come out, and the net names its five answers`() {
        val pictures = listOf(flat(0), flat(255), menuGrid(), flat(46), spotifyLike())
        assertEquals(
            listOf(PictureLook.Kind.UNSURE, PictureLook.Kind.MAP, PictureLook.Kind.MENU, PictureLook.Kind.APPS, PictureLook.Kind.APPS),
            pictures.map { PictureLook.of(it, w, h) },
        )
        assertEquals(
            listOf(ScreenNet.Screen.UNSURE, ScreenNet.Screen.NAV, ScreenNet.Screen.MENU, ScreenNet.Screen.OTHER, ScreenNet.Screen.SPOTIFY),
            pictures.map { ScreenNet.classify(it, w, h).screen },
        )
    }

    @Test
    fun `Spotify and another app are both the apps for the picture look, and the net hands back which one it was`() {
        val into = ScreenNet.Result()
        assertEquals(PictureLook.Kind.APPS, PictureLook.of(spotifyLike(), w, h, into))
        assertEquals(ScreenNet.Screen.SPOTIFY, into.screen)
        assertEquals(PictureLook.Kind.APPS, PictureLook.of(flat(46), w, h, into))
        assertEquals(ScreenNet.Screen.OTHER, into.screen)
        assertEquals("the map and the menu are not apps", PictureLook.Kind.MAP, PictureLook.of(flat(255), w, h, into))
        assertEquals(ScreenNet.Screen.NAV, into.screen)
    }

    @Test
    fun `a look that stayed unsure keeps the class that almost won, and a gated or sure one has the plain answer`() {
        val unsure = ScreenNet.classify(bars(100), w, h)
        assertEquals(ScreenNet.Screen.UNSURE, unsure.screen)
        assertEquals("the net leaned to the other app", ScreenNet.Screen.OTHER, unsure.best)
        assertEquals("and the apps' kind is what the log says", PictureLook.Kind.APPS, PictureLook.bestKind(unsure))
        val sure = ScreenNet.classify(flat(255), w, h)
        assertEquals(ScreenNet.Screen.NAV, sure.best)
        assertEquals(PictureLook.Kind.MAP, PictureLook.bestKind(sure))
        val black = ScreenNet.classify(flat(0), w, h)
        assertEquals("black: the net was not asked", ScreenNet.Screen.UNSURE, black.best)
        assertNull(PictureLook.bestKind(black))
        assertNull("another size", PictureLook.bestKind(ScreenNet.classify(ByteArray(3), 2, 2)))
        val into = ScreenNet.Result()
        ScreenNet.classify(bars(100), w, h, into)
        ScreenNet.classify(flat(0), w, h, into)
        assertEquals("a reused result forgets the best of the look before", ScreenNet.Screen.UNSURE, into.best)
        ScreenNet.classify(bars(100), w, h, into)
        ScreenNet.classify(ByteArray(3), 2, 2, into)
        assertEquals("and so does a picture of the wrong size", ScreenNet.Screen.UNSURE, into.best)
    }

    @Test
    fun `the class that almost won is found by a plain loop, with nothing allocated on the compositor thread`() {
        val source = java.io.File("src/main/java/com/reau/app/video/ScreenNet.kt").readText()
        val body = source.substringAfter("private fun firstOf(o: FloatArray): Int {").substringBefore("private fun screenOf")
        assertTrue(body, "while (c < OUTPUTS)" in body && "if (o[c] > o[best]) best = c" in body)
        assertTrue("no range, iterator or boxed Float: $body", listOf("until", "maxBy", "indices", "forEach", "?.let").none { it in body })
    }

    @Test
    fun `only Spotify and the other app are apps for the net`() {
        assertEquals(listOf(ScreenNet.Screen.SPOTIFY, ScreenNet.Screen.OTHER), ScreenNet.Screen.entries.filter { it.isApps })
    }

    @Test
    fun `a picture that is not sure enough (confidence under 0,9) is unsure, not the class it leans to`() {
        val result = ScreenNet.classify(bars(100), w, h)
        val logits = ScreenNet.lastLogits()
        assertTrue("the leaning class would be the other app", logits[3] > logits[0] && logits[3] > logits[1] && logits[3] > logits[2])
        assertEquals(ScreenNet.Screen.UNSURE, result.screen)
        assertTrue("confidence ${result.confidence}", result.confidence < ScreenNet.MIN_CONFIDENCE && result.confidence > 0.85f)
        val over = ScreenNet.classify(grayWithEdge(148, 122), w, h)
        assertTrue("just over the limit it is the class: confidence ${over.confidence}", over.confidence > ScreenNet.MIN_CONFIDENCE && over.confidence < 0.92f)
        assertEquals(ScreenNet.Screen.NAV, over.screen)
    }

    @Test
    fun `from 92 percent of black pixels the net is not even asked, and below it is`() {
        // a white picture (a map for the net) with some pixels painted black: 92% of 2560 = 2355.2, so 2356 black pixels shut the gate and 2355 do not
        fun withBlack(n: Int): ByteArray = rgba { x, y -> if (y * w + x < n) 0 else 255 }
        val shut = ScreenNet.classify(withBlack(2356), w, h)
        assertEquals(ScreenNet.Screen.UNSURE, shut.screen)
        assertEquals("the gate answers without a confidence", 0f, shut.confidence, 0f)
        val open = ScreenNet.classify(withBlack(2355), w, h)
        assertTrue("the net answered: confidence ${open.confidence}", open.confidence > 0f)
    }

    @Test
    fun `a pixel is black below luma 16 and not from 16`() {
        assertEquals("all at 15: black", 0f, ScreenNet.classify(flat(15), w, h).confidence, 0f)
        assertTrue("all at 16: not black, the net answers", ScreenNet.classify(flat(16), w, h).confidence > 0f)
    }

    @Test
    fun `a picture of another size or a short array is unsure`() {
        assertEquals(PictureLook.Kind.UNSURE, PictureLook.of(ByteArray(10), w, h))
        assertEquals(PictureLook.Kind.UNSURE, PictureLook.of(ByteArray(128 * 80 * 4), 128, 80))
        assertEquals(PictureLook.Kind.UNSURE, PictureLook.of(ByteArray(w * h * 4 - 1), w, h))
    }

    @Test
    fun `the net looks at where things are, so a picture upside down is another picture`() {
        val upright = darkOverWhite()
        val upsideDown = rgba { _, y -> if (y < h / 2) 255 else 0 }
        assertEquals(PictureLook.Kind.MAP, PictureLook.of(upright, w, h))
        assertTrue("turned over it is not read as the map", PictureLook.of(upsideDown, w, h) != PictureLook.Kind.MAP)
        assertArrayEquals("the same two pictures, one the other upside down", upright, PictureLook.topDown(upsideDown, w, h))
        assertEquals("what glReadPixels gives, turned, is read as the picture it shows", PictureLook.Kind.MAP, PictureLook.of(PictureLook.topDown(upsideDown, w, h), w, h))
    }

    @Test
    fun `topDown puts the last row first and keeps every pixel`() {
        val bottomUp = ByteArray(2 * 3 * 4) { (it / 8).toByte() }       // 2 pixels a row, 3 rows: the rows are 0, 1, 2 from the bottom
        val top = PictureLook.topDown(bottomUp, 2, 3)
        assertArrayEquals(ByteArray(8) { 2 } + ByteArray(8) { 1 } + ByteArray(8) { 0 }, top)
        assertArrayEquals("twice is the same picture", bottomUp, PictureLook.topDown(top, 2, 3))
        assertEquals("the input is left alone", 0.toByte(), bottomUp[0])
    }

    @Test
    fun `topDown refuses an array that is not width times height of RGBA`() {
        assertThrows(IllegalArgumentException::class.java) { PictureLook.topDown(ByteArray(10), 2, 3) }
    }
}
