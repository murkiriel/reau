package com.reau.app.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import com.reau.app.ui.theme.Carvao
import com.reau.app.ui.theme.Grafite
import com.reau.app.ui.theme.Marfim
import com.reau.app.ui.theme.StatusErro
import com.reau.app.ui.theme.StatusSucesso
import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The green dot of where a trip started and the red one of where it ended, one of the two colours where they meet. They are painted with Android's and Compose's canvas, so what paints them is read here. */
class TripMarksTest {
    private fun contrast(a: Color, b: Color): Float {
        val (low, high) = listOf(a.luminance(), b.luminance()).sorted()
        return (high + 0.05f) / (low + 0.05f)
    }

    private fun source(file: String) = File("src/main/java/com/reau/app/ui/$file").readText()

    @Test
    fun `both dots, and their edge, stand out from the grounds that they are on`() {
        // The ground of the drawing: Carvão in the dark theme and on what is shared, Marfim in the light one.
        for (ground in listOf(Carvao, Marfim)) for (dot in listOf(StatusSucesso, StatusErro)) assertTrue("$dot on $ground", contrast(dot, ground) >= 3f)
        assertTrue(contrast(Marfim, Carvao) >= 3f && contrast(Grafite, Marfim) >= 3f)
    }

    @Test
    fun `the start is green, the arrival red, both of the same size and edge, and where the bike is now neither`() {
        val marks = source("TripMarks.kt")
        assertTrue("internal fun DrawScope.startMark(at: Offset, ink: TripInk) = dot(at, StatusSucesso, ink)" in marks)
        assertTrue("if (arrived) return dot(at, StatusErro, ink)" in marks)
        assertTrue("drawCircle(color, DOT.toPx(), at)\n    edge(at, ink)" in marks)
        assertTrue("drawCircle(ink.mark, DOT.toPx(), at, style = Stroke(DOT_EDGE.toPx()))" in marks)
        val painter = source("TripPainter.kt")
        assertTrue("private val startDot = paint(StatusSucesso.toArgb())" in painter)
        assertTrue("private val endDot = paint(StatusErro.toArgb())" in painter)
        assertTrue("canvas.drawCircle(at.x, at.y, TripCard.DOT, if (start) startDot else endDot)" in painter)
        assertTrue("canvas.drawCircle(at.x, at.y, TripCard.DOT, dotEdge)" in painter)
    }

    @Test
    fun `one dot is half of each, the start's on the left, on the page and in what is shared`() {
        val marks = source("TripMarks.kt")
        assertTrue("drawArc(StatusSucesso, QUARTER, HALF, useCenter = true, topLeft = corner, size = whole)" in marks)
        assertTrue("drawArc(StatusErro, -QUARTER, HALF, useCenter = true, topLeft = corner, size = whole)" in marks)
        val painter = source("TripPainter.kt")
        assertTrue("QUARTER, HALF, true, startDot)" in painter)
        assertTrue("-QUARTER, HALF, true, endDot)" in painter)
        assertTrue("tripMarks(at(shape.start), at(shape.end), ink, arrived)" in source("TripDrawing.kt"))
        assertTrue("tripMarks(Offset(plot.topX[0], plot.topY[0]), Offset(plot.topX[last], plot.topY[last]), ink, arrived)" in source("TripSolidDrawing.kt"))
    }

    @Test
    fun `they are one when their centres are nearer than a radius, and a trip being recorded has no such one`() {
        assertTrue(tripMarksMeet(0f, 0f, 8f))
        assertTrue(tripMarksMeet(-7.9f, 0f, 8f) && tripMarksMeet(0f, 7.9f, 8f) && tripMarksMeet(5f, -5f, 8f))
        assertFalse(tripMarksMeet(8f, 0f, 8f) || tripMarksMeet(6f, 6f, 8f) || tripMarksMeet(0f, -30f, 8f))
        val marks = source("TripMarks.kt")
        assertTrue("if (arrived && tripMarksMeet(end.x - start.x, end.y - start.y, DOT.toPx())) return splitDot(" in marks)
    }

    @Test
    fun `a trip being recorded has no arrival, on the flat drawing, in three dimensions and for a screen reader`() {
        assertTrue("val arrived = !ui.current" in source("TripPage.kt"))
        assertTrue("a screen reader hears where it started and ended", "trip_start)}, " in source("TripPage.kt"))
        assertTrue("picture.end" in source("TripStage.kt").substringAfter("val ends = ").substringBefore("\n"))
    }
}
