package com.reau.app.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import com.reau.app.ui.theme.Carvao
import com.reau.app.ui.theme.Grafite
import com.reau.app.ui.theme.Marfim
import com.reau.app.ui.theme.StatusErro
import com.reau.app.ui.theme.StatusSucesso
import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/** The green dot of where a trip started and the red one of where it ended. They are painted with Android's and Compose's canvas, so what paints them is read here. */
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
    fun `the start is green and the larger one, the arrival red, and where the bike is now neither`() {
        val ink = source("TripInk.kt")
        assertTrue("internal fun DrawScope.startMark(at: Offset, ink: TripInk) = dot(at, START.toPx(), StatusSucesso, ink)" in ink)
        assertTrue("if (arrived) return dot(at, END.toPx(), StatusErro, ink)" in ink)
        assertTrue("private val START = 8.dp" in ink && "private val END = 5.dp" in ink)
        assertTrue("drawCircle(ink.mark, radius, at, style = Stroke(DOT_EDGE.toPx()))" in ink)
        val painter = source("TripPainter.kt")
        assertTrue("private val startDot = paint(StatusSucesso.toArgb())" in painter)
        assertTrue("private val endDot = paint(StatusErro.toArgb())" in painter)
        assertTrue("val radius = if (start) START_DOT else END_DOT" in painter)
        assertTrue("canvas.drawCircle(at.x, at.y, radius, if (start) startDot else endDot)" in painter)
        assertTrue("START_DOT = 18f" in painter && "END_DOT = 11f" in painter)
    }

    @Test
    fun `a trip being recorded has no arrival, on the flat drawing, in three dimensions and in the legend`() {
        assertTrue("val arrived = !ui.current" in source("TripPage.kt"))
        assertTrue("endMark(at(shape.end), ink, arrived)" in source("TripDrawing.kt"))
        assertTrue("endMark(Offset(plot.topX[last], plot.topY[last]), ink, arrived)" in source("TripSolidDrawing.kt"))
        assertTrue("Item(end, SAMPLE) { endMark(center, ink, arrived) }" in source("TripInk.kt"))
        assertTrue("TripLegend(picture.end, picture.arrived, " in source("TripStage.kt"))
    }
}
