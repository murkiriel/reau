package com.reau.app.video

import com.reau.app.dash.CallRole
import com.reau.app.dash.CallSpan
import java.text.BreakIterator
import java.util.Locale

/** The name as it is drawn: [text] (cut with an ellipsis when even the smallest letters were too wide) at [letters] pixels. */
data class NameFit(val text: String, val letters: Float)

/**
 * Where everything of the call card goes ([CallCardInk] draws it, the compositor lays it): a pill at the top of the glass, centred, with a handset, a small line of hints
 * and the name below it. All in the dash's 526×300 frame pixels, no Android class here so the unit tests look at the numbers. The pill is 236×56, 28 px from the top:
 * the round glass is still wide enough there (see the test). It sits over the volume card's place (y 12 to 60), which wins while it shows ([OverlayRules]), and over the
 * joystick's legend, which is not drawn while there is a call.
 */
object CallCardLayout {
    const val WIDTH = 236
    const val HEIGHT = 56

    /** The pill's top-left corner on the frame: centred across, 28 px from the top. */
    const val X = DashGlass.FRAME_W / 2 - WIDTH / 2
    const val Y = 28

    const val RADIUS = 12f
    const val BORDER = 2f

    /** The handset's box and its place in the pill. */
    const val ICON = 24
    const val ICON_X = 12
    const val ICON_Y = 16

    /** The left edge of both lines, and how wide they may be: up to 224 px from the pill's left edge. */
    const val TEXT_X = 46
    const val TEXT_MAX_W = 178

    /** The small line (hints, time): the letters' height and its baseline. */
    const val HINT_LETTERS = 14f
    const val HINT_BASELINE = 21

    /** The name: the biggest letters, the smallest it is squeezed to, and its baseline. */
    const val NAME_LETTERS = 23f
    const val NAME_LETTERS_MIN = 19f
    const val NAME_BASELINE = 46

    /** What a name too long even in the smallest letters ends with. */
    const val ELLIPSIS = "…"

    /** The shapes that stand for the arrows and the dot in the small line (drawn, not typed: no font has to have them): their width and the gap to the word. */
    const val MARK_W = 8f
    const val MARK_GAP = 4f

    /** Whether [role]'s piece carries a shape (a triangle before the answer, a triangle after the decline, a dot before the end; the hint and the missed call's words have none). */
    fun hasMark(role: CallRole): Boolean = role != CallRole.HINT && role != CallRole.MISSED

    /** The width of the small line made of [spans]: the words ([measure] gives a piece's width at the line's letters) and the shapes with their gaps. */
    fun lineWidth(spans: List<CallSpan>, measure: (String) -> Float): Float =
        spans.sumOf { (measure(it.text) + if (hasMark(it.role)) MARK_W + MARK_GAP else 0f).toDouble() }.toFloat()

    /** How much the small line is squeezed sideways to fit [TEXT_MAX_W]: 1 when it fits as it is. */
    fun lineScale(width: Float): Float = if (width <= TEXT_MAX_W || width <= 0f) 1f else TEXT_MAX_W / width

    /**
     * The name that fits [TEXT_MAX_W] ([widthOf] gives the width of a text at a size of letters): the biggest of [NAME_LETTERS] down to [NAME_LETTERS_MIN], a pixel at a time;
     * if even the smallest is too wide, the smallest with the end cut and an ellipsis in its place.
     */
    fun fitName(name: String, widthOf: (text: String, letters: Float) -> Float): NameFit {
        val letters = generateSequence(NAME_LETTERS) { it - 1f }.takeWhile { it >= NAME_LETTERS_MIN }.firstOrNull { widthOf(name, it) <= TEXT_MAX_W }
        return if (letters != null) NameFit(name, letters) else NameFit(cut(name, widthOf), NAME_LETTERS_MIN)
    }

    /**
     * The longest start of [name] that fits [TEXT_MAX_W] at [NAME_LETTERS_MIN] with the ellipsis after it (no space before it); the ellipsis alone when none does.
     * Cut only between graphemes (what a person reads as one character): a flag, a family, a skin tone or a letter with its marks goes whole or not at all.
     * java.text and not android.icu: the unit tests have to run it, on the JVM. Walked only for a name too long, when the card is drawn.
     */
    private fun cut(name: String, widthOf: (text: String, letters: Float) -> Float): String {
        val graphemes = BreakIterator.getCharacterInstance(Locale.ROOT).apply { setText(name) }
        return generateSequence(graphemes.last()) { graphemes.previous() }.takeWhile { it > 0 }.map { name.substring(0, it).trimEnd() + ELLIPSIS }
            .firstOrNull { widthOf(it, NAME_LETTERS_MIN) <= TEXT_MAX_W } ?: ELLIPSIS
    }
}

/**
 * The words of the phone lock's notice ([com.reau.app.dash.LockPill]), which are longer than the other cards': the same width, place and left edge as the call card, the title over
 * the hint, each in one line or two, and a card as tall as they need. Nothing is ever cut: the letters shrink to their smallest and then a line still too wide is squeezed.
 */
object LockCardLayout {
    const val TITLE_LETTERS = 18f
    const val TITLE_LETTERS_MIN = 15f
    const val HINT_LETTERS = 14f
    const val HINT_LETTERS_MIN = 13f

    /** From one baseline to the next, over the letters' size. */
    const val LINE_GAP = 3f

    /** Above the first line and under the last one's baseline. */
    const val PAD_TOP = 7f
    const val PAD_BOTTOM = 10f

    /** A line, the size of its letters, its baseline and how much it is squeezed sideways (1: not at all). */
    data class Line(val text: String, val letters: Float, val baseline: Float, val squeeze: Float)

    data class Card(val height: Int, val title: List<Line>, val hint: List<Line>)

    /** [widthOf] gives the width of a text at a size of letters, in the title's face ([bold] true) or the hint's. */
    fun card(title: String, hint: String, widthOf: (text: String, letters: Float, bold: Boolean) -> Float): Card {
        var y = PAD_TOP
        fun lines(block: Pair<List<String>, Float>, bold: Boolean): List<Line> = block.first.map { text ->
            val letters = block.second
            y += if (y == PAD_TOP) letters else letters + LINE_GAP
            val width = widthOf(text, letters, bold)
            Line(text, letters, y, if (width > CallCardLayout.TEXT_MAX_W) CallCardLayout.TEXT_MAX_W / width else 1f)
        }
        val top = lines(fit(title, TITLE_LETTERS, TITLE_LETTERS_MIN) { t, l -> widthOf(t, l, true) }, true)
        val bottom = lines(fit(hint, HINT_LETTERS, HINT_LETTERS_MIN) { t, l -> widthOf(t, l, false) }, false)
        val height = maxOf(kotlin.math.ceil(y + PAD_BOTTOM).toInt(), CallCardLayout.HEIGHT)
        return Card(height, top, bottom)
    }

    /** The biggest letters, from [biggest] down to [smallest], at which [text] goes in one line or two; at the smallest, the best two lines there are. */
    private fun fit(text: String, biggest: Float, smallest: Float, widthOf: (String, Float) -> Float): Pair<List<String>, Float> {
        var letters = biggest
        while (true) {
            val lines = wrap(text) { widthOf(it, letters) }
            if (letters <= smallest || lines.all { widthOf(it, letters) <= CallCardLayout.TEXT_MAX_W }) return lines to letters
            letters -= 1f
        }
    }

    /** [text] in one line when it fits, else in the two lines, broken at a space, whose wider one is the narrowest. */
    private fun wrap(text: String, widthOf: (String) -> Float): List<String> {
        if (widthOf(text) <= CallCardLayout.TEXT_MAX_W) return listOf(text)
        return text.indices.filter { text[it] == ' ' }
            .map { listOf(text.substring(0, it), text.substring(it + 1)) }
            .minByOrNull { two -> two.maxOf(widthOf) } ?: listOf(text)
    }
}

/**
 * Which of the dash video's notices are drawn when more than one is on. The volume card (top, y 12 to 60) wins over the call card (y 28 to 84): while it shows
 * the call card is not drawn, and it is back when the volume card goes. The call card wins over the joystick's legend (the middle of the frame, from y 77): while there is a
 * call the legend is not drawn. Read at each frame, with what each notice holds now.
 */
object OverlayRules {
    data class Drawn(val volume: Boolean, val call: Boolean, val legend: Boolean)

    fun drawn(volume: Boolean, call: Boolean, legend: Boolean): Drawn = Drawn(volume = volume, call = call && !volume, legend = legend && !call)
}
