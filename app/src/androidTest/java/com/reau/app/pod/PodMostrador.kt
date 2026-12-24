package com.reau.app.pod

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import com.reau.app.devtools.ArrowTrial
import java.util.Locale

/**
 * What a navigation frame says, read back from its 20 bytes ([PodProtocol.nav] and its siblings): the lab's own reader, so what is drawn is what went on the wire and
 * not what the adapter meant. Layout: byte 2 the icon, 3..4 the distance, 5 its unit, 6 the proximity band (high nibble) and night (low), 7 the small arrow, 11..13 the bottom line.
 */
data class PodFrameView(
    val icon: Int, val distance: Int, val unit: Int, val band: Int, val night: Boolean, val next: Int, val bottom: IntArray, val compass: Int,
) {
    /** The big text under the arrow: `300 m`, `2,5 km`; empty for a status or compass screen. */
    val distanceText: String
        get() = when (unit) {
            PodUnit.METERS.code -> if (icon in NO_DISTANCE_ICONS) "" else "$distance m"
            PodUnit.KM_TENTHS.code -> String.format(Locale.US, "%d,%d km", distance / TENTH, distance % TENTH)
            PodUnit.MILE_TENTHS.code -> String.format(Locale.US, "%d,%d mi", distance / TENTH, distance % TENTH)
            PodUnit.FEET.code -> "$distance ft"
            else -> ""
        }

    /** The small line at the bottom, as the three bytes say it: nothing (FF FF FF), a total distance (unit in the third byte) or a time of arrival (a zero there). */
    val bottomText: String
        get() = when {
            icon in NO_DISTANCE_ICONS || bottom.all { it == BYTE_MAX } -> ""
            bottom[2] == 0 -> String.format(Locale.US, "chegada %02d:%02d", bottom[0], bottom[1])
            else -> {
                val value = (bottom[0] shl BYTE_BITS) or bottom[1]
                when (bottom[2]) {
                    PodUnit.METERS.code -> "faltam $value m"
                    PodUnit.KM_TENTHS.code -> String.format(Locale.US, "faltam %d,%d km", value / TENTH, value % TENTH)
                    else -> "unidade ${bottom[2]}"
                }
            }
        }

    companion object {
        private const val BYTE_MAX = 0xFF
        private const val BYTE_BITS = 8
        private const val TENTH = 10
        private const val NIBBLE = 4
        private const val NIGHT_BIT = 1
        private val NO_DISTANCE_ICONS = setOf(PodManeuverMap.RECALCULATING, PodManeuverMap.NO_DATA, PodManeuverMap.LOW_BATTERY, COMPASS_ICON)
        private const val COMPASS_ICON = 0x41

        /** The view of a navigation frame ([PodProtocol.OP_NAV]); null for any other frame. */
        fun of(frame: ByteArray): PodFrameView? {
            if (frame.size < FRAME_MIN || (frame[0].toInt() and BYTE_MAX) != PodProtocol.OP_NAV) return null
            fun b(i: Int) = frame[i].toInt() and BYTE_MAX
            return PodFrameView(
                icon = b(2), distance = (b(3) shl BYTE_BITS) or b(4), unit = b(5), band = b(6) shr NIBBLE, night = (b(6) and NIGHT_BIT) != 0, next = b(7),
                bottom = intArrayOf(b(11), b(12), b(13)), compass = if (frame.size > COMPASS_AT) b(COMPASS_AT) else 0,
            )
        }

        private const val FRAME_MIN = 15
        private const val COMPASS_AT = 14
    }
}

/**
 * A schematic of the pod's display for one frame: the big arrow, the distance, the small arrow of the maneuver after the next, and the bottom line, each as the bytes of the frame say
 * them. The pod draws its own fixed glyphs, so the arrows here are drawn from the icon's direction (a bend of so many degrees, a U-turn, a roundabout with its exit, the arrival); an
 * icon this does not know is drawn as its code. It is NOT a photograph of a pod: it shows what REau asked it to show.
 */
object PodMostrador {
    private const val SIZE = 480
    private const val CAPTION_H = 150

    private val BENDS = mapOf(
        PodManeuverMap.TURN_LEFT to -90f, PodManeuverMap.TURN_RIGHT to 90f, PodManeuverMap.SHARP_LEFT to -135f, PodManeuverMap.SHARP_RIGHT to 135f,
        PodManeuverMap.SLIGHT_LEFT to -45f, PodManeuverMap.SLIGHT_RIGHT to 45f, PodManeuverMap.STRAIGHT to 0f,
        PodManeuverMap.KEEP_LEFT to -30f, PodManeuverMap.KEEP_RIGHT to 30f, PodManeuverMap.FORK_LEFT to -30f, PodManeuverMap.FORK_RIGHT to 30f,
        PodManeuverMap.OFF_RAMP_LEFT to -40f, PodManeuverMap.OFF_RAMP_RIGHT to 40f, PodManeuverMap.OFF_RAMP_SLIGHT_LEFT to -25f, PodManeuverMap.OFF_RAMP_SLIGHT_RIGHT to 25f,
        PodManeuverMap.ON_RAMP_LEFT to -60f, PodManeuverMap.ON_RAMP_RIGHT to 60f, PodManeuverMap.ON_RAMP_SLIGHT_LEFT to -30f, PodManeuverMap.ON_RAMP_SLIGHT_RIGHT to 30f,
        PodManeuverMap.MERGE_FROM_LEFT to 20f, PodManeuverMap.MERGE_FROM_RIGHT to -20f, PodManeuverMap.MERGE_UNSIDED to 0f,
    )

    private val GOLD = Color.rgb(0xF2, 0xB0, 0x00)

    private fun paint(color: Int, stroke: Float = 0f, size: Float = 0f, bold: Boolean = false) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        if (stroke > 0f) {
            style = Paint.Style.STROKE
            strokeWidth = stroke
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        if (size > 0f) {
            textSize = size
            typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            textAlign = Paint.Align.CENTER
        }
    }

    /** The picture of [frame] with [caption] under it; null when the frame is no navigation frame (the pod's own clock shows). */
    fun render(frame: ByteArray?, caption: String = ""): Bitmap {
        val bmp = Bitmap.createBitmap(SIZE, SIZE + CAPTION_H, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(Color.rgb(0x20, 0x20, 0x24))
        val view = frame?.let(PodFrameView::of)
        val night = view?.night == true
        val face = if (night) Color.BLACK else Color.rgb(0x16, 0x1A, 0x22)
        c.drawRoundRect(RectF(10f, 10f, SIZE - 10f, SIZE - 10f), 40f, 40f, paint(face))
        c.drawRoundRect(RectF(10f, 10f, SIZE - 10f, SIZE - 10f), 40f, 40f, paint(Color.GRAY, stroke = 3f))
        val ink = Color.WHITE
        val lines = mutableListOf<String>()
        if (view == null) {
            c.drawText("relogio do Pod", SIZE / 2f, SIZE / 2f, paint(Color.GRAY, size = 44f))
            lines += "nenhum quadro de navegacao (o Pod mostra o proprio relogio)"
        } else {
            drawScreen(c, view, ink, lines)
        }
        val tp = paint(Color.WHITE, size = 22f).apply { textAlign = Paint.Align.LEFT }
        (listOf(caption) + lines).filter { it.isNotEmpty() }.take(5).forEachIndexed { i, s -> c.drawText(s, 16f, SIZE + 30f + i * 28f, tp) }
        return bmp
    }

    private fun drawScreen(c: Canvas, v: PodFrameView, ink: Int, lines: MutableList<String>) {
        val big = v.icon
        val name = ArrowTrial.label(big)
        val known = v.icon != COMPASS && drawGlyph(c, big, SIZE / 2f, 170f, 150f, ink)
        if (v.icon == COMPASS) {
            c.drawText("bussola ${compassName(v.compass)}", SIZE / 2f, 200f, paint(GOLD, size = 56f, bold = true))
        } else if (!known) {
            c.drawText("0x%02X".format(big), SIZE / 2f, 200f, paint(GOLD, size = 64f, bold = true))
        }
        if (v.distanceText.isNotEmpty()) c.drawText(v.distanceText, SIZE / 2f, 345f, paint(ink, size = 84f, bold = true))
        if (v.next != NO_NEXT) {
            c.drawRoundRect(RectF(360f, 36f, 450f, 126f), 14f, 14f, paint(Color.rgb(0x30, 0x34, 0x40)))
            if (!drawGlyph(c, v.next, 405f, 82f, 52f, GOLD)) c.drawText("%02X".format(v.next), 405f, 92f, paint(GOLD, size = 32f))
        }
        if (v.bottomText.isNotEmpty()) c.drawText(v.bottomText, SIZE / 2f, 430f, paint(Color.LTGRAY, size = 40f))
        lines += name
        lines += "distancia ${v.distanceText.ifEmpty { "-" }}   faixa de proximidade ${v.band}   ${if (v.night) "noite" else "dia"}"
        lines += "seta pequena: " + if (v.next == NO_NEXT) "nenhuma" else ArrowTrial.label(v.next)
        lines += "linha de baixo: ${v.bottomText.ifEmpty { "(vazia)" }}"
    }

    private fun compassName(code: Int): String = PodCompass.entries.firstOrNull { it.code == code }?.name ?: "?"

    /** The glyph of [icon] centred at ([cx], [cy]) in a box of [size]; false when it has none here. */
    private fun drawGlyph(c: Canvas, icon: Int, cx: Float, cy: Float, size: Float, color: Int): Boolean {
        val stroke = size / 7f
        val p = paint(color, stroke = stroke)
        val bend = BENDS[icon]
        when {
            bend != null -> arrow(c, p, cx, cy, size, bend)
            icon == PodManeuverMap.UTURN_RIGHT || icon == PodManeuverMap.UTURN_LEFT -> uturn(c, p, cx, cy, size, left = icon == PodManeuverMap.UTURN_LEFT)
            icon == PodManeuverMap.ARRIVE || icon == PodManeuverMap.ARRIVE_LEFT || icon == PodManeuverMap.ARRIVE_RIGHT -> {
                c.drawCircle(cx, cy, size * 0.45f, p)
                c.drawCircle(cx, cy, size * 0.15f, paint(color))
                if (icon == PodManeuverMap.ARRIVE_LEFT) c.drawLine(cx - size * 0.6f, cy + size * 0.5f, cx - size * 0.3f, cy + size * 0.5f, p)
                if (icon == PodManeuverMap.ARRIVE_RIGHT) c.drawLine(cx + size * 0.3f, cy + size * 0.5f, cx + size * 0.6f, cy + size * 0.5f, p)
            }
            icon == PodManeuverMap.DEPART -> {
                c.drawCircle(cx, cy + size * 0.35f, size * 0.12f, paint(color))
                arrow(c, p, cx, cy - size * 0.1f, size * 0.8f, 0f)
            }
            icon in ROUNDABOUTS -> roundabout(c, p, cx, cy, size, icon)
            icon == PodManeuverMap.RECALCULATING -> {
                c.drawArc(RectF(cx - size * 0.45f, cy - size * 0.45f, cx + size * 0.45f, cy + size * 0.45f), 20f, 290f, false, p)
                c.drawText("recalculando", cx, cy + size * 0.85f, paint(color, size = size * 0.28f))
            }
            icon == PodManeuverMap.NO_DATA -> c.drawText("sem dados", cx, cy + size * 0.1f, paint(color, size = size * 0.35f, bold = true))
            icon == PodManeuverMap.LOW_BATTERY -> c.drawText("bateria baixa", cx, cy + size * 0.1f, paint(color, size = size * 0.3f, bold = true))
            else -> return false
        }
        return true
    }

    /** An arrow that goes up from the bottom of its box, then bends by [degrees] (negative to the left) and ends in a head. */
    private fun arrow(c: Canvas, p: Paint, cx: Float, cy: Float, size: Float, degrees: Float) {
        val half = size / 2f
        val bendAt = cy + size * 0.05f
        val len = size * 0.55f
        val rad = Math.toRadians(degrees.toDouble())
        val ex = cx + (Math.sin(rad) * len).toFloat()
        val ey = bendAt - (Math.cos(rad) * len).toFloat()
        val path = Path().apply { moveTo(cx, cy + half); lineTo(cx, bendAt); lineTo(ex, ey) }
        c.drawPath(path, p)
        // the head: two strokes back from the tip, at 150 degrees either side of the way it points
        val head = size * 0.28f
        for (side in doubleArrayOf(-1.0, 1.0)) {
            val a = rad + Math.PI + side * Math.toRadians(35.0)
            c.drawLine(ex, ey, ex + (Math.sin(a) * head).toFloat(), ey - (Math.cos(a) * head).toFloat(), p)
        }
    }

    /** Up the near leg, over the top and down the far one, with its head pointing down; mirrored for a U-turn to the left. */
    private fun uturn(c: Canvas, p: Paint, cx: Float, cy: Float, size: Float, left: Boolean) {
        val s = if (left) 1f else -1f
        val r = size * 0.28f
        val top = cy - size * 0.25f
        val endY = cy + size * 0.3f
        val path = Path().apply {
            moveTo(cx + s * r, cy + size * 0.5f)
            lineTo(cx + s * r, top + r)
            arcTo(RectF(cx - r, top, cx + r, top + 2 * r), if (left) 0f else 180f, if (left) -180f else 180f)
            lineTo(cx - s * r, endY)
        }
        c.drawPath(path, p)
        val head = size * 0.22f
        c.drawLine(cx - s * r, endY, cx - s * r - head, endY - head, p)
        c.drawLine(cx - s * r, endY, cx - s * r + head, endY - head, p)
    }

    private fun roundabout(c: Canvas, p: Paint, cx: Float, cy: Float, size: Float, icon: Int) {
        val clockwise = icon in PodManeuverMap.ROUNDABOUT_CW..(PodManeuverMap.ROUNDABOUT_CW + EXITS)
        val exit = if (clockwise) icon - PodManeuverMap.ROUNDABOUT_CW else icon - PodManeuverMap.ROUNDABOUT_CCW
        c.drawCircle(cx, cy + size * 0.1f, size * 0.28f, p)
        c.drawLine(cx, cy + size * 0.5f, cx, cy + size * 0.38f, p)
        c.drawText(if (exit == 0) "" else "$exit", cx, cy + size * 0.2f, paint(p.color, size = size * 0.42f, bold = true))
        c.drawText(if (clockwise) "horario" else "anti-horario", cx, cy - size * 0.35f, paint(p.color, size = size * 0.2f))
    }

    private const val COMPASS = 0x41
    private const val NO_NEXT = 0xFF
    private const val EXITS = 9
    private val ROUNDABOUTS = (PodManeuverMap.ROUNDABOUT_CW..(PodManeuverMap.ROUNDABOUT_CW + EXITS)).toSet() +
        (PodManeuverMap.ROUNDABOUT_CCW..(PodManeuverMap.ROUNDABOUT_CCW + EXITS)).toSet()
}
