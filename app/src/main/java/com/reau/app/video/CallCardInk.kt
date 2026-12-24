package com.reau.app.video

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.graphics.RectF
import android.graphics.Typeface
import androidx.core.graphics.PathParser
import androidx.core.graphics.createBitmap
import androidx.core.graphics.withTranslation
import com.reau.app.dash.CallCards
import com.reau.app.dash.CallNotice
import com.reau.app.dash.CallRole
import com.reau.app.dash.CallSpan

/**
 * The call card drawn as a picture for the compositor to lay at the top of the dash's video ([CallCardLayout] has the numbers): a dark pill at 92% with a 2 px
 * border, a handset (a battery on the low battery's pill; the phone lock's notice is its own picture, [renderLock]), a small line of hints in the joystick's colours and the name in bold white below it, all green (grey when the call is over, and "Missed call" in red for a call that went unanswered). The arrows and the dot
 * of the hints are shapes, not characters, so no font has to have them. Plain colours and big shapes, as the dash gets the video as H.264 at a few frames a second.
 * Drawn when the call changes and once a second on a call, not at each frame.
 */
object CallCardInk {
    private const val BACKGROUND = 0xEB14161A.toInt()
    private const val WORDS = 0xFFFFFFFF.toInt()
    private const val HINT = 0xFFC9CDD2.toInt()
    private const val GREEN = 0xFF5FC98A.toInt()
    private const val RED = 0xFFE0806E.toInt()
    private const val GREY = 0xFF9AA0A8.toInt()
    // The volume card's amber for music: the phone lock's notice is a reminder, not an alarm.
    private const val AMBER = 0xFFE0A446.toInt()
    private const val SEMIBOLD = 600

    /** Material's lock, on the same 24-unit grid: the phone lock's notice ([CallNotice.lock]). */
    private const val PADLOCK =
        "M18 8h-1V6c0-2.76-2.24-5-5-5S7 3.24 7 6v2H6c-1.1 0-2 .9-2 2v10c0 1.1.9 2 2 2h12c1.1 0 2-.9 2-2V10c0-1.1-.9-2-2-2z" +
            "m-6 9c-1.1 0-2-.9-2-2s.9-2 2-2 2 .9 2 2-.9 2-2 2zm3.1-9H8.9V6c0-1.71 1.39-3.1 3.1-3.1 1.71 0 3.1 1.39 3.1 3.1v2z"

    /** Material's battery_alert on the same 24-unit grid as the handset: the low battery's pill ([CallNotice.battery]) draws it where the call card has the handset. */
    private const val BATTERY =
        "M15.67 4H14V2h-4v2H8.33C7.6 4 7 4.6 7 5.33v15.33C7 21.4 7.6 22 8.33 22h7.33c.74 0 1.34-.6 1.34-1.33V5.33C17 4.6 16.4 4 15.67 4z" +
            " M13 18h-2v-2h2v2zm0-4h-2V9h2v5z"

    /** The colour of the border and the handset: green, grey when the call is over. */
    fun colorOf(over: Boolean): Int = if (over) GREY else GREEN

    private fun colorOf(role: CallRole): Int = when (role) {
        CallRole.HINT -> HINT
        CallRole.ANSWER -> GREEN
        CallRole.DECLINE, CallRole.END, CallRole.MISSED -> RED
    }

    fun render(notice: CallNotice): Bitmap {
        if (notice.lock) return renderLock(notice)
        // The low battery's pill is red all over; a call's card is green, grey when the call is over.
        val color = if (notice.battery) RED else colorOf(CallCards.isOver(notice.card))
        val bitmap = createBitmap(CallCardLayout.WIDTH, CallCardLayout.HEIGHT)
        val canvas = Canvas(bitmap)
        drawPill(canvas, CallCardLayout.HEIGHT, color)
        drawIcon(canvas, if (notice.battery) BATTERY else VolumeCardInk.HANDSET, CallCardLayout.ICON_Y, color)
        drawHints(canvas, notice.spans)
        drawName(canvas, notice.card.name)
        return bitmap
    }

    /** The phone lock's notice: the same pill, amber, with a padlock, as tall as its words need ([LockCardLayout]). */
    private fun renderLock(notice: CallNotice): Bitmap {
        fun lockPaint(bold: Boolean, letters: Float) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.create(Typeface.DEFAULT, SEMIBOLD, false)
            color = if (bold) WORDS else AMBER
            textSize = letters
        }
        val words = LockCardLayout.card(notice.card.name, notice.spans.joinToString("") { it.text }) { text, letters, bold ->
            lockPaint(bold, letters).measureText(text)
        }
        val bitmap = createBitmap(CallCardLayout.WIDTH, words.height)
        val canvas = Canvas(bitmap)
        drawPill(canvas, words.height, AMBER)
        drawIcon(canvas, PADLOCK, (words.height - CallCardLayout.ICON) / 2, AMBER)
        for ((line, bold) in words.title.map { it to true } + words.hint.map { it to false }) {
            canvas.withTranslation(CallCardLayout.TEXT_X.toFloat(), 0f) {
                scale(line.squeeze, 1f)
                drawText(line.text, 0f, line.baseline, lockPaint(bold, line.letters))
            }
        }
        return bitmap
    }

    private fun drawPill(canvas: Canvas, height: Int, color: Int) {
        val w = CallCardLayout.WIDTH.toFloat()
        val h = height.toFloat()
        val r = CallCardLayout.RADIUS
        canvas.drawRoundRect(RectF(0f, 0f, w, h), r, r, Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = BACKGROUND })
        // The border is drawn inside the pill, the stroke's middle half its width in.
        val half = CallCardLayout.BORDER / 2f
        canvas.drawRoundRect(
            RectF(half, half, w - half, h - half), r - half, r - half,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                this.color = color
                style = Paint.Style.STROKE
                strokeWidth = CallCardLayout.BORDER
            },
        )
    }

    private fun drawIcon(canvas: Canvas, icon: String, y: Int, color: Int) =
        canvas.withTranslation(CallCardLayout.ICON_X.toFloat(), y.toFloat()) {
            val factor = CallCardLayout.ICON / VolumeCardInk.GRID
            scale(factor, factor)
            drawPath(PathParser.createPathFromPathData(icon), Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color })
        }

    /** The small line: each piece in its colour, the arrows and the dot as shapes, the whole line squeezed sideways when it is wider than the room. */
    private fun drawHints(canvas: Canvas, spans: List<CallSpan>) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create(Typeface.DEFAULT, SEMIBOLD, false)
            textSize = CallCardLayout.HINT_LETTERS
        }
        val squeeze = CallCardLayout.lineScale(CallCardLayout.lineWidth(spans) { paint.measureText(it) })
        val baseline = CallCardLayout.HINT_BASELINE.toFloat()
        canvas.withTranslation(CallCardLayout.TEXT_X.toFloat(), 0f) {
            scale(squeeze, 1f)
            var x = 0f
            val middle = baseline - CallCardLayout.HINT_LETTERS * 0.36f
            for (span in spans) {
                paint.color = colorOf(span.role)
                // The shape goes before the word for the answer and the end, after it for the decline; each takes MARK_W and MARK_GAP, as lineWidth counts.
                if (span.role == CallRole.ANSWER || span.role == CallRole.END) {
                    drawMark(this, span.role, x, middle, paint)
                    x += CallCardLayout.MARK_W + CallCardLayout.MARK_GAP
                }
                drawText(span.text, x, baseline, paint)
                x += paint.measureText(span.text)
                if (span.role == CallRole.DECLINE) {
                    x += CallCardLayout.MARK_GAP
                    drawMark(this, span.role, x, middle, paint)
                    x += CallCardLayout.MARK_W
                }
            }
        }
    }

    /** The shape of [role]'s piece with its left edge at [x] and its middle at [middle]: a triangle pointing left for the answer and right for the decline, a dot for the end. */
    private fun drawMark(canvas: Canvas, role: CallRole, x: Float, middle: Float, paint: Paint) {
        val size = CallCardLayout.MARK_W
        val half = size * 0.6f
        when (role) {
            CallRole.ANSWER -> canvas.drawPath(triangle(PointF(x + size, middle - half), PointF(x, middle), PointF(x + size, middle + half)), paint)
            CallRole.DECLINE -> canvas.drawPath(triangle(PointF(x, middle - half), PointF(x + size, middle), PointF(x, middle + half)), paint)
            CallRole.END -> canvas.drawCircle(x + size / 2f, middle, size / 2f, paint)
            CallRole.HINT, CallRole.MISSED -> Unit
        }
    }

    private fun triangle(a: PointF, b: PointF, c: PointF) = Path().apply {
        moveTo(a.x, a.y)
        lineTo(b.x, b.y)
        lineTo(c.x, c.y)
        close()
    }

    /** The name, bold white: the biggest letters that fit, down to the smallest, and then cut with an ellipsis ([CallCardLayout.fitName]). */
    private fun drawName(canvas: Canvas, name: String) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.DEFAULT_BOLD
            color = WORDS
        }
        val fit = CallCardLayout.fitName(name) { text, letters ->
            paint.textSize = letters
            paint.measureText(text)
        }
        paint.textSize = fit.letters
        canvas.drawText(fit.text, CallCardLayout.TEXT_X.toFloat(), CallCardLayout.NAME_BASELINE.toFloat(), paint)
    }
}
