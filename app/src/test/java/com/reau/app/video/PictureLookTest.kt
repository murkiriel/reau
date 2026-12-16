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
 * which also have the retrainings; the four outputs of 17/11/2026 replaced the three of 10/11/2026, and the retraining of 22/11/2026, the one of 30/11/2026, the one of 04/12/2026 and the one of 15/12/2026 changed the weights again: the expected values below are the 15/12 net's, the same pictures run through the same C reference).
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

    /** Black with bars of [bar] (200: white-ish) on the left and on top: about 80% black. */
    private fun bars(bar: Int = 200) = rgba { x, y -> if (x < 8 || y < 4) bar else 0 }

    /** Dark gray (40) with a frame of 96: the net is just under the limit of 0,9 (0.879) and leans to the other app. */
    private fun leansToOther() = grayWithEdge(40, 96)

    /** Gray [v] with a frame of [edge] on the left and on top: with [v] 106 and [edge] 174 the net is just over the limit of 0,9 (the map, 0.9104). */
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
        // values of the 15/12 weights (F17nav; the net of 04/12 read the noise as the menu, 0.938, the gradient 0.598 and the white-over-dark 0.802; the changes of this one are small
        // and mean nothing, they are pictures no screen has: it reads the gradient as 0.531 and the white-over-dark as 0.640); synthetic pictures, not real screens
        val nav = ScreenNet.Screen.NAV
        val menu = ScreenNet.Screen.MENU
        val spotify = ScreenNet.Screen.SPOTIFY
        val other = ScreenNet.Screen.OTHER
        val unsure = ScreenNet.Screen.UNSURE
        check("black", flat(0), Expected(PictureLook.Kind.UNSURE, unsure, 0f, floatArrayOf(3.13627338f, -0.499618471f, -5.66334438f, 1.53662109f)))
        check("white", flat(255), Expected(PictureLook.Kind.MAP, nav, 0.995147169f, floatArrayOf(4.73672438f, -4.22635698f, -4.10280037f, -0.644197345f)))
        check("gray 46", flat(46), Expected(PictureLook.Kind.APPS, other, 0.992461264f, floatArrayOf(-1.87632573f, -4.01533365f, -0.891170979f, 4.3377533f)))
        check("noise", noise(), Expected(PictureLook.Kind.MENU, menu, 0.944822073f, floatArrayOf(-1.87364101f, 6.0505352f, 3.20382237f, -6.46529341f)))
        check("gradient", gradient(), Expected(PictureLook.Kind.UNSURE, unsure, 0.53076297f, floatArrayOf(0.846247017f, -1.31414521f, 1.09251583f, -3.30952239f)))
        check("black with bars", bars(), Expected(PictureLook.Kind.UNSURE, unsure, 0.536116421f, floatArrayOf(1.37444496f, 0.647012889f, -6.72112846f, 1.91353512f)))
        check("dark over white", darkOverWhite(), Expected(PictureLook.Kind.MAP, nav, 0.998544574f, floatArrayOf(6.12767458f, -5.58127499f, -1.29317904f, -0.941821218f)))
        check("white over dark", rgba { _, y -> if (y < h / 2) 255 else 0 }, Expected(PictureLook.Kind.UNSURE, unsure, 0.640048802f, floatArrayOf(2.78973174f, 1.11017251f, -7.99398613f, 1.81131005f)))
        check("gray 63 with a lighter edge", grayWithEdge(63), Expected(PictureLook.Kind.UNSURE, unsure, 0.846060753f, floatArrayOf(-0.869714499f, -4.61125565f, 0.118846446f, 2.14564228f)))
        check("dark top 48", darkTop(48), Expected(PictureLook.Kind.UNSURE, unsure, 0.498954564f, floatArrayOf(0.209476531f, -6.81397629f, 2.11420321f, 2.24890995f)))
        check("menu grid", menuGrid(), Expected(PictureLook.Kind.MENU, menu, 0.998670399f, floatArrayOf(-5.49310637f, 7.24791765f, -2.76569295f, 0.589875817f)))
        check("spotify-like", spotifyLike(), Expected(PictureLook.Kind.APPS, spotify, 0.999669492f, floatArrayOf(-2.66403246f, -2.06047535f, 6.60417652f, -3.05734205f)))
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
        val unsure = ScreenNet.classify(leansToOther(), w, h)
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
        ScreenNet.classify(leansToOther(), w, h, into)
        ScreenNet.classify(flat(0), w, h, into)
        assertEquals("a reused result forgets the best of the look before", ScreenNet.Screen.UNSURE, into.best)
        ScreenNet.classify(leansToOther(), w, h, into)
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
        val result = ScreenNet.classify(leansToOther(), w, h)
        val logits = ScreenNet.lastLogits()
        assertTrue("the leaning class would be the other app", logits[3] > logits[0] && logits[3] > logits[1] && logits[3] > logits[2])
        assertEquals(ScreenNet.Screen.UNSURE, result.screen)
        assertTrue("confidence ${result.confidence}", result.confidence < ScreenNet.MIN_CONFIDENCE && result.confidence > 0.85f)
        val over = ScreenNet.classify(grayWithEdge(106, 174), w, h)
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
