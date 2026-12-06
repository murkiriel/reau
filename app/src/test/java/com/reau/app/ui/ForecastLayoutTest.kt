package com.reau.app.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The columns of a line of the Clima screen: the pill sits just before the icon, and the day's name still has its room on the owner's phone. */
class ForecastLayoutTest {
    private val columns = ForecastLayout.Column.values().toList()

    @Test
    fun `the pill is just before the icon, and a dry line has none`() {
        assertEquals(
            listOf(ForecastLayout.Column.LABEL, ForecastLayout.Column.PILL, ForecastLayout.Column.ICON, ForecastLayout.Column.CHANCE,
                ForecastLayout.Column.FIRST, ForecastLayout.Column.SECOND),
            ForecastLayout.columns(hasPill = true, hasSecond = true),
        )
        assertEquals(
            listOf(ForecastLayout.Column.LABEL, ForecastLayout.Column.ICON, ForecastLayout.Column.CHANCE, ForecastLayout.Column.FIRST),
            ForecastLayout.columns(hasPill = false, hasSecond = false),
        )
        val withRain = ForecastLayout.columns(hasPill = true, hasSecond = false)
        assertEquals(withRain.indexOf(ForecastLayout.Column.ICON) - 1, withRain.indexOf(ForecastLayout.Column.PILL))
        assertEquals("the hour or the day's name stays first", ForecastLayout.Column.LABEL, withRain.first())
        for (hasPill in listOf(true, false)) for (hasSecond in listOf(true, false)) {
            val line = ForecastLayout.columns(hasPill, hasSecond)
            // Everything from the icon on is the same, with or without the pill: the icon stays in its column.
            assertEquals(columns.filter { it >= ForecastLayout.Column.ICON && (hasSecond || it != ForecastLayout.Column.SECOND) }, line.dropWhile { it != ForecastLayout.Column.ICON })
        }
    }

    @Test
    fun `on 432 dp at font scale 1_15 the day's name has its room, with the longest pill and the days' two temperatures`() {
        val room = ForecastLayout.roomDp(432.0)
        assertEquals(366.0, room, 0.0)
        // "Dom. 22/11" is 10 characters; "0,6 mm" and "120 mm" are 6.
        val days = ForecastLayout.neededDp(1.15, labelCharacters = 10, pillCharacters = 6, hasSecond = true)
        assertTrue("the days' line needs $days of $room", days <= room - 10.0)
        val hours = ForecastLayout.neededDp(1.15, labelCharacters = 5, pillCharacters = 6, hasSecond = false)
        assertTrue("the hours' line needs $hours of $room", hours <= room - 100.0)
        // Without the pill the line is shorter by the pill and its gap.
        assertTrue(ForecastLayout.neededDp(1.15, 10, 0, true) < days - 55.0)
    }

    @Test
    fun `the screen draws the columns this order says, and the pill never breaks or takes a colour of its own`() {
        val screen = java.io.File("src/main/java/com/reau/app/ui/WeatherScreen.kt").readText()
        assertTrue(screen.contains("ForecastLayout.columns(pill != null, hasSecond)"))
        assertTrue(screen.contains("background(status.rainChip, CircleShape)"))
        assertTrue(screen.contains("Text(pill.written, style = MaterialTheme.typography.labelSmall, color = status.rainText, maxLines = 1, softWrap = false)"))
        assertTrue("no ruler is left", !screen.contains("RainRuler"))
    }

    @Test
    fun `the pill's tag comes before the clearing of its semantics, which would clear it too`() {
        // A tag after clearAndSetSemantics is cleared with the rest (28/11/2026: WeatherScreenTest did not find the pill on the emulator).
        val screen = java.io.File("src/main/java/com/reau/app/ui/WeatherScreen.kt").readText()
        assertTrue(screen.contains("Modifier.testTag(tag).clearAndSetSemantics { contentDescription = described }"))
        assertTrue("no tag after the clearing", !Regex("""clearAndSetSemantics \{[^}]*\}\.testTag""").containsMatchIn(screen))
    }

    // The owner's phone: 432 dp, 1080 px wide (2.5 px per dp). A letter is 0.55 em, the model of this file's other tests; the app does the real measure.
    private val density = 2.5f
    private fun widths(scale: Double, label: Int, pill: Int, second: Boolean): ForecastLayout.Widths {
        fun px(chars: Int, sp: Double) = (chars * 0.55 * sp * scale * density).toInt()
        return ForecastLayout.Widths((px(label, 14.0) * 1.08).toInt(), if (pill > 0) px(pill, 11.0) else 0, px(5, 14.0), px(5, 14.0), if (second) px(5, 14.0) else 0)
    }

    @Test
    fun `the pieces in px agree with the model in dp`() {
        val dp = ForecastLayout.neededDp(1.15, 10, 6, hasSecond = true)
        assertEquals(dp, ForecastLayout.neededPx(widths(1.15, 10, 6, true), density) / density.toDouble(), 3.0)
    }

    @Test
    fun `on 400 dp of group the lines stay on one line up to the owner's font of 1_15 and beyond, until the widest does not fit`() {
        val group = 400f
        for (scale in listOf(1.0, 1.15)) {
            assertTrue(
                "font $scale",
                !ForecastLayout.twoLines(listOf(widths(scale, 10, 6, true), widths(scale, 10, 0, true), widths(scale, 5, 6, false)), density, group),
            )
        }
        assertTrue("font 2.0, the days with a pill", ForecastLayout.twoLines(listOf(widths(2.0, 10, 6, true)), density, group))
        // At 1.5 a day with no rain still fits one line, a day with a pill does not: the widest decides for the whole group.
        assertTrue("font 1.5, a dry day alone", !ForecastLayout.twoLines(listOf(widths(1.5, 10, 0, true)), density, group))
        assertTrue("font 1.5: all the days of the group go on two lines if one does", ForecastLayout.twoLines(listOf(widths(1.5, 10, 0, true), widths(1.5, 10, 6, true)), density, group))
    }

    @Test
    fun `the hours, with one temperature, still fit one line at font 1_5 on 400 dp, where the days with a pill do not`() {
        assertTrue(!ForecastLayout.twoLines(listOf(widths(1.5, 5, 6, false)), density, 400f))
        assertTrue(ForecastLayout.twoLines(listOf(widths(1.5, 10, 6, true)), density, 400f))
    }

    @Test
    fun `a line that fills the room exactly stays on one line, one pixel more and it goes on two`() {
        val room = ForecastLayout.lineRoomDp(400f)
        assertEquals(366f, room, 0f)
        val w = ForecastLayout.Widths(1000, 0, 0, 0, 0)
        val needed = ForecastLayout.neededPx(w, 1f)
        val label = (1000 + (room - needed)).toInt()
        assertTrue(!ForecastLayout.twoLines(listOf(ForecastLayout.Widths(label, 0, 0, 0, 0)), 1f, 400f))
        assertTrue(ForecastLayout.twoLines(listOf(ForecastLayout.Widths(label + 1, 0, 0, 0, 0)), 1f, 400f))
    }

    @Test
    fun `on two lines the name is alone on the first, and the pill is still just before the icon`() {
        val under = ForecastLayout.underLabel(hasPill = true, hasSecond = true)
        assertEquals(
            listOf(
                listOf(ForecastLayout.Column.PILL, ForecastLayout.Column.ICON, ForecastLayout.Column.CHANCE),
                listOf(ForecastLayout.Column.FIRST, ForecastLayout.Column.SECOND),
            ),
            under,
        )
        assertEquals(
            listOf(listOf(ForecastLayout.Column.ICON, ForecastLayout.Column.CHANCE), listOf(ForecastLayout.Column.FIRST)),
            ForecastLayout.underLabel(hasPill = false, hasSecond = false),
        )
        assertEquals("no column is lost", ForecastLayout.columns(true, true).toSet(), (under.flatten() + ForecastLayout.Column.LABEL).toSet())
    }

    @Test
    fun `at font 2_0 on 400 dp each half of the second line of a day fits whole, so the flow breaks only between them`() {
        val w = widths(2.0, 10, 6, true)
        val room = ForecastLayout.lineRoomDp(400f) * density
        val pillIconChance = w.pillPx + (2 * (ForecastLayout.PILL_PADDING + ForecastLayout.PILL_BORDER) + ForecastLayout.PILL_TO_ICON) * density +
            (ForecastLayout.ICON + ForecastLayout.ICON_TO_CHANCE) * density + maxOf(ForecastLayout.CHANCE_MIN * density, w.chancePx.toFloat())
        val temperatures = ForecastLayout.FIRST_GAP * density + maxOf(ForecastLayout.TEMP_MIN * density, w.firstPx.toFloat()) +
            ForecastLayout.SECOND_GAP * density + maxOf(ForecastLayout.TEMP_MIN * density, w.secondPx.toFloat())
        assertTrue("the pill, the icon and the chance need $pillIconChance of $room", pillIconChance <= room)
        assertTrue("the temperatures need $temperatures of $room", temperatures <= room)
    }

    @Test
    fun `two lines with the same texts are equal, so the measure of a group is remembered between recompositions`() {
        fun line() = ForecastTexts("14h", "2,4 mm", "60%", "21°", "15°")
        assertEquals(line(), line())
        assertEquals(line().hashCode(), line().hashCode())
        assertEquals(listOf(line(), line()), listOf(line(), line()))
        assertNotEquals(line(), ForecastTexts("14h", "2,4 mm", "60%", "22°", "15°"))
        assertNotEquals(line(), ForecastTexts("14h", "2,4 mm", "60%", "21°", null))
    }

    @Test
    fun `the lines of a group are drawn alike and the screen measures the group`() {
        val screen = java.io.File("src/main/java/com/reau/app/ui/WeatherScreen.kt").readText()
        assertTrue(screen.contains("val twoLines = forecastTwoLines(texts, maxWidth.value)"))
        assertTrue(screen.contains("ForecastLine(e, twoLines)"))
        assertTrue(screen.contains("ForecastLayout.underLabel(pill != null, hasSecond)"))
        assertTrue("one group of the hours and one of the days", screen.contains("\"group_weather_hours\"") && screen.contains("\"group_weather_days\""))
        val fit = java.io.File("src/main/java/com/reau/app/ui/ForecastTexts.kt").readText()
        assertTrue(fit.contains("ForecastLayout.twoLines("))
        assertTrue(fit.contains("measurer.measure(text, style, softWrap = false, maxLines = 1).size.width"))
        for (piece in listOf("wide(it.label, labelStyle)", "wide(it.pill, pillStyle)", "wide(it.chance, chanceStyle)", "wide(it.first, firstStyle)", "wide(it.second, chanceStyle)")) {
            assertTrue(piece, fit.contains(piece))
        }
    }
}
