package com.reau.app.video

import com.reau.app.video.BarFrames.DAY_APP
import com.reau.app.video.BarFrames.DAY_MAP
import com.reau.app.video.BarFrames.DAY_STAR
import com.reau.app.video.BarFrames.GREY_STAR
import com.reau.app.video.BarFrames.NIGHT_APP
import com.reau.app.video.BarFrames.NIGHT_MAP
import com.reau.app.video.BarFrames.NIGHT_STAR
import com.reau.app.video.BarFrames.frame
import com.reau.app.video.BarFrames.put
import com.reau.app.video.BarLook.Answer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BarLookTest {
    private fun read(rgba: ByteArray, into: BarLook.Result = BarLook.Result()) = BarLook.read(rgba, 64, 40, into)

    @Test
    fun `the four colours of the bar say map or not map, at either side`() {
        for (right in listOf(true, false)) {
            val into = BarLook.Result()
            assertEquals(Answer.MAP, read(frame(DAY_MAP, right), into))
            assertTrue(into.found)
            assertEquals(right, into.atRight)
            assertEquals(listOf(255, 255, 255), listOf(into.red, into.green, into.blue))
            assertEquals(Answer.NOT_MAP, read(frame(DAY_APP, right)))
            assertEquals(Answer.MAP, read(frame(NIGHT_MAP, right, NIGHT_STAR)))
            assertEquals(Answer.NOT_MAP, read(frame(NIGHT_APP, right, NIGHT_STAR)))
        }
    }

    @Test
    fun `the limits of each colour`() {
        fun grey(v: Int) = read(frame(v * 0x010101, star = if (v < 100) NIGHT_STAR else DAY_STAR))
        assertEquals(Answer.MAP, grey(247))
        assertEquals(Answer.UNKNOWN, grey(246))
        assertEquals(Answer.UNKNOWN, grey(244))
        assertEquals(Answer.NOT_MAP, grey(243))
        assertEquals(Answer.NOT_MAP, grey(228))
        assertEquals(Answer.UNKNOWN, grey(227))
        assertEquals(Answer.UNKNOWN, grey(41))
        assertEquals(Answer.NOT_MAP, grey(40))
        assertEquals(Answer.NOT_MAP, grey(22))
        assertEquals(Answer.UNKNOWN, grey(21))
        assertEquals(Answer.UNKNOWN, grey(18))
        assertEquals(Answer.MAP, grey(17))
        assertEquals("a tinted bar is no bar of ours", Answer.UNKNOWN, read(frame(0xE4EFEA)))
    }

    @Test
    fun `the solid bar of the older layouts is unknown, whatever its colour, for it has no star`() {
        for (colour in listOf(0x000000, NIGHT_MAP, NIGHT_APP, DAY_APP, DAY_MAP)) {
            for (right in listOf(true, false)) {
                val into = BarLook.Result()
                assertEquals(Answer.UNKNOWN, read(frame(colour, right, star = emptyList()), into))
                assertFalse(into.found)
            }
        }
        val grey = listOf(Triple(3, 35, 0xC0C0C0), Triple(4, 35, 0xC0C0C0))
        assertEquals("a white icon there is no star", Answer.UNKNOWN, read(frame(0x000000, star = grey)))
    }

    @Test
    fun `the grey star counts on the day's grey of an app only, at either side`() {
        for (right in listOf(true, false)) {
            val into = BarLook.Result()
            assertEquals(Answer.NOT_MAP, read(frame(DAY_APP, right, GREY_STAR), into))
            assertTrue(into.found)
            assertEquals(right, into.atRight)
        }
        for (colour in listOf(DAY_MAP, NIGHT_MAP, NIGHT_APP, 0xE0E0E0, 0xF6F6F6)) {
            val into = BarLook.Result()
            assertEquals(Answer.UNKNOWN, read(frame(colour, star = GREY_STAR), into))
            assertFalse(into.found)
        }
    }

    @Test
    fun `the grey star is its six cells, grey and darker than the bar, the middle ones much darker, and nothing that wide`() {
        fun with(x: Int, y: Int, colour: Int) = read(frame(DAY_APP, star = GREY_STAR.filterNot { it.first == x && it.second == y } + Triple(x, y, colour)))
        for (x in 3..4) {
            for (y in 34..36) assertEquals("without $x,$y", Answer.UNKNOWN, with(x, y, DAY_APP))
            assertEquals("a middle too light", Answer.UNKNOWN, with(x, 35, 0xD4D4D4))
            assertEquals("a tinted tip", Answer.UNKNOWN, with(x, 34, 0xE0C8C8))
        }
        assertEquals("dark at the left flank: an icon, not a star", Answer.UNKNOWN, with(2, 35, 0xA0A0A0))
        assertEquals("dark at the right flank", Answer.UNKNOWN, with(5, 35, 0xA0A0A0))
    }

    @Test
    fun `each colour of the star is asked for`() {
        for (cell in listOf(3 to 34, 3 to 35, 4 to 35, 3 to 36)) {
            // The top needs one of its two cells: take both away.
            val without = NIGHT_STAR.filterNot { (x, y, _) -> y == cell.second && (x == cell.first || y == 34) }
            assertEquals("without $cell", Answer.UNKNOWN, read(frame(NIGHT_MAP, star = without)))
        }
    }

    @Test
    fun `the gaps between the icons are one flat colour, and a few cells off are let be`() {
        fun broken(cells: Int): Answer {
            val rgba = frame(DAY_APP)
            for (i in 0 until cells) put(rgba, 57 + i, 31, 0x2080C0)
            return read(rgba)
        }
        assertEquals(Answer.NOT_MAP, broken(3))
        assertEquals(Answer.UNKNOWN, broken(4))
    }

    @Test
    fun `a blank picture beside the bar, loading or a fade, is unknown`() {
        for (colour in listOf(DAY_MAP, DAY_APP, 0x808080)) {
            val blank = ByteArray(64 * 40 * 4)
            for (y in 0 until 40) for (x in 0 until 64) put(blank, x, y, colour)
            val into = BarLook.Result()
            assertEquals(Answer.UNKNOWN, read(frame(DAY_APP, picture = blank), into))
            assertTrue("the bar was found all the same", into.found)
        }
        assertEquals("a black screen", Answer.UNKNOWN, read(ByteArray(64 * 40 * 4)))
    }

    @Test
    fun `another size or a short array is unknown`() {
        val rgba = frame(DAY_MAP)
        assertEquals(Answer.UNKNOWN, BarLook.read(rgba, 40, 64))
        assertEquals(Answer.UNKNOWN, BarLook.read(rgba.copyOf(rgba.size - 1), 64, 40))
    }

    @Test
    fun `with the bar unknown the net's answer is untouched, and its map is a map`() {
        for (net in PictureLook.Kind.entries) {
            for (best in PictureLook.Kind.entries + null) {
                assertEquals(net, BarLook.join(Answer.UNKNOWN, net, best))
                assertEquals(PictureLook.Kind.MAP, BarLook.join(Answer.MAP, net, best))
            }
        }
    }

    @Test
    fun `not a map keeps the net's menu or app, leaves an unsure menu unsure, and is the apps otherwise`() {
        fun join(net: PictureLook.Kind, best: PictureLook.Kind?) = BarLook.join(Answer.NOT_MAP, net, best)
        assertEquals(PictureLook.Kind.APPS, join(PictureLook.Kind.MAP, PictureLook.Kind.MAP))
        assertEquals(PictureLook.Kind.MENU, join(PictureLook.Kind.MENU, PictureLook.Kind.MENU))
        assertEquals(PictureLook.Kind.APPS, join(PictureLook.Kind.APPS, PictureLook.Kind.APPS))
        assertEquals(PictureLook.Kind.APPS, join(PictureLook.Kind.UNSURE, PictureLook.Kind.MAP))
        assertEquals(PictureLook.Kind.APPS, join(PictureLook.Kind.UNSURE, PictureLook.Kind.APPS))
        assertEquals(PictureLook.Kind.APPS, join(PictureLook.Kind.UNSURE, null))
        assertEquals(PictureLook.Kind.UNSURE, join(PictureLook.Kind.UNSURE, PictureLook.Kind.MENU))
    }
}
