package com.reau.app.video

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [PictureLook] and [ScreenNet] on synthetic pictures only (no frame of anybody's route is in the repository). The pictures are ones the study fed to its
 * independent reference implementation in C (a small program in C, same float32 sums): the expected logits and confidences below come from it, so
 * any change to a weight, a feature or the calibration shows here. What the net gets right on real screens was measured on recorded frames of the Android Auto 17 and 18 (see [PictureLook] and [ScreenNet],
 * which also have the retrainings; the four outputs of 17/11/2026 replaced the three of 10/11/2026, and the retraining of 22/11/2026 and the one of 30/11/2026 changed the weights again: the expected values below are the 30/11 net's, the same pictures run through the same C reference).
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

    /** Black with bars of [bar] (200: white-ish) on the left and on top: about 80% black. With 240 the net is just under the limit of 0,9 (0.870, leaning to the map). */
    private fun bars(bar: Int = 200) = rgba { x, y -> if (x < 8 || y < 4) bar else 0 }

    /** Gray [v] with a frame of [edge] on the left and on top: with [v] 148 and [edge] 122 the net is just over the limit of 0,9 (the map, 0.9097). */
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
        // values of the 30/11 weights; with them white-over-dark is not sure enough (0.878) any more, and the noise, the gradient and the bars are less sure
        // (synthetic pictures, not real screens)
        val nav = ScreenNet.Screen.NAV
        val menu = ScreenNet.Screen.MENU
        val spotify = ScreenNet.Screen.SPOTIFY
        val other = ScreenNet.Screen.OTHER
        val unsure = ScreenNet.Screen.UNSURE
        check("black", flat(0), Expected(PictureLook.Kind.UNSURE, unsure, 0f, floatArrayOf(1.10203767f, 0.996022344f, -5.25121212f, 3.44914317f)))
        check("white", flat(255), Expected(PictureLook.Kind.MAP, nav, 0.998358488f, floatArrayOf(5.31840706f, -3.7514472f, -4.11292887f, -1.21852469f)))
        check("gray 46", flat(46), Expected(PictureLook.Kind.APPS, other, 0.988189161f, floatArrayOf(-1.14986205f, -4.44385576f, -0.784529269f, 4.18448448f)))
        check("noise", noise(), Expected(PictureLook.Kind.UNSURE, unsure, 0.85593307f, floatArrayOf(-3.44928193f, 4.63171434f, 2.84775472f, -5.63984823f)))
        check("gradient", gradient(), Expected(PictureLook.Kind.UNSURE, unsure, 0.820665777f, floatArrayOf(-0.783683062f, 0.197996527f, 2.06136847f, -3.18948889f)))
        check("black with bars", bars(), Expected(PictureLook.Kind.UNSURE, unsure, 0.752942204f, floatArrayOf(2.80864f, -2.08898783f, -4.78570938f, 1.6696918f)))
        check("dark over white", darkOverWhite(), Expected(PictureLook.Kind.MAP, nav, 0.997864485f, floatArrayOf(6.14693213f, -6.036376f, -0.524970651f, -0.901254892f)))
        check("white over dark", rgba { _, y -> if (y < h / 2) 255 else 0 }, Expected(PictureLook.Kind.UNSURE, unsure, 0.877556801f, floatArrayOf(1.28467727f, 0.794622838f, -6.39954519f, 3.73230052f)))
        check("gray 63 with a lighter edge", grayWithEdge(63), Expected(PictureLook.Kind.UNSURE, unsure, 0.686119616f, floatArrayOf(1.00113213f, -5.37177134f, -0.925532341f, 1.92061865f)))
        check("dark top 48", darkTop(48), Expected(PictureLook.Kind.UNSURE, unsure, 0.424615443f, floatArrayOf(1.08133364f, -6.6562233f, 1.45793343f, 1.67672813f)))
        check("menu grid", menuGrid(), Expected(PictureLook.Kind.MENU, menu, 0.999000371f, floatArrayOf(-5.25942469f, 7.26881647f, -1.95646524f, 0.254004121f)))
        check("spotify-like", spotifyLike(), Expected(PictureLook.Kind.APPS, spotify, 0.999933124f, floatArrayOf(-3.96937037f, -2.19123268f, 7.86705112f, -3.12442207f)))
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
    fun `only Spotify and the other app are apps for the net`() {
        assertEquals(listOf(ScreenNet.Screen.SPOTIFY, ScreenNet.Screen.OTHER), ScreenNet.Screen.entries.filter { it.isApps })
    }

    @Test
    fun `a picture that is not sure enough (confidence under 0,9) is unsure, not the class it leans to`() {
        val result = ScreenNet.classify(bars(240), w, h)
        val logits = ScreenNet.lastLogits()
        assertTrue("the leaning class would be the map", logits[0] > logits[1] && logits[0] > logits[2] && logits[0] > logits[3])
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
