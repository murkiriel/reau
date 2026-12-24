package com.reau.app.video

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [ScreenNetBar] against the reference in Python on synthetic pictures ([ScreenNetBarVectors], written with the tables), and which net [PictureLook] asks.
 * Nothing here depends on the weights: a new model brings its own vectors.
 */
class ScreenNetBarTest {
    private val w = ScreenNet.SAMPLE_W
    private val h = ScreenNet.SAMPLE_H

    private fun rgb(pixel: (x: Int, y: Int) -> IntArray): ByteArray = ByteArray(w * h * 4).also { px ->
        for (y in 0 until h) for (x in 0 until w) {
            val o = (y * w + x) * 4
            val v = pixel(x, y)
            px[o] = v[0].toByte(); px[o + 1] = v[1].toByte(); px[o + 2] = v[2].toByte(); px[o + 3] = 0xFF.toByte()
        }
    }

    private fun gray(pixel: (x: Int, y: Int) -> Int) = rgb { x, y -> pixel(x, y).let { intArrayOf(it, it, it) } }

    private fun noise(): ByteArray {
        var s = 12345L
        val bytes = IntArray(w * h * 3) {
            s = (s * 1103515245L + 12345L) and 0x7fffffffL
            ((s shr 16) and 0xff).toInt()
        }
        return rgb { x, y -> val o = (y * w + x) * 3; intArrayOf(bytes[o], bytes[o + 1], bytes[o + 2]) }
    }

    private fun framed(inside: Int, edge: Int) = gray { x, y -> if (x < 8 || y < 4) edge else inside }

    private fun blackPixels(n: Int) = gray { x, y -> if (y * w + x < n) 0 else 255 }

    private val pictures: Map<String, () -> ByteArray> = mapOf(
        "app:black" to { gray { _, _ -> 0 } },
        "app:white" to { gray { _, _ -> 255 } },
        "app:gray46" to { gray { _, _ -> 46 } },
        "app:noise" to ::noise,
        "app:gradient" to { gray { x, y -> (x * 7 + y * 3) % 256 } },
        "app:blackbars" to { framed(0, 200) },
        "app:darkoverwhite" to { gray { _, y -> if (y < 20) 0 else 255 } },
        "app:whiteoverdark" to { gray { _, y -> if (y < 20) 255 else 0 } },
        "app:gray63edge" to { framed(63, 96) },
        "app:darktop48" to { gray { _, y -> if (y < 20) 48 else 88 } },
        "app:menugrid" to { gray { x, y -> if (x % 8 in 2..5 && y % 8 in 2..5) 240 else 0 } },
        "app:spotifylike" to {
            rgb { x, y ->
                when {
                    y < 19 -> intArrayOf(45, 81, 17)
                    x in 18..44 && y >= 22 -> intArrayOf(251, 7, 234)
                    else -> intArrayOf(127, 104, 18)
                }
            }
        },
        "app:leanstoother" to { framed(40, 96) },
        "app:gray106edge" to { framed(106, 174) },
        "pretos2355" to { blackPixels(2355) },
        "pretos2356" to { blackPixels(2356) },
        "listras_x12" to { gray { x, _ -> 100 + 12 * (x % 2) } },
        "listras_y12" to { gray { _, y -> 100 + 12 * (y % 2) } },
        "xadrez" to { gray { x, y -> 255 * ((x + y) % 2) } },
        "grade13x9" to { gray { x, y -> if (x % 13 < 5 && y % 9 < 4) 255 else 20 } },
        "grade20x12" to { gray { x, y -> if (x % 20 < 8 && y % 12 < 6) 230 else 30 } },
    )

    @Test
    fun `its logits, class and confidence are the reference's, bit for bit`() {
        assertEquals("the vectors are of the tables in use", ScreenNetBar.MODEL, ScreenNetBarVectors.MODEL)
        assertEquals(pictures.keys, ScreenNetBarVectors.rows.map { it.name }.toSet())
        val result = ScreenNet.Result()
        for (row in ScreenNetBarVectors.rows) {
            ScreenNetBar.classify(pictures.getValue(row.name)(), w, h, result)
            assertArrayEquals(row.name, row.logits, ScreenNetBar.lastLogits().map { it.toRawBits() }.toIntArray())
            assertEquals(row.name, row.screen, result.screen.ordinal)
            assertEquals(row.name, row.confidence, result.confidence.toRawBits())
        }
    }

    @Test
    fun `the class that almost won is kept when it is not sure, and a gated picture has none`() {
        val result = ScreenNet.Result()
        for (row in ScreenNetBarVectors.rows) {
            ScreenNetBar.classify(pictures.getValue(row.name)(), w, h, result)
            val first = ScreenNetBar.lastLogits().let { l -> l.indices.maxBy { l[it] } }
            val expected = when {
                result.confidence <= 0f -> ScreenNet.Screen.UNSURE
                result.screen != ScreenNet.Screen.UNSURE -> result.screen
                else -> ScreenNet.Screen.entries[first]
            }
            assertEquals(row.name, expected, result.best)
        }
    }

    @Test
    fun `another size or a short array is unsure`() {
        val result = ScreenNet.Result()
        for ((bytes, width, height) in listOf(Triple(noise(), 40, 64), Triple(ByteArray(100), w, h), Triple(noise(), w, h - 1))) {
            ScreenNetBar.classify(noise(), w, h, result)
            ScreenNetBar.classify(bytes, width, height, result)
            assertEquals(ScreenNet.Screen.UNSURE, result.screen)
            assertEquals(ScreenNet.Screen.UNSURE, result.best)
            assertEquals(0f, result.confidence)
        }
    }

    @Test
    fun `PictureLook asks the net of before unless told to ask the bar's`() {
        val picture = noise()
        val before = ScreenNet.classify(picture, w, h)
        val bars = ScreenNetBar.classify(picture, w, h, ScreenNet.Result())
        assertNotEquals("the two nets differ on this picture", before.confidence, bars.confidence)
        val into = ScreenNet.Result()
        PictureLook.of(picture, w, h, into)
        assertEquals(before.confidence, into.confidence)
        PictureLook.of(picture, w, h, into, barNet = true)
        assertEquals(bars.confidence, into.confidence)
        PictureLook.of(picture, w, h, into, barNet = false)
        assertEquals(before.confidence, into.confidence)
    }

    @Test
    fun `its kind is read from its class as the other net's is`() {
        for (row in ScreenNetBarVectors.rows) {
            val expected = when (ScreenNet.Screen.entries[row.screen]) {
                ScreenNet.Screen.NAV -> PictureLook.Kind.MAP
                ScreenNet.Screen.MENU -> PictureLook.Kind.MENU
                ScreenNet.Screen.SPOTIFY, ScreenNet.Screen.OTHER -> PictureLook.Kind.APPS
                ScreenNet.Screen.UNSURE -> PictureLook.Kind.UNSURE
            }
            assertEquals(row.name, expected, PictureLook.of(pictures.getValue(row.name)(), w, h, barNet = true))
        }
        assertTrue(ScreenNetBarVectors.rows.map { it.screen }.toSet().size > 1)
    }
}
