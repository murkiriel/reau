package com.reau.app.card

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.Shader
import androidx.core.graphics.ColorUtils
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.random.Random

/** Draws on a road's picture what the sky has now ([RoadLook]): the moon, the haze, the frost, the rainbow, what falls. Flat, as the rest of the drawing, and always the same for the same look. */
@Suppress("TooManyFunctions") // one small function for each thing drawn
internal object RoadPainter {
    /** Where the ground begins in every picture, and the road's half width there and by each pixel under it. */
    private const val HORIZON = 182f
    private const val ROAD_AT_HORIZON = 2f
    private const val ROAD_SPREAD = 0.95f

    /** The middle of the glass, a half disc, across and down; and its radius, less the pixel its edge is softened in. */
    private const val CENTRE = 263f
    private const val GLASS_EDGE = 1f
    private const val OPAQUE = 255

    private const val NAME = "road_name.webp"

    /** [picture] with everything of [look] on it; [picture] itself when there is nothing to draw. */
    fun on(context: Context, picture: Bitmap, look: RoadLook): Bitmap {
        if (look == RoadLook(look.picture)) return picture
        val drawn = picture.copy(Bitmap.Config.ARGB_8888, true)
        val canvas = Canvas(drawn)
        // Only inside the glass: the picture is black past it, and nobody sees there.
        canvas.clipPath(Path().apply { addCircle(CENTRE, CENTRE, CENTRE - GLASS_EDGE, Path.Direction.CW) })
        look.moon?.let { moon -> RoadWallpaper.moonSpot(look.picture, moon)?.let { moon(canvas, drawn, moon, it) } }
        if (look.haze > 0) haze(canvas, drawn, look.haze)
        if (look.frost) frost(canvas, look.night)
        if (look.rainbow) rainbow(canvas)
        look.fall?.let { fall(canvas, it, look.night) }
        // The name is in the picture; what was drawn went over it, so it is put back on top.
        if (look.haze > 0 || look.rainbow || look.fall != null) {
            runCatching { context.assets.open(NAME).use(BitmapFactory::decodeStream) }.getOrNull()?.let { canvas.drawBitmap(it, 0f, 0f, null) }
        }
        return drawn
    }

    private fun paint(color: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }

    // ---- the moon ----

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

    private fun moon(canvas: Canvas, drawn: Bitmap, moon: RoadMoon, spot: MoonSpot) {
        val sky = skyBy(drawn, spot)
        // The sky first, over any star behind the disc, then its dark part.
        canvas.drawCircle(spot.x, spot.y, spot.radius, paint(sky))
        canvas.drawCircle(spot.x, spot.y, spot.radius, paint(ColorUtils.blendARGB(sky, DARK, DARK_ALPHA * spot.strength)))
        canvas.drawPaint(glow(moon, spot))
        canvas.drawPath(litPart(moon, spot), paint(ColorUtils.setAlphaComponent(LIT, (spot.strength * OPAQUE).roundToInt())))
    }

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

    // ---- the haze ----

    /** The dust the bad air takes its colour from, mixed half and half with the sky over the horizon. */
    private const val DUST = 0xFFA08C6E.toInt()
    private val HAZE_ALPHA = floatArrayOf(0f, 0.38f, 0.58f, 0.76f)
    private const val HAZE_TOP = 0.35f
    private const val HAZE_FROM = 20f
    private const val HAZE_UNTIL = 262f
    private const val SKY_ROW = 160

    private fun haze(canvas: Canvas, drawn: Bitmap, level: Int) {
        val sky = drawn.getPixel(CENTRE.toInt(), SKY_ROW)
        val dark = ColorUtils.calculateLuminance(sky).let { if (it < 0.05) 0.45f else 0f }
        val color = ColorUtils.blendARGB(ColorUtils.blendARGB(sky, DUST, 0.5f), Color.BLACK, dark)
        val alpha = HAZE_ALPHA[level]
        fun at(k: Float) = ColorUtils.setAlphaComponent(color, (OPAQUE * alpha * k).roundToInt())
        canvas.drawPaint(
            Paint().apply {
                shader = LinearGradient(
                    0f, HAZE_FROM, 0f, HAZE_UNTIL, intArrayOf(at(HAZE_TOP), at(1f), at(0f)),
                    floatArrayOf(0f, (HORIZON - HAZE_FROM) / (HAZE_UNTIL - HAZE_FROM), 1f), Shader.TileMode.CLAMP,
                )
            },
        )
    }

    // ---- the frost ----

    private const val FROST = 0xFFE4EEF6.toInt()
    private const val FROST_ALPHA = 0.34f
    private const val FROST_NIGHT_ALPHA = 0.16f

    /** The ground by the road, white near the horizon and thinner near the rider. */
    private fun frost(canvas: Canvas, night: Boolean) {
        val bottom = canvas.height.toFloat()
        val half = ROAD_AT_HORIZON + (bottom - HORIZON) * ROAD_SPREAD + ROAD_AT_HORIZON
        val alpha = if (night) FROST_NIGHT_ALPHA else FROST_ALPHA
        val fields = Path().apply {
            for ((edge, side) in listOf(0f to -1f, canvas.width.toFloat() to 1f)) {
                moveTo(edge, HORIZON)
                lineTo(CENTRE + side * 2 * ROAD_AT_HORIZON, HORIZON)
                lineTo(CENTRE + side * half, bottom)
                lineTo(edge, bottom)
                close()
            }
        }
        fun at(k: Float) = ColorUtils.setAlphaComponent(FROST, (OPAQUE * alpha * k).roundToInt())
        val white = LinearGradient(0f, HORIZON, 0f, bottom, at(1f), at(0.35f), Shader.TileMode.CLAMP)
        canvas.drawPath(fields, Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = white })
    }

    // ---- the rainbow ----

    /** From the outside in. */
    private val BANDS = intArrayOf(0xFFE8584A.toInt(), 0xFFF09A3E.toInt(), 0xFFF3DC5A.toInt(), 0xFF6CC36A.toInt(), 0xFF4F9BE0.toInt(), 0xFF8A67C8.toInt())
    private const val BOW_Y = 222f
    private const val BOW_RADIUS = 196f
    private const val BAND = 3.6f
    private const val BOW_ALPHA = 0.62f

    /** The bow is whole down to here and gone at [BOW_GONE], over the hills. */
    private const val BOW_WHOLE = 110f
    private const val BOW_GONE = 168f

    private fun rainbow(canvas: Canvas) {
        val layer = canvas.saveLayer(null, null)
        BANDS.forEachIndexed { i, color ->
            val stroke = paint(ColorUtils.setAlphaComponent(color, (OPAQUE * BOW_ALPHA).roundToInt())).apply {
                style = Paint.Style.STROKE
                strokeWidth = BAND
            }
            canvas.drawCircle(CENTRE, BOW_Y, BOW_RADIUS - i * BAND, stroke)
        }
        canvas.drawPaint(
            Paint().apply {
                shader = LinearGradient(0f, BOW_WHOLE, 0f, BOW_GONE, Color.BLACK, Color.TRANSPARENT, Shader.TileMode.CLAMP)
                xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
            },
        )
        canvas.restoreToCount(layer)
    }

    // ---- what falls ----

    private const val DROP = 0xFFCED8E6.toInt()
    private const val FLAKE = 0xFFFAFBFF.toInt()

    /** By [FallAmount]: how many there are, and a drop's length, width and strength. */
    private class Drops(val count: Int, val length: Float, val width: Float, val alpha: Float)

    private val RAIN = mapOf(
        FallAmount.LIGHT to Drops(130, 7f, 0.6f, 0.36f), FallAmount.STEADY to Drops(250, 15f, 0.7f, 0.42f), FallAmount.HEAVY to Drops(460, 23f, 0.85f, 0.5f),
    )
    private val FLAKES = mapOf(FallAmount.LIGHT to 90, FallAmount.STEADY to 210, FallAmount.HEAVY to 380)

    /** How far a drop goes aside for each pixel it falls, by the wind; a storm has never less than its own. */
    private val SLANT = floatArrayOf(0.2f, 0.55f, 1f)
    private const val STORM_SLANT = 0.36f
    private const val NIGHT_RAIN = 0.73f
    private const val NIGHT_SNOW = 0.7f

    /** How long the wind draws a flake, in its own widths, and how much thinner it is then. */
    private val FLAKE_THIN = floatArrayOf(1f, 0.8f, 0.62f)
    private val FLAKE_DRAWN = floatArrayOf(0f, 1.1f, 2.2f)

    private fun fall(canvas: Canvas, fall: RoadFall, night: Boolean) {
        // Always the same drops for the same look: a wallpaper drawn again does not jump.
        val random = Random(1)
        if (fall.snow) return snow(canvas, fall, if (night) NIGHT_SNOW else 1f, random)
        val drops = RAIN.getValue(fall.amount)
        val slant = maxOf(SLANT[fall.wind], if (fall.storm) STORM_SLANT else 0f)
        val dim = if (night) NIGHT_RAIN else 1f
        val stroke = paint(DROP).apply { strokeWidth = drops.width }
        repeat(drops.count) {
            val x = random.between(-20f, canvas.width + slant * canvas.height)
            val y = random.between(-20f, canvas.height.toFloat())
            val length = drops.length * random.between(0.6f, 1.2f)
            stroke.alpha = (OPAQUE * drops.alpha * dim * random.between(0.5f, 1f)).roundToInt()
            canvas.drawLine(x, y, x - slant * length, y + length, stroke)
        }
    }

    private fun snow(canvas: Canvas, fall: RoadFall, dim: Float, random: Random) {
        val flake = paint(FLAKE).apply { strokeCap = Paint.Cap.ROUND }
        repeat(FLAKES.getValue(fall.amount)) {
            val x = random.between(0f, canvas.width.toFloat())
            val y = random.between(0f, canvas.height.toFloat())
            val width = 2 * random.between(0.7f, 1.9f)
            val drawn = width * FLAKE_DRAWN[fall.wind]
            flake.strokeWidth = width * FLAKE_THIN[fall.wind]
            flake.alpha = (OPAQUE * dim * random.between(0.45f, 0.95f)).roundToInt()
            canvas.drawLine(x, y, x - drawn, y + drawn * 0.7f, flake)
        }
    }

    private fun Random.between(from: Float, to: Float) = from + nextFloat() * (to - from)
}
