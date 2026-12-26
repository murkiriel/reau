package com.reau.app.card

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.Shader
import androidx.core.graphics.ColorUtils
import kotlin.math.exp
import kotlin.math.roundToInt

/** Draws the moon of a road ([RoadMoon]) on its picture: a flat disc as the rest of the drawing, with a soft light around it and its dark part barely there. */
internal object RoadMoonPainter {
    private const val LIT = 0xFFF0EAD4.toInt()
    private const val DARK = 0xFF96A0B9.toInt()
    private const val DARK_ALPHA = 0.16f

    /** The light around the moon when it is full, added to the sky, and how many times the moon's radius it reaches. */
    private val GLOW = intArrayOf(34, 36, 42)
    private const val GLOW_REACH = 6f
    private const val GLOW_STEPS = 12
    private const val GLOW_SPREAD = 4.5

    /** The sky by the moon is looked at this many pixels past its edge. */
    private const val SKY_AT = 3

    /** [picture] with the moon of the road [name], where it goes on it; [picture] itself for a road with no moon to draw. */
    fun on(picture: Bitmap, name: String): Bitmap {
        val moon = RoadMoon.of(name) ?: return picture
        val spot = RoadWallpaper.moonSpot(name) ?: return picture
        val drawn = picture.copy(Bitmap.Config.ARGB_8888, true)
        val canvas = Canvas(drawn)
        val sky = skyBy(drawn, spot)
        // The sky first, over any star behind the disc, then its dark part.
        canvas.drawCircle(spot.x, spot.y, spot.radius, paint(sky))
        canvas.drawCircle(spot.x, spot.y, spot.radius, paint(ColorUtils.blendARGB(sky, DARK, DARK_ALPHA * spot.strength)))
        canvas.drawPaint(glow(moon, spot))
        canvas.drawPath(litPart(moon, spot), paint(ColorUtils.setAlphaComponent(LIT, (spot.strength * 255).roundToInt())))
        return drawn
    }

    private fun paint(color: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }

    /** The darkest of four points around the moon: one of them may be a star. */
    private fun skyBy(picture: Bitmap, spot: MoonSpot): Int {
        val away = (spot.radius + SKY_AT).roundToInt()
        val (x, y) = spot.x.roundToInt() to spot.y.roundToInt()
        val around = listOf(x - away to y, x + away to y, x to y - away, x to y + away)
        return around.map { (px, py) -> picture.getPixel(px, py) }.minBy(ColorUtils::calculateLuminance)
    }

    private fun glow(moon: RoadMoon, spot: MoonSpot) = Paint().apply {
        val stops = FloatArray(GLOW_STEPS + 1) { it / GLOW_STEPS.toFloat() }
        val colors = IntArray(stops.size) { i ->
            val k = if (i == GLOW_STEPS) 0.0 else moon.lit * spot.strength * exp(-GLOW_SPREAD * stops[i] * stops[i])
            Color.rgb((GLOW[0] * k).roundToInt(), (GLOW[1] * k).roundToInt(), (GLOW[2] * k).roundToInt())
        }
        shader = RadialGradient(spot.x, spot.y, spot.radius * GLOW_REACH, colors, stops, Shader.TileMode.CLAMP)
        xfermode = PorterDuffXfermode(PorterDuff.Mode.ADD)
    }

    private fun litPart(moon: RoadMoon, spot: MoonSpot) = Path().apply {
        moon.outline().forEachIndexed { i, (x, y) ->
            val px = spot.x + spot.radius * x.toFloat()
            val py = spot.y + spot.radius * y.toFloat()
            if (i == 0) moveTo(px, py) else lineTo(px, py)
        }
        close()
    }
}
