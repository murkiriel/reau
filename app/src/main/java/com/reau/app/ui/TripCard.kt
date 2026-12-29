package com.reau.app.ui

import com.reau.app.trips.TripFrame
import com.reau.app.trips.TripLine
import com.reau.app.trips.TripPlace
import com.reau.app.trips.TripShape
import java.text.BreakIterator
import java.util.Locale

/** The letters of a [TripCard]: how large they are, in its pixels, and in which colour (0xAARRGGBB). */
internal enum class TripType(val size: Float, val color: Int) {
    NAME(60f, TripCard.MARFIM),
    DAY(34f, TripCard.OURO_SUAVE),
    NUMBER(48f, TripCard.MARFIM),
    LABEL(26f, TripCard.SOFT),
    BRAND(44f, TripCard.MARFIM),
    BRAND_END(44f, TripCard.OURO),
}

/** The lines of a [TripCard]. */
internal enum class TripStroke {
    PATH, GAP, SCALE,

    /** In the video, the way that the bike has not come to yet, ridden or not seen; in three dimensions, the shadow of the path, and what holds the bike over the ground. */
    AHEAD, GAP_AHEAD, SHADOW, STEM,
}

/** A place on a [TripCard], in its pixels. */
internal data class TripSpot(val x: Float, val y: Float)

/** What a [TripCard] is painted with: a canvas of Android in the app, and in the tests a list of what was asked for. */
internal interface TripBrush {
    /** How wide [text] is. */
    fun width(text: String, type: TripType): Float

    /** [text] from [x] on, standing on [y]. */
    fun text(text: String, x: Float, y: Float, type: TripType)

    /** The same with the letters at [by] of their size, under 1: a number too wide for its column. */
    fun smaller(text: String, x: Float, y: Float, type: TripType, by: Float) = text(text, x, y, type)

    /** The ground of the drawing, from the corner [from] to the corner [to]. */
    fun panel(from: TripSpot, to: TripSpot)

    fun line(through: List<TripSpot>, stroke: TripStroke)

    /** The mark of where the trip started, or of where it ended. */
    fun mark(at: TripSpot, start: Boolean)

    /** The one mark of a trip that ended where it started, half of each ([marks]). */
    fun bothMark(at: TripSpot)

    /** A piece of the curtain under the road in three dimensions, [ahead] of the bike or behind it. */
    fun fill(corners: List<TripSpot>, ahead: Boolean)

    /** The bike, in the video; hollow when where it was is not known. */
    fun bike(at: TripSpot, known: Boolean)
}

/**
 * One frame of the video: the bike at [here] [tMs] after the start of the trip, [known] or only last seen there. [done]: the ride is over, and the whole of it is shown. [gone] is how much of the video there was before it,
 * from 0 to 1.
 */
internal class TripCardRide(
    val tMs: Int, val here: TripPlace, val known: Boolean = true, val done: Boolean = false, val solid: TripFilmSolid? = null, val gone: Float = 0f,
)

/** What is written on a [TripCard], in the language and the units of the screen. [figures] are numbers with their names under them; [hidden] says that the two ends are not there, and is null when they are. */
internal class TripCardWords(
    val name: String, val day: String, val figures: List<Pair<String, String>>, val marks: Marks, val hidden: String?,
    /** Which number each of the [figures] is, by [TripFigure.tag]: the video says each as it was on the way. */
    val tags: List<String> = emptyList(),
) {
    /** All of it in one text, for who does not see the picture. */
    val said: String get() = (listOf(name, day) + figures.map { (number, name) -> "$name $number" } + listOfNotNull(hidden)).joinToString()

    /** The names of the marks of the drawing. */
    class Marks(val start: String, val end: String, val gap: String, val north: String)
}

/**
 * The picture of a trip that goes to other people: what it is called, when it was, its path with no map under it, its numbers, and REau's name. Always dark and always of the same size, whatever the phone's theme and
 * the size of its letters are. This says what goes where; a [TripBrush] paints it. With its ends hidden the path has no marks there: it is cut, and where it is cut is no start and no end.
 *
 * A frame of the video is the same card, [high] as the video asks, with the path as far as the [ride] has come.
 */
internal class TripCard(
    private val shape: TripShape, private val words: TripCardWords, private val numbers: TripNumbers, private val locale: Locale,
    private val high: Float = HIGH, private val ride: TripCardRide? = null,
) {
    fun paint(brush: TripBrush) {
        val top = head(brush)
        val bottom = figures(brush, foot(brush))
        brush.panel(TripSpot(MARGIN, top), TripSpot(WIDE - MARGIN, bottom))
        drawing(brush, top, bottom)
    }

    /** Its name and its day; gives where they end. */
    private fun head(brush: TripBrush): Float {
        var y = MARGIN + TripType.NAME.size * RISE
        for ((i, line) in lines(brush, words.name, TripType.NAME, INSIDE).withIndex()) {
            if (i > 0) y += TripType.NAME.size * LINE
            brush.text(line, MARGIN, y, TripType.NAME)
        }
        y += TripType.DAY.size * LINE + GAP / 2
        brush.text(lines(brush, words.day, TripType.DAY, INSIDE, most = 1).first(), MARGIN, y, TripType.DAY)
        return y + GAP
    }

    /** REau's name and, beside it, that the ends are hidden; gives where they begin. */
    private fun foot(brush: TripBrush): Float {
        val y = high - MARGIN
        val end = MARGIN + brush.width(BRAND, TripType.BRAND)
        brush.text(BRAND, MARGIN, y, TripType.BRAND)
        brush.text(BRAND_END, end, y, TripType.BRAND_END)
        val room = WIDE - MARGIN - (end + brush.width(BRAND_END, TripType.BRAND_END) + GAP)
        val said = words.hidden?.let { lines(brush, it, TripType.LABEL, room) }.orEmpty()
        for ((i, line) in said.withIndex()) {
            brush.text(line, WIDE - MARGIN - brush.width(line, TripType.LABEL), y - (said.lastIndex - i) * TripType.LABEL.size * LINE, TripType.LABEL)
        }
        return y - maxOf(TripType.BRAND.size, said.size * TripType.LABEL.size * LINE) - GAP
    }

    /** The numbers, in rows that end at [bottom]; gives where the drawing over them ends. */
    private fun figures(brush: TripBrush, bottom: Float): Float {
        var y = bottom
        for ((row, columns) in rows().asReversed()) {
            val room = INSIDE / columns
            val names = row.map { (_, name) -> lines(brush, name, TripType.LABEL, room - GAP / 2) }
            val high = names.maxOf { it.size } * TripType.LABEL.size * LINE
            for ((column, figure) in row.withIndex()) {
                val x = MARGIN + column * room
                number(brush, figure.first, x, y - high - GAP / 4, room - GAP / 4)
                for ((i, line) in names[column].withIndex()) brush.text(line, x, y - high + (i + 1) * TripType.LABEL.size * LINE - GAP / 4, TripType.LABEL)
            }
            y -= high + TripType.NUMBER.size * LINE + GAP
        }
        return y + GAP / 4
    }

    /** A number is never cut: one wider than [wide] (a time of 10 h or more, in the longest words) has smaller letters. */
    private fun number(brush: TripBrush, text: String, x: Float, y: Float, wide: Float) {
        val by = wide / brush.width(text, TripType.NUMBER)
        if (by < 1) brush.smaller(text, x, y, TripType.NUMBER, by) else brush.text(text, x, y, TripType.NUMBER)
    }

    /**
     * The numbers in rows, each with how many columns it has. The picture's are three to a row. A video's leave none alone in one: four are two and two, and seven three and then four, since of these the last four are
     * short (speeds and heights) and a row less is more room for the drawing.
     */
    private fun rows(): List<Pair<List<Pair<String, String>>, Int>> {
        val all = words.figures
        return when {
            ride != null && all.size == COLUMNS + 1 -> all.chunked(2).map { it to 2 }
            ride != null && all.size == COLUMNS * 2 + 1 -> listOf(all.take(COLUMNS) to COLUMNS, all.drop(COLUMNS) to COLUMNS + 1)
            else -> all.chunked(COLUMNS).map { it to COLUMNS }
        }
    }

    /** The path, and under it its scale and what each mark is, between [top] and [bottom]. */
    private fun drawing(brush: TripBrush, top: Float, bottom: Float) {
        val legend = Legend(brush)
        val solid = ride?.solid
        var rows = 1
        fun room() = bottom - top - INSET * 2 - rows * ROW - GAP / 2
        fun framed() = TripFrame(shape, LEGEND, room()).takeIf { solid == null }
        var frame = framed()
        // How long the scale is depends on the room of the drawing, and that on how many rows the legend takes.
        while (legend.rows(frame) > rows) {
            rows++
            frame = framed()
        }
        val corner = TripSpot(MARGIN + INSET, top + INSET)
        frame?.let { flatPath(brush, it, corner) } ?: solid?.paint(brush, corner, TripSpot(LEGEND, room()), checkNotNull(ride), marked = words.hidden == null)
        legend.paint(frame, bottom - INSET - rows * ROW)
    }

    private fun flatPath(brush: TripBrush, frame: TripFrame, corner: TripSpot) {
        fun spot(place: TripPlace) = TripSpot(corner.x + frame.x(place), corner.y + frame.y(place))
        val lines = shape.lines.sortedBy { it.known }
        fun draw(line: TripLine, known: TripStroke, unknown: TripStroke) = brush.line(line.places.map(::spot), if (line.known) known else unknown)
        val moving = ride?.takeUnless { it.done }
        if (moving == null) {
            for (line in lines) draw(line, TripStroke.PATH, TripStroke.GAP)
        } else {
            for (line in lines) draw(line, TripStroke.AHEAD, TripStroke.GAP_AHEAD)
            for (line in lines) line.until(moving.tMs, moving.here)?.let { draw(it, TripStroke.PATH, TripStroke.GAP) }
        }
        if (words.hidden == null) {
            brush.marks(spot(shape.start), if (moving == null) spot(shape.end) else null)
        }
        moving?.let { brush.bike(spot(it.here), it.known) }
    }

    /** The scale of the drawing and what each of its marks is, from left to right, in as many rows as they need. */
    private inner class Legend(private val brush: TripBrush) {
        /** A mark, so many pixels wide, that [draw] draws from its left end and its middle; and its [name] after it. */
        private inner class Item(val name: String, sample: Float, val draw: (Float, Float) -> Unit) {
            val before = if (sample > 0) sample + GAP / 4 else 0f
            val wide = before + brush.width(name, TripType.LABEL)
        }

        /** What says how far and where north is: with no [frame] the drawing is in three dimensions, which has no scale, and whose north turns with it. */
        private fun ground(frame: TripFrame?): List<Item> {
            if (frame == null) {
                val solid = checkNotNull(ride?.solid)
                val north = Item(words.marks.north, SAMPLE) { x, y -> northArrow(brush, TripSpot(x + SAMPLE / 2, y), solid.view) }
                return listOfNotNull(solid.taller?.let { Item(it, 0f) { _, _ -> } }, north)
            }
            val bar = numbers.bar(LEGEND / SCALE_PART / frame.pxPerMetre)
            val long = (bar.meters * frame.pxPerMetre).toFloat()
            return listOf(Item(bar.text, long) { x, y -> scale(x, y, long) }, Item("↑ ${words.marks.north}", 0f) { _, _ -> })
        }

        private fun items(frame: TripFrame?): List<Item> {
            val ends = listOf(true to words.marks.start, false to words.marks.end).takeIf { words.hidden == null }.orEmpty()
            return ground(frame) +
                ends.map { (start, name) -> Item(name, SAMPLE) { x, y -> brush.mark(TripSpot(x + SAMPLE / 2, y), start) } } +
                listOfNotNull(Item(words.marks.gap, SAMPLE * 2) { x, y -> flat(x, y, SAMPLE * 2, TripStroke.GAP) }.takeIf { shape.hasGaps })
        }

        private fun flat(x: Float, y: Float, long: Float, stroke: TripStroke) = brush.line(listOf(TripSpot(x, y), TripSpot(x + long, y)), stroke)

        private fun scale(x: Float, y: Float, long: Float) {
            flat(x, y, long, TripStroke.SCALE)
            for (end in listOf(x, x + long)) brush.line(listOf(TripSpot(end, y - TICK), TripSpot(end, y + TICK)), TripStroke.SCALE)
        }

        fun rows(frame: TripFrame?): Int = rowsOf(items(frame)).size

        private fun rowsOf(items: List<Item>): List<List<Item>> {
            val rows = arrayListOf(ArrayList<Item>())
            for (item in items) {
                val taken = rows.last().sumOf { (it.wide + GAP).toDouble() }
                if (rows.last().isNotEmpty() && taken + item.wide > LEGEND) rows += ArrayList<Item>()
                rows.last() += item
            }
            return rows
        }

        fun paint(frame: TripFrame?, top: Float) {
            for ((i, row) in rowsOf(items(frame)).withIndex()) {
                val middle = top + (i + 0.5f) * ROW
                var x = MARGIN + INSET
                for (item in row) {
                    item.draw(x, middle)
                    brush.text(item.name, x + item.before, middle + TripType.LABEL.size * RISE / 2, TripType.LABEL)
                    x += item.wide + GAP
                }
            }
        }
    }

    /** [text] in up to [most] lines of [wide] pixels, broken between words; what does not fit ends in "…". */
    private fun lines(brush: TripBrush, text: String, type: TripType, wide: Float, most: Int = 2): List<String> {
        val lines = ArrayList<String>()
        var rest = text
        while (lines.size < most - 1 && brush.width(rest, type) > wide) {
            val at = breakOf(rest, BreakIterator.getLineInstance(locale)) { brush.width(it.trimEnd(), type) <= wide } ?: break
            lines += rest.take(at).trimEnd()
            rest = rest.drop(at)
        }
        if (brush.width(rest, type) > wide) {
            val at = breakOf(rest, BreakIterator.getCharacterInstance(locale)) { brush.width("${it.trimEnd()}…", type) <= wide } ?: 0
            rest = "${rest.take(at).trimEnd()}…"
        }
        return lines + rest
    }

    /** The last place where [text] may be broken with what is before it still fitting; null when there is none. */
    private fun breakOf(text: String, breaks: BreakIterator, fits: (String) -> Boolean): Int? {
        breaks.setText(text)
        return generateSequence(breaks.first()) { breaks.next().takeIf { it != BreakIterator.DONE } }.drop(1).takeWhile { fits(text.take(it)) }.lastOrNull()
    }

    companion object {
        const val WIDE = 1_080f
        const val HIGH = 1_350f

        /** The radius of the marks of where a trip started and ended ([marks]). */
        const val DOT = 18f

        /** The colours of REau's dark theme, which a picture has whatever the theme in force. */
        const val MARFIM = 0xFFECE7DD.toInt()
        const val OURO = 0xFFE1AD01.toInt()
        const val OURO_SUAVE = 0xFFC5A059.toInt()
        const val SOFT = 0xFFB9B2A3.toInt()
        const val GROUND = 0xFF121212.toInt()
        const val PANEL = 0xFF211D16.toInt()

        private const val MARGIN = 72f
        private const val INSIDE = WIDE - MARGIN * 2

        /** Around the path inside its panel, so that the marks at its ends are whole. */
        private const val INSET = 44f
        private const val LEGEND = INSIDE - INSET * 2
        private const val GAP = 40f
        private const val COLUMNS = 3

        /** From the line that letters stand on to their top, and from one line to the next, as parts of their size. */
        private const val RISE = 0.75f
        private const val LINE = 1.25f
        private const val ROW = 46f
        private const val SAMPLE = 36f
        private const val TICK = 9f

        /** The scale takes at most this part of the drawing's width. */
        private const val SCALE_PART = 3
        private const val BRAND = "RE"
        private const val BRAND_END = "au"
    }
}
