package com.reau.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

/** The shapes of the drawing, on a ground of [WIDE] by [HIGH], parsed once. */
private class BackupArt(
    val sheet: Path = pathOf("M0 0h26l14 14v38H0z"), val fold: Path = pathOf("M26 0v14h14"), val arrow: Path = pathOf("M13 42V31q0-3 3-3h5M20 23l6 5-6 5z"),
)

private fun pathOf(data: String): Path = PathParser().parsePathString(data).toPath()

/** One phone, the file and another phone. It says nothing that the words under it do not. */
@Composable
internal fun BackupDrawing(modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val art = remember { BackupArt() }
    Canvas(modifier.widthIn(max = WIDE.dp).fillMaxWidth().aspectRatio(WIDE / HIGH)) {
        scale(size.width / WIDE, Offset.Zero) {
            phone(FIRST, colors.onSurface)
            phone(WIDE - FIRST - PHONE, colors.onSurface)
            val dashes = PathEffect.dashPathEffect(floatArrayOf(DASH, GAP))
            for (from in listOf(WAY, WIDE - WAY - LONG)) {
                drawLine(colors.secondary, Offset(from, MIDDLE), Offset(from + LONG, MIDDLE), THIN, pathEffect = dashes)
            }
            translate(SHEET_X, SHEET_Y) {
                drawPath(art.sheet, colors.primary)
                drawPath(art.fold, colors.onPrimary, style = Stroke(2f))
                drawPath(art.arrow, colors.onPrimary, style = Stroke(THIN))
            }
        }
    }
}

private fun DrawScope.phone(left: Float, ink: Color) {
    drawRoundRect(ink, Offset(left, 8f), Size(PHONE, 62f), CornerRadius(7f), style = Stroke(3f))
    drawLine(ink, Offset(left + 13f, 62f), Offset(left + 21f, 62f), THIN)
}

private const val WIDE = 250f
private const val HIGH = 80f
private const val FIRST = 10f
private const val PHONE = 34f
private const val WAY = 54f
private const val LONG = 44f
private const val MIDDLE = 39f
private const val SHEET_X = 105f
private const val SHEET_Y = 13f
private const val THIN = 2.5f
private const val DASH = 4f
private const val GAP = 5f
