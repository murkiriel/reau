@file:Suppress("TooManyFunctions") // one small function per piece of the drawing

package com.reau.app.ui.season

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

private const val TURN = 2f * PI.toFloat()
private fun Float.degrees(): Float = this * 180f / PI.toFloat()
private fun line(width: Float) = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round)

/** Draws [block] with its origin at ([x], [y]), turned by [turn] (radians) and scaled. */
@Suppress("LongParameterList") // a place, a turn and a size
internal inline fun DrawScope.at(
    x: Float, y: Float, turn: Float = 0f, scaleX: Float = 1f, scaleY: Float = scaleX, block: DrawScope.() -> Unit,
) = withTransform({
    translate(x, y)
    rotate(turn * 180f / PI.toFloat(), Offset.Zero)
    scale(scaleX, scaleY, Offset.Zero)
}, block)

private inline fun DrawScope.shape(color: Color, alpha: Float = 1f, build: Path.() -> Unit) = drawPath(Path().apply(build), color, alpha)
private inline fun DrawScope.stroke(color: Color, width: Float, build: Path.() -> Unit) = drawPath(Path().apply(build), color, style = line(width))
private fun DrawScope.dot(color: Color, r: Float, x: Float, y: Float, alpha: Float = 1f) = drawCircle(color, r, Offset(x, y), alpha)

/** The Santa hat, its origin at the middle of the brim; [sway] turns the tip (radians). The tip falls to the right: a negative scaleX sends it to the left. */
internal fun DrawScope.santaHat(sway: Float) {
    fun turned(dx: Float, dy: Float) = Offset(3f + dx * cos(sway) - dy * sin(sway), -12.5f + dx * sin(sway) + dy * cos(sway))
    val tip = turned(9.6f, 7.6f)
    val a = turned(5f, -2.6f)
    val b = turned(9.4f, 1.5f)
    val c = turned(6.4f, 3f)
    val d = turned(4.4f, 1.4f)
    shape(SeasonInk.red) {
        moveTo(-7.6f, -1.5f)
        cubicTo(-7.4f, -8f, -4f, -14.6f, 1.6f, -15f)
        cubicTo(a.x, a.y - 0.4f, b.x, b.y, tip.x, tip.y)
        cubicTo(c.x, c.y, d.x, d.y, 5.6f, -8f)
        cubicTo(7f, -6f, 7.5f, -4f, 7.6f, -1.5f)
        close()
    }
    shape(SeasonInk.darkRed, 0.75f) {
        moveTo(5.6f, -8f)
        cubicTo(d.x, d.y, c.x, c.y, tip.x, tip.y)
        cubicTo(c.x - 1.6f, c.y - 2.2f, 3f, -12.5f, 1.5f, -10.5f)
        cubicTo(3.4f, -9.8f, 4.6f, -9f, 5.6f, -8f)
    }
    for (i in -4..4) dot(SeasonInk.white, if (i % 2 == 0) 2.4f else 2.15f, i * 2f, -0.6f + abs(i) * 0.09f)
    for (i in -3..3 step 2) dot(SeasonInk.fur, 0.85f, i * 2f + 0.6f, 0.7f, 0.55f)
    for (i in 0 until 7) dot(SeasonInk.white, 1.45f, tip.x + cos(i / 7f * TURN) * 1.25f, tip.y + sin(i / 7f * TURN) * 1.25f)
}

/** A present, its origin at the middle of the bottom. */
internal fun DrawScope.present(paper: Color, ribbon: Color) {
    drawRect(paper, Offset(-3.3f, -5.2f), Size(6.6f, 5.2f))
    drawRect(Color.Black, Offset(1.4f, -5.2f), Size(1.9f, 5.2f), 0.13f)
    drawRect(paper, Offset(-3.7f, -6.3f), Size(7.4f, 1.6f))
    drawRect(ribbon, Offset(-0.6f, -6.3f), Size(1.2f, 6.3f))
    for (side in listOf(-1f, 1f)) at(side * 1.25f, -7.2f, side * -0.45f) { drawOval(ribbon, Offset(-1.25f, -0.8f), Size(2.5f, 1.6f), style = Stroke(0.75f)) }
}

/** Santa on the motorcycle, riding to the right: the origin is on the ground between the wheels, [t] turns them. */
internal fun DrawScope.santaRide(t: Float) = at(0f, sin(t * 17f) * 0.16f) {
    headlight()
    wheel(-8.6f, t)
    wheel(8.8f, t)
    motorcycle()
    sackOfGifts()
    santa()
    at(-0.1f, -21.9f, -0.16f, -0.34f, 0.34f) { santaHat(sin(t * 9f) * 0.16f - 0.75f) }
}

private fun DrawScope.headlight() {
    val beam = Path().apply {
        moveTo(11f, -12.4f)
        lineTo(46f, -19f)
        lineTo(46f, -1f)
        lineTo(11f, -10.6f)
        close()
    }
    drawPath(beam, Brush.horizontalGradient(listOf(SeasonInk.lamp.copy(alpha = 0.66f), SeasonInk.lamp.copy(alpha = 0f)), 11f, 46f))
}

private fun DrawScope.wheel(x: Float, t: Float) {
    for (i in 0 until 4) {
        val angle = t * 11f + i * TURN / 8f
        val spoke = Offset(cos(angle) * 3.9f, sin(angle) * 3.9f)
        drawLine(SeasonInk.steel, Offset(x, -4.7f) - spoke, Offset(x, -4.7f) + spoke, 0.35f)
    }
    drawCircle(SeasonInk.tyre, 3.95f, Offset(x, -4.7f), style = Stroke(1.5f))
    dot(SeasonInk.softGold, 0.95f, x, -4.7f)
}

private fun DrawScope.motorcycle() {
    stroke(SeasonInk.steel, 1.05f) {
        moveTo(8.8f, -4.7f)
        lineTo(5.9f, -13.6f)
        lineTo(4f, -14.6f)
    }
    stroke(SeasonInk.gold, 1.15f) { arcTo(Rect(Offset(8.8f, -4.7f), 5.4f), (-2.45f).degrees(), 1.95f.degrees(), true) }
    stroke(SeasonInk.gold, 1.15f) { arcTo(Rect(Offset(-8.6f, -4.7f), 5.4f), (-2.75f).degrees(), 2f.degrees(), true) }
    drawRoundRect(SeasonInk.engine, Offset(-3f, -7.8f), Size(6.2f, 4.6f), CornerRadius(1.2f))
    for (i in 0 until 3) drawRect(SeasonInk.steel, Offset(-1.6f, -9.3f + i * 0.95f), Size(3.8f, 0.5f))
    stroke(SeasonInk.fur, 1.25f) {
        moveTo(2.4f, -5.4f)
        quadraticTo(1.4f, -2.6f, -2f, -2.7f)
        lineTo(-12.8f, -3.4f)
    }
    shape(SeasonInk.gold) {
        moveTo(-1.4f, -9.7f)
        cubicTo(-0.8f, -12.6f, 4.6f, -13.4f, 6f, -10.9f)
        cubicTo(5.6f, -9.6f, 2f, -9.2f, -1.4f, -9.7f)
    }
    drawRoundRect(SeasonInk.leather, Offset(-11f, -11.3f), Size(9.8f, 2f), CornerRadius(1f))
    dot(SeasonInk.lamp, 1.75f, 8.3f, -11.6f)
    drawCircle(SeasonInk.softGold, 1.75f, Offset(8.3f, -11.6f), style = Stroke(0.6f))
}

private fun DrawScope.sackOfGifts() {
    shape(SeasonInk.sack) {
        moveTo(-12.6f, -11.4f)
        cubicTo(-16f, -17f, -10.6f, -20.6f, -8.6f, -18.8f)
        cubicTo(-6f, -18.4f, -5.6f, -13.6f, -6.4f, -11.3f)
        close()
    }
    drawLine(SeasonInk.gold, Offset(-10.2f, -18.5f), Offset(-7.6f, -17.6f), 0.7f, StrokeCap.Round)
}

private fun DrawScope.santa() {
    stroke(SeasonInk.darkRed, 2.7f) {
        moveTo(-3.6f, -11.6f)
        lineTo(1.6f, -10f)
        lineTo(0.4f, -5.6f)
    }
    drawLine(SeasonInk.boot, Offset(0.4f, -5f), Offset(2.3f, -4.6f), 2.3f, StrokeCap.Round)
    shape(SeasonInk.red) {
        moveTo(-5.9f, -10.8f)
        cubicTo(-6.6f, -15f, -4f, -18.3f, -1.4f, -18.4f)
        cubicTo(1.6f, -17.6f, 1.6f, -13f, -0.5f, -10.6f)
        close()
    }
    drawLine(SeasonInk.white, Offset(-5.7f, -11.3f), Offset(-0.6f, -11.1f), 1.1f, StrokeCap.Round)
    stroke(SeasonInk.red, 2f) {
        moveTo(-1.6f, -16.4f)
        lineTo(1.4f, -13.7f)
        lineTo(4f, -14.4f)
    }
    dot(SeasonInk.white, 1.05f, 3.6f, -14.4f)
    dot(SeasonInk.skin, 2.35f, 0.2f, -20.6f)
    shape(SeasonInk.white) {
        moveTo(-1.6f, -20.6f)
        cubicTo(-1.8f, -16.6f, 2.6f, -16.4f, 2.7f, -19.9f)
        cubicTo(1.6f, -19.6f, 0.4f, -19.8f, -0.2f, -20.8f)
        close()
    }
    dot(SeasonInk.boot, 0.35f, 1.3f, -20.9f)
}
