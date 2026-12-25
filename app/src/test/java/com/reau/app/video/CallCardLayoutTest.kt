package com.reau.app.video

import com.reau.app.dash.CallRole
import com.reau.app.dash.CallSpan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sqrt

/**
 * Where the call card goes on the dash's 526×300 frame and how its words are measured ([CallCardLayout]; the drawing itself is a bitmap that the unit tests cannot
 * make): at the top, centred, whole on the round glass with room to spare, over the volume card and the legend, and the name's fit. [OverlayRules] says which one is drawn.
 */
class CallCardLayoutTest {
    @Test
    fun `the pill is 236 by 56, centred across and 28 px from the top`() {
        assertEquals(236, CallCardLayout.WIDTH)
        assertEquals(56, CallCardLayout.HEIGHT)
        assertEquals(145, CallCardLayout.X)
        assertEquals(DashGlass.FRAME_W / 2 - 118, CallCardLayout.X)
        assertEquals(28, CallCardLayout.Y)
        assertEquals(84, CallCardLayout.Y + CallCardLayout.HEIGHT)
        assertEquals("centred", DashGlass.FRAME_W - (CallCardLayout.X + CallCardLayout.WIDTH), CallCardLayout.X)
    }

    @Test
    fun `the four rounded corners are at least 4 px inside the glass`() {
        val r = CallCardLayout.RADIUS.toDouble()
        val reach = r * cos(Math.PI / 4)
        val left = CallCardLayout.X.toDouble()
        val right = left + CallCardLayout.WIDTH
        val top = CallCardLayout.Y.toDouble()
        val bottom = top + CallCardLayout.HEIGHT
        val points = listOf(
            left + r - reach to top + r - reach,
            right - r + reach to top + r - reach,
            left + r - reach to bottom - r + reach,
            right - r + reach to bottom - r + reach,
        )
        for ((x, y) in points) {
            assertTrue("($x, $y) is on the glass", DashGlass.isVisible(x, y))
            val dx = x - DashGlass.CENTER_X
            val dy = y - DashGlass.CENTER_Y
            val room = DashGlass.RADIUS - sqrt(dx * dx + dy * dy)
            assertTrue("($x, $y) has only $room px to the edge of the glass", room >= 4.0)
        }
        assertEquals("all of the pill shows", 1.0, DashGlass.visibleFraction(RectPx(CallCardLayout.X, CallCardLayout.Y, CallCardLayout.WIDTH, CallCardLayout.HEIGHT)), 0.0001)
    }

    @Test
    fun `everything in the pill is inside it, the handset left of the words and the name under the small line`() {
        assertEquals(12, CallCardLayout.ICON_X)
        assertEquals(16, CallCardLayout.ICON_Y)
        assertEquals(24, CallCardLayout.ICON)
        assertTrue(CallCardLayout.ICON_X + CallCardLayout.ICON <= CallCardLayout.TEXT_X)
        assertTrue(CallCardLayout.ICON_Y + CallCardLayout.ICON <= CallCardLayout.HEIGHT)
        assertEquals(46, CallCardLayout.TEXT_X)
        assertEquals("the words end 224 px from the left edge, 12 px from the right", 224, CallCardLayout.TEXT_X + CallCardLayout.TEXT_MAX_W)
        assertEquals(178, CallCardLayout.TEXT_MAX_W)
        assertEquals(21, CallCardLayout.HINT_BASELINE)
        assertEquals(46, CallCardLayout.NAME_BASELINE)
        assertTrue("the name's baseline is under the small line's", CallCardLayout.NAME_BASELINE > CallCardLayout.HINT_BASELINE + CallCardLayout.NAME_LETTERS_MIN * 0.5f)
        assertTrue("and inside the pill", CallCardLayout.NAME_BASELINE < CallCardLayout.HEIGHT)
        assertEquals(14f, CallCardLayout.HINT_LETTERS, 0f)
        assertEquals(23f, CallCardLayout.NAME_LETTERS, 0f)
        assertEquals(19f, CallCardLayout.NAME_LETTERS_MIN, 0f)
    }

    @Test
    fun `the call card is over the volume card's place, which wins while it shows, and over the legend, which is not drawn on a call`() {
        val volumeBottom = VolumeCardLayout.Y + VolumeCardLayout.HEIGHT
        assertTrue("the two share rows ($volumeBottom is past ${CallCardLayout.Y})", volumeBottom > CallCardLayout.Y)
        val (width, height) = LegendLayout.size(widest = 400f, lines = 5)
        val (_, legendY) = LegendLayout.corner(width, height)
        assertTrue("the legend's top ($legendY) is above the pill's bottom", legendY < CallCardLayout.Y + CallCardLayout.HEIGHT)
    }

    @Test
    fun `the volume card wins over the call card, the call card over the legend`() {
        assertEquals(OverlayRules.Drawn(volume = false, call = false, legend = false), OverlayRules.drawn(volume = false, call = false, legend = false))
        assertEquals("a call alone", OverlayRules.Drawn(volume = false, call = true, legend = false), OverlayRules.drawn(volume = false, call = true, legend = false))
        assertEquals("a call and a volume step: only the volume", OverlayRules.Drawn(volume = true, call = false, legend = false), OverlayRules.drawn(volume = true, call = true, legend = false))
        assertEquals("the volume card gone: the call is back", OverlayRules.Drawn(volume = false, call = true, legend = false), OverlayRules.drawn(volume = false, call = true, legend = false))
        assertEquals("a call and the legend: only the call", OverlayRules.Drawn(volume = false, call = true, legend = false), OverlayRules.drawn(volume = false, call = true, legend = true))
        assertEquals("the legend with no call", OverlayRules.Drawn(volume = false, call = false, legend = true), OverlayRules.drawn(volume = false, call = false, legend = true))
        assertEquals("the volume card and the legend with no call both show", OverlayRules.Drawn(volume = true, call = false, legend = true), OverlayRules.drawn(volume = true, call = false, legend = true))
        assertEquals("a call under a volume card still keeps the legend away", OverlayRules.Drawn(volume = true, call = false, legend = false), OverlayRules.drawn(volume = true, call = true, legend = true))
    }

    /** A font of [per] pixels for each character at 20 px, growing with the size. */
    private fun width(per: Float): (String, Float) -> Float = { text, letters -> text.length * per * letters / 20f }

    @Test
    fun `a name that fits keeps the biggest letters`() {
        val fit = CallCardLayout.fitName("Ana", width(10f))
        assertEquals(NameFit("Ana", 23f), fit)
        // 178 px at 23 px letters: 15 characters of 10 px per 20 px letters is 172.5, so it still fits
        assertEquals(NameFit("A".repeat(15), 23f), CallCardLayout.fitName("A".repeat(15), width(10f)))
    }

    @Test
    fun `a name a little too wide is squeezed a pixel of letters at a time down to 19`() {
        // 16 characters: 184 px at 23, 176 at 22 (16 * 10 * 22 / 20 = 176): fits at 22
        assertEquals(NameFit("A".repeat(16), 22f), CallCardLayout.fitName("A".repeat(16), width(10f)))
        // 18 characters: 207 at 23, 198 at 22, 189 at 21, 180 at 20, 171 at 19: fits only at 19
        assertEquals(NameFit("A".repeat(18), 19f), CallCardLayout.fitName("A".repeat(18), width(10f)))
    }

    @Test
    fun `a name too wide even at 19 is cut with an ellipsis at 19 and fits`() {
        val name = "Maria Eduarda da Silva Santos"
        val fit = CallCardLayout.fitName(name, width(10f))
        assertEquals(19f, fit.letters, 0f)
        assertTrue(fit.text, fit.text.endsWith("…"))
        assertTrue(fit.text, name.startsWith(fit.text.removeSuffix("…").trimEnd()))
        assertTrue("fits", width(10f)(fit.text, fit.letters) <= CallCardLayout.TEXT_MAX_W)
        val base = fit.text.removeSuffix("…")
        val longer = width(10f)(name.substring(0, base.length + 2) + "…", fit.letters)
        assertTrue("and two more letters would not: $longer", longer > CallCardLayout.TEXT_MAX_W)
        assertFalse("no space before the ellipsis", fit.text.endsWith(" …"))
    }

    @Test
    fun `a long name is never cut inside what reads as one character, and keeps all the whole ones that fit`() {
        val characters = mapOf(
            "flag" to "\uD83C\uDDE7\uD83C\uDDF7",
            "family" to "\uD83D\uDC68\u200D\uD83D\uDC69\u200D\uD83D\uDC67\u200D\uD83D\uDC66",
            "skin tone" to "\uD83D\uDC4D\uD83C\uDFFD",
            "Thai with its marks" to "ที่",
            "Hindi with its marks" to "हूँ",
            "Hindi with a vowel sign" to "कि",
            "Latin with a combining accent" to "e\u0301",
        )
        // 10 px per unit at 20 px is 9.5 at 19: 17 units and the ellipsis fit 178 px. One letter more in front at a time puts that limit on every unit of the character
        for ((what, one) in characters) for (first in 1..17) {
            val name = "A".repeat(first) + one.repeat(10)
            val whole = (17 - first) / one.length
            assertEquals("$what after $first", NameFit("A".repeat(first) + one.repeat(whole) + "…", 19f), CallCardLayout.fitName(name, width(10f)))
        }
    }

    /** [CallCardLayout.fitName] as it was while it could leave half of an emoji before the ellipsis, to hold today's against. */
    private fun asItWas(name: String, widthOf: (String, Float) -> Float): NameFit {
        val letters = generateSequence(23f) { it - 1f }.takeWhile { it >= 19f }.firstOrNull { widthOf(name, it) <= 178 }
        if (letters != null) return NameFit(name, letters)
        return NameFit((name.length downTo 1).map { name.substring(0, it).trimEnd() + "…" }.firstOrNull { widthOf(it, 19f) <= 178 } ?: "…", 19f)
    }

    @Test
    fun `a long name is never cut in the middle of an emoji, and keeps all the whole ones that fit`() {
        val bike = "\uD83C\uDFCD"
        var halves = 0
        // One letter more at a time: the cut falls on the first half of a pair, then on the second
        for (first in 10..20) {
            val name = "A".repeat(first) + bike.repeat(6)
            val fit = CallCardLayout.fitName(name, width(10f))
            val kept = fit.text.removeSuffix("…")
            assertEquals(19f, fit.letters, 0f)
            assertTrue(fit.text, fit.text.endsWith("…") && name.startsWith(kept))
            assertTrue("$first letters: half an emoji is left", kept.codePoints().noneMatch { it in 0xD800..0xDFFF })
            assertTrue("$first letters: it fits", width(10f)(fit.text, 19f) <= 178)
            val next = name.substring(0, name.offsetByCodePoints(kept.length, 1))
            assertTrue("$first letters: one more whole one would not fit", width(10f)("$next…", 19f) > 178)
            if (asItWas(name, width(10f)).text.dropLast(1).last().isHighSurrogate()) halves++
        }
        assertTrue("the old cut left halves ($halves)", halves >= 3)
    }

    @Test
    fun `a name that fits, or whose characters are one unit each, is written as it always was`() {
        val plain = listOf(
            "Maria Eduarda da Silva Santos", "José Antônio Conceição", "Ana  Lúcia   (trabalho)", "+55 11 98765-4321", "김민수 오토바이 정비소",
            "Jean-François Lefèvre", "Müller & Söhne GmbH", "الأخ محمد", "☎ ❤ ½",
        )
        var cut = 0
        for (per in listOf(3f, 6f, 8.5f, 10f, 14f, 25f, 90f, 200f)) {
            for (name in plain) for (length in 0..60) {
                val some = name.repeat(6).take(length)
                val was = asItWas(some, width(per))
                assertEquals("$some at $per", was, CallCardLayout.fitName(some, width(per)))
                if (was.text != some) cut++
            }
            for (name in listOf("Zé \uD83C\uDFCD", "\uD83C\uDFCD\uD83C\uDFCD", "Ana \u2764\uFE0F", "\uD83D\uDC68\u200D\uD83D\uDD27 Oficina")) {
                val was = asItWas(name, width(per))
                if (was.text == name) assertEquals("$name at $per", was, CallCardLayout.fitName(name, width(per)))
            }
        }
        assertTrue("many of them were cut ($cut)", cut > 1_000)
    }

    @Test
    fun `an absurdly wide font leaves the ellipsis alone, an empty name stays empty`() {
        assertEquals(NameFit("…", 19f), CallCardLayout.fitName("Ana", width(1_000f)))
        assertEquals(NameFit("", 23f), CallCardLayout.fitName("", width(10f)))
    }

    @Test
    fun `the small line is squeezed sideways to the room and not cut`() {
        assertEquals(1f, CallCardLayout.lineScale(178f), 0f)
        assertEquals(1f, CallCardLayout.lineScale(120f), 0f)
        assertEquals(0.5f, CallCardLayout.lineScale(356f), 0.0001f)
        assertEquals(1f, CallCardLayout.lineScale(0f), 0f)
    }

    @Test
    fun `the line's width counts the shapes of the answer, the decline and the end with their gaps`() {
        val each = { text: String -> text.length * 7f }
        val shape = CallCardLayout.MARK_W + CallCardLayout.MARK_GAP
        assertEquals(7f * 7, CallCardLayout.lineWidth(listOf(CallSpan("Chamado", CallRole.HINT)), each), 0f)
        assertEquals(7f * 4 + shape, CallCardLayout.lineWidth(listOf(CallSpan("Ende", CallRole.END)), each), 0f)
        val ringing = listOf(CallSpan("Atender", CallRole.ANSWER), CallSpan(" · ", CallRole.HINT), CallSpan("Recusar", CallRole.DECLINE))
        assertEquals(7f * 17 + 2 * shape, CallCardLayout.lineWidth(ringing, each), 0.001f)
        assertEquals(12f, shape, 0f)
        assertTrue(CallCardLayout.hasMark(CallRole.ANSWER) && CallCardLayout.hasMark(CallRole.DECLINE) && CallCardLayout.hasMark(CallRole.END))
        assertFalse(CallCardLayout.hasMark(CallRole.HINT))
        assertFalse("the missed call's words have no shape", CallCardLayout.hasMark(CallRole.MISSED))
        assertEquals(7f * 15, CallCardLayout.lineWidth(listOf(CallSpan("Chamada perdida", CallRole.MISSED)), each), 0f)
    }
}
