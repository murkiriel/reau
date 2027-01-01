package com.reau.app.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.text.LineBreaker
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import androidx.core.graphics.createBitmap
import androidx.core.graphics.withTranslation
import com.reau.app.R
import com.reau.app.ui.components.BrandLinks
import com.reau.app.ui.theme.Grafite
import com.reau.app.ui.theme.Marfim
import com.reau.app.ui.theme.Ouro
import kotlin.math.roundToInt

/**
 * What changes in the picture with the app's theme: the night ([DARK]) and the day ([LIGHT]). The sky's colours from the top down, each at its place of [skyAt]
 * (0 to 1), and the land. The sky of both is dark behind REau's name and the sentence, where the gold is read; everything else is the same in both.
 */
internal enum class FriendPaper(
    val sky: List<Long>, val skyAt: List<Float>, val land: FriendLand,
) {
    DARK(
        listOf(0xFF0D0B08, 0xFF2A1A08, 0xFF8A4D08, 0xFFE1A020), listOf(0f, 0.3f, 0.5f, 0.6f),
        FriendLand(hills = 0xFF3A240A, ground = 0xFF15110B, asphalt = 0xFF1F1B15),
    ),
    LIGHT(
        listOf(0xFF12304A, 0xFF2F6485, 0xFFE9B872), listOf(0f, 0.48f, 0.6f),
        FriendLand(hills = 0xFF8B9A66, ground = 0xFF6F7A4A, asphalt = 0xFF4A4740),
    ),
    ;

    companion object {
        /** [dark] is the theme in force in the app (the rider's "Tema"), not the phone's dark mode. */
        fun of(dark: Boolean): FriendPaper = if (dark) DARK else LIGHT
    }
}

/** The hills, the ground beside the road and the road. */
internal class FriendLand(val hills: Long, val ground: Long, val asphalt: Long)

/**
 * The picture that goes with "Tell a friend", made for a story (1080 x 1920): the crown, "REau", a sentence, the sun going down behind the hills, the road and the
 * Instagram handle. It is drawn here, so that there is no file for each language, in the colours of the app's theme ([FriendPaper]). The sentence is in the language of
 * [Context]; what REau's letters have no shape for (Hindi, Thai, Korean) comes from the phone's. Nothing that matters is in the [SAFE_TOP] pixels at the
 * top nor in the [SAFE_BOTTOM] at the bottom, which the story's own buttons cover.
 */
internal object FriendCard {
    const val WIDE = 1080
    const val HIGH = 1920

    const val SAFE_TOP = 200
    const val SAFE_BOTTOM = 280

    /** The crown (`ic_friend_crown`, the launcher's drawing) is 108 units a side; this places it so that the crown's top dot is at [CROWN_SEEN_TOP]. */
    private const val CROWN_UNIT = 190f / 72f
    private const val CROWN_VIEW = 108f
    private const val CROWN_DOT_TOP = 21.7f
    const val CROWN_SEEN_TOP = 255f
    private const val CROWN_CENTRE = 54f

    const val BRAND_SIZE = 190f
    const val BRAND_BASE = 604f

    /** The sentence's place: from under "REau" to above the sun, in at most [PHRASE_LINES] lines. */
    const val PHRASE_TOP = 676f
    const val PHRASE_ROOM = 312
    const val PHRASE_WIDE = 960
    const val PHRASE_SIZE = 80f
    const val PHRASE_SMALLEST = 44f
    const val PHRASE_LINES = 3
    private const val PHRASE_STEP = 2f

    /** What is never broken between two lines. */
    private val NAMES = listOf("Android Auto", "Tripper Dash", "Tripper Pod")

    /** Before each letter of Korean that is not the first of its word: Android may end a line between any two of them, in the middle of a word. */
    private val HANGUL = Regex("(?<=\\S)(?=[\uAC00-\uD7A3])")
    private const val PHRASE_SPACING = 1.16f

    const val SUN_Y = 1130f
    const val SUN_RADIUS = 130f
    private const val GROUND_Y = 1160f

    const val PILL_TOP = 1524f
    const val PILL_HIGH = 112f
    private const val PILL_SIDE = 46f
    private const val PILL_GAP = 20f
    private const val PILL_TEXT = 50f
    private const val CAMERA = 56f
    private const val CAMERA_UNIT = 24f

    /** The road's middle dashes, farthest first: top, height and width at the top. */
    val DASHES = listOf(Triple(1185f, 24f, 8f), Triple(1235f, 42f, 12f), Triple(1312f, 64f, 19f), Triple(1420f, 80f, 29f))
    private const val DASH_SPREAD = 0.12f

    private const val SUN = 0xFFF6C84C.toInt()

    /** The handle as Instagram writes it, out of the profile's address. */
    fun handle(): String = "@" + BrandLinks.INSTAGRAM_URL.trimEnd('/').substringAfterLast('/')

    /** The biggest size of the sentence, from [PHRASE_SIZE] down, that [fits]; the smallest when none does. */
    fun sizeThat(fits: (Float) -> Boolean): Float =
        generateSequence(PHRASE_SIZE) { it - PHRASE_STEP }.takeWhile { it >= PHRASE_SMALLEST }.firstOrNull(fits) ?: PHRASE_SMALLEST

    /** The picture in [context]'s language. It takes a good part of a second with what writes it: not for the main thread. */
    fun picture(context: Context, paper: FriendPaper, pod: Boolean = false): Bitmap {
        val picture = createBitmap(WIDE, HIGH)
        val canvas = Canvas(picture)
        landscape(canvas, paper)
        crownAndName(context, canvas)
        val phrase = phrase(context, pod)
        canvas.withTranslation((WIDE - PHRASE_WIDE) / 2f, PHRASE_TOP) { phrase.draw(this) }
        pill(context, canvas)
        return picture
    }

    /** The sentence laid out: balanced lines, with each of the [NAMES] kept in one of them, at the biggest size that stays in its place. In the [pod] mode it tells of the Pod. */
    fun phrase(context: Context, pod: Boolean = false): StaticLayout {
        val sentence = if (pod) R.string.donate_share_picture_pod else R.string.donate_share_picture
        val words = context.getString(sentence)
            .let { NAMES.fold(it) { said, name -> said.replace(name, name.replace(' ', '\u00A0')) } }.replace(HANGUL, "\u2060")
        val pen = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            color = Marfim.toArgb()
            typeface = font(context, R.font.fraunces_600)
            textLocale = context.resources.configuration.locales[0]
        }
        fun laid(size: Float): StaticLayout {
            pen.textSize = size
            return StaticLayout.Builder.obtain(words, 0, words.length, pen, PHRASE_WIDE)
                .setAlignment(Layout.Alignment.ALIGN_CENTER)
                .setBreakStrategy(LineBreaker.BREAK_STRATEGY_BALANCED)
                .setIncludePad(false)
                .setUseLineSpacingFromFallbacks(true)
                .setLineSpacing(size * PHRASE_SPACING - pen.fontSpacing, 1f)
                .build()
        }
        return laid(sizeThat { size -> laid(size).let { it.lineCount <= PHRASE_LINES && it.height <= PHRASE_ROOM } })
    }

    private fun font(context: Context, id: Int): Typeface = checkNotNull(ResourcesCompat.getFont(context, id))

    private fun ink(color: Int) = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG or Paint.DITHER_FLAG).apply { this.color = color }

    private fun landscape(canvas: Canvas, paper: FriendPaper) {
        val colours = paper.sky.map { it.toInt() }.toIntArray()
        val sky = ink(colours.first()).apply {
            shader = LinearGradient(0f, 0f, 0f, HIGH.toFloat(), colours, paper.skyAt.toFloatArray(), Shader.TileMode.CLAMP)
        }
        canvas.drawPaint(sky)
        canvas.drawCircle(WIDE / 2f, SUN_Y, SUN_RADIUS, ink(SUN))
        val hills = Path().apply {
            moveTo(0f, 1130f)
            quadTo(140f, 1040f, 280f, 1100f)
            quadTo(420f, 1160f, 560f, 1110f)
            quadTo(700f, 1060f, 820f, 1070f)
            quadTo(940f, 1080f, 1080f, 1120f)
            lineTo(1080f, 1200f)
            lineTo(0f, 1200f)
            close()
        }
        canvas.drawPath(hills, ink(paper.land.hills.toInt()))
        canvas.drawRect(0f, GROUND_Y, WIDE.toFloat(), HIGH.toFloat(), ink(paper.land.ground.toInt()))
        val asphalt = Path().apply {
            moveTo(505f, GROUND_Y)
            lineTo(575f, GROUND_Y)
            lineTo(1130f, HIGH.toFloat())
            lineTo(-50f, HIGH.toFloat())
            close()
        }
        canvas.drawPath(asphalt, ink(paper.land.asphalt.toInt()))
        val edge = ink(Marfim.toArgb()).apply { strokeWidth = 9f }
        canvas.drawLine(505f, GROUND_Y, -50f, HIGH.toFloat(), edge)
        canvas.drawLine(575f, GROUND_Y, 1130f, HIGH.toFloat(), edge)
        val gold = ink(Ouro.toArgb())
        for ((top, high, wide) in DASHES) {
            val near = wide / 2 + wide * DASH_SPREAD
            val dash = Path().apply {
                moveTo(WIDE / 2f - wide / 2, top)
                lineTo(WIDE / 2f + wide / 2, top)
                lineTo(WIDE / 2f + near, top + high)
                lineTo(WIDE / 2f - near, top + high)
                close()
            }
            canvas.drawPath(dash, gold)
        }
    }

    private fun crownAndName(context: Context, canvas: Canvas) {
        val left = WIDE / 2f - CROWN_CENTRE * CROWN_UNIT
        val top = CROWN_SEEN_TOP - CROWN_DOT_TOP * CROWN_UNIT
        val side = CROWN_VIEW * CROWN_UNIT
        checkNotNull(ContextCompat.getDrawable(context, R.drawable.ic_friend_crown)).mutate().apply {
            setBounds(left.roundToInt(), top.roundToInt(), (left + side).roundToInt(), (top + side).roundToInt())
            draw(canvas)
        }
        val name = ink(Marfim.toArgb()).apply {
            typeface = font(context, R.font.fraunces_600)
            textSize = BRAND_SIZE
        }
        val start = (WIDE - name.measureText("REau")) / 2
        canvas.drawText("RE", start, BRAND_BASE, name)
        val re = name.measureText("RE")
        name.color = Ouro.toArgb()
        canvas.drawText("au", start + re, BRAND_BASE, name)
    }

    /** The gold pill with a plain camera, drawn here, and the handle. */
    private fun pill(context: Context, canvas: Canvas) {
        val text = ink(Grafite.toArgb()).apply {
            typeface = font(context, R.font.hanken_grotesk_600)
            textSize = PILL_TEXT
        }
        val wide = PILL_SIDE + CAMERA + PILL_GAP + text.measureText(handle()) + PILL_SIDE
        val left = (WIDE - wide) / 2
        val middle = PILL_TOP + PILL_HIGH / 2
        canvas.drawRoundRect(RectF(left, PILL_TOP, left + wide, PILL_TOP + PILL_HIGH), PILL_HIGH / 2, PILL_HIGH / 2, ink(Ouro.toArgb()))
        canvas.drawText(handle(), left + PILL_SIDE + CAMERA + PILL_GAP, middle - (text.ascent() + text.descent()) / 2, text)
        canvas.withTranslation(left + PILL_SIDE, middle - CAMERA / 2) {
            scale(CAMERA / CAMERA_UNIT, CAMERA / CAMERA_UNIT)
            val line = ink(Grafite.toArgb()).apply {
                style = Paint.Style.STROKE
                strokeWidth = 1.9f
            }
            drawRoundRect(3f, 3f, 21f, 21f, 5.2f, 5.2f, line)
            drawCircle(12f, 12f, 4.2f, line)
            drawCircle(17.2f, 6.8f, 1.5f, ink(Grafite.toArgb()))
        }
    }
}
