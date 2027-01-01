package com.reau.app.ui

import com.reau.app.trips.TripFrame
import com.reau.app.trips.TripLine
import com.reau.app.trips.TripPlace
import com.reau.app.trips.TripShape
import java.util.Locale

/** The letters of a [TripCard]: how large they are, in its pixels, and what they are, which says their colour ([TripPaper]). The ones ending in ON are those of the tile that is filled. */
internal enum class TripType(val size: Float, val role: TripRole) {
    NAME(60f, TripRole.INK),
    DAY(34f, TripRole.DAY),
    NUMBER(46f, TripRole.INK),
    UNIT(24f, TripRole.INK),
    TILE(24f, TripRole.SOFT),
    NUMBER_ON(46f, TripRole.ON_GOLD),
    UNIT_ON(24f, TripRole.ON_GOLD),
    TILE_ON(24f, TripRole.ON_GOLD),
    LABEL(26f, TripRole.SOFT),
    BRAND(44f, TripRole.BRAND),
    BRAND_END(44f, TripRole.ACCENT),
    NOTE(26f, TripRole.NOTE),
}

/** The lines of a [TripCard]. */
internal enum class TripStroke {
    PATH, GAP, SCALE,

    /** The cloth of a flag, and the triangle of a point of attention over what holds it apart from the way: these are filled ([flag], [sign]). */
    CLOTH, SIGN, SIGN_EDGE,

    /** The dark band behind REau's name, filled too, where the colours have it ([TripBrush.footed]). */
    FOOT,

    /** Around the way and around the way ahead, where the colours have it ([TripBrush.outlined]): painted before what it goes around. */
    EDGE, EDGE_AHEAD,

    /** In the video, the way that the bike has not come to yet, ridden or not seen; in three dimensions, the shadow of the path, and what holds the bike over the ground. */
    AHEAD, GAP_AHEAD, SHADOW, STEM,
}

/** A place on a [TripCard], in its pixels. */
internal data class TripSpot(val x: Float, val y: Float)

/** What a [TripCard] is painted with: a canvas of Android in the app, and in the tests a list of what was asked for. */
internal interface TripBrush {
    /** The way has something around it: the light colours, where gold alone is not seen. */
    val outlined: Boolean get() = true

    /** And so has the way ahead of the bike, in a video. */
    val outlinedAhead: Boolean get() = outlined

    /** REau's name is on a dark band: the light colours, where its gold would not be read. */
    val footed: Boolean get() = false

    /** How wide [text] is. */
    fun width(text: String, type: TripType): Float

    /** [text] from [x] on, standing on [y], with the letters at [by] of their size: under 1 for what is too wide for its place. */
    fun text(text: String, x: Float, y: Float, type: TripType, by: Float = 1f)

    /** The ground of the drawing, from the corner [from] to the corner [to]. */
    fun panel(from: TripSpot, to: TripSpot)

    /** The ground of one number, from [from] to [to]; [filled] is the one that stands out. */
    fun tile(from: TripSpot, to: TripSpot, filled: Boolean)

    /** The icon of a number, a drawable, in its square [side] wide from [from] on. */
    fun icon(icon: Int, from: TripSpot, side: Float, filled: Boolean)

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
internal class TripCardRide(val tMs: Int, val here: TripPlace, val known: Boolean = true, val done: Boolean = false, val gone: Float = 0f)

/**
 * How a [TripCard] is laid out beyond its words: the path in three dimensions when [solid] is there; a frame of a video when there is a [ride], and then as high as a standing screen; and where the texts broken into lines are
 * [kept], which the frames of a video share.
 */
internal class TripCardLook(
    val solid: TripFilmSolid? = null, val ride: TripCardRide? = null, val kept: HashMap<String, TripLines> = HashMap(),
    /** What is beside the way, as the rider chose to share it; in three dimensions it is in [solid]. */
    val beside: TripBeside = TripBeside(),
)

/** A text as it was broken into [lines], and how much smaller than its size it is written ([by], 1 or less). */
internal class TripLines(val lines: List<String>, val by: Float = 1f)

/** What is written on a [TripCard], in the language and the units of the screen. [figures] are numbers with their names under them; [hidden] says that the two ends are not there, and is null when they are. */
internal class TripCardWords(
    val name: String, val day: String, val figures: List<Pair<String, String>>, val marks: Marks, val hidden: String?,
    /** Which number each of the [figures] is, by [TripFigure.tag]: the video says each as it was on the way. */
    val tags: List<String> = emptyList(),
) {
    /** All of it in one text, for who does not see the picture; a number that is only of a moment has no value here, and is not said. */
    val said: String get() {
        val numbers = figures.filter { it.first.isNotEmpty() }.map { (number, name) -> "$name $number" }
        return (listOf(name, day) + numbers + listOfNotNull(hidden)).joinToString()
    }

    /** The names of the marks of the drawing. */
    class Marks(val start: String, val end: String, val gap: String, val north: String, val places: String = "", val sign: String = "")
}

/**
 * The picture of a trip that goes to other people: what it is called, when it was, its path with no map under it, its numbers each in a tile with its icon, and REau's name. Always of the same size, whatever the phone's theme
 * and the size of its letters are. This says what goes where; a [TripBrush] paints it, in the colours that it has ([TripPaper]). With its ends hidden the path has no marks there: it is cut, and where it is cut is no start and
 * no end.
 *
 * A frame of the video is the same card, as high as the video asks, with the path as far as its ride has come ([TripCardLook.ride]).
 */
internal class TripCard(
    private val shape: TripShape, private val words: TripCardWords, private val numbers: TripNumbers, private val locale: Locale,
    private val look: TripCardLook = TripCardLook(),
) {
    private val ride = look.ride
    private val high = if (ride == null) HIGH else TripFilmFrames.HIGH
    private val text = TripBreaks(locale, look.kept)

    fun paint(brush: TripBrush) {
        val top = head(brush)
        val bottom = TripTiles(brush, words, text).paint(foot(brush))
        brush.panel(TripSpot(MARGIN, top), TripSpot(WIDE - MARGIN, bottom))
        drawing(brush, top, bottom)
    }

    /** Its name and its day; gives where they end. */
    private fun head(brush: TripBrush): Float {
        var y = MARGIN + TripType.NAME.size * RISE
        for ((i, line) in text.lines(brush, words.name, TripType.NAME, INSIDE).withIndex()) {
            if (i > 0) y += TripType.NAME.size * LINE
            brush.text(line, MARGIN, y, TripType.NAME)
        }
        y += TripType.DAY.size * LINE + GAP / 2
        brush.text(text.lines(brush, words.day, TripType.DAY, INSIDE, most = 1).first(), MARGIN, y, TripType.DAY)
        return y + GAP
    }

    /** REau's name and, beside it, that the ends are hidden; gives where they begin. */
    private fun foot(brush: TripBrush): Float {
        val end = MARGIN + brush.width(BRAND, TripType.BRAND)
        val room = WIDE - MARGIN - (end + brush.width(BRAND_END, TripType.BRAND_END) + GAP)
        val said = words.hidden?.let { text.lines(brush, it, TripType.NOTE, room) }.orEmpty()
        val top = high - MARGIN - maxOf(TripType.BRAND.size, said.size * TripType.NOTE.size * LINE)
        if (brush.footed) brush.line(listOf(TripSpot(0f, top - BAND), TripSpot(WIDE, top - BAND), TripSpot(WIDE, high), TripSpot(0f, high)), TripStroke.FOOT)
        // On the band, in the middle of it.
        val y = high - MARGIN + if (brush.footed) BAND_DROP else 0f
        brush.text(BRAND, MARGIN, y, TripType.BRAND)
        brush.text(BRAND_END, end, y, TripType.BRAND_END)
        for ((i, line) in said.withIndex()) {
            brush.text(line, WIDE - MARGIN - brush.width(line, TripType.NOTE), y - (said.lastIndex - i) * TripType.NOTE.size * LINE, TripType.NOTE)
        }
        return top - GAP
    }

    /** The path, and under it its scale and what each mark is, between [top] and [bottom]. */
    private fun drawing(brush: TripBrush, top: Float, bottom: Float) {
        val legend = Legend(brush)
        val solid = look.solid
        var rows = 1
        fun room() = bottom - top - INSET * 2 - rows * ROW - GAP / 2
        fun framed() = TripFrame(shape, LEGEND, room(), look.beside.places.map(shape::placeOf)).takeIf { solid == null }
        var frame = framed()
        // How long the scale is depends on the room of the drawing, and that on how many rows the legend takes.
        while (legend.rows(frame) > rows) {
            rows++
            frame = framed()
        }
        val corner = TripSpot(MARGIN + INSET, top + INSET)
        frame?.let { flatPath(brush, it, corner) } ?: solid?.paint(brush, corner, TripSpot(LEGEND, room()), ride, marked = words.hidden == null)
        legend.paint(frame, bottom - INSET - rows * ROW)
    }

    private fun flatPath(brush: TripBrush, frame: TripFrame, corner: TripSpot) {
        fun spot(place: TripPlace) = TripSpot(corner.x + frame.x(place), corner.y + frame.y(place))
        val lines = shape.lines.sortedBy { it.known }
        fun draw(line: TripLine, known: TripStroke, unknown: TripStroke) = way(brush, line.places.map(::spot), if (line.known) known else unknown)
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
        for (point in look.beside.signs) brush.sign(spot(shape.placeOf(point)))
        for (point in look.beside.places) brush.flag(spot(shape.placeOf(point)))
        moving?.let { brush.bike(spot(it.here), it.known) }
    }

    /** A line of the way, with what goes around it painted first where the colours have it. */
    private fun way(brush: TripBrush, through: List<TripSpot>, stroke: TripStroke) {
        val around = when (stroke) {
            TripStroke.PATH -> TripStroke.EDGE
            TripStroke.AHEAD -> TripStroke.EDGE_AHEAD
            else -> null
        }
        if (brush.outlined) around?.let { brush.line(through, it) }
        brush.line(through, stroke)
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
                val solid = checkNotNull(look.solid)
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
                beside() +
                listOfNotNull(Item(words.marks.gap, SAMPLE * 2) { x, y -> flat(x, y, SAMPLE * 2, TripStroke.GAP) }.takeIf { shape.hasGaps })
        }

        /** What the flags and the triangles are, each only when the drawing has one. */
        private fun beside(): List<Item> = listOfNotNull(
            Item(words.marks.places, CARD_FLAG_WIDE) { x, y -> brush.flag(TripSpot(x, y + CARD_FLAG_HIGH / 2)) }.takeIf { look.beside.places.isNotEmpty() },
            Item(words.marks.sign, CARD_SIGN_HALF * 2) { x, y -> brush.sign(TripSpot(x + CARD_SIGN_HALF, y)) }.takeIf { look.beside.signs.isNotEmpty() },
        )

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

    companion object {
        const val WIDE = 1_080f
        const val HIGH = 1_350f

        /** What is around the whole, and between the margins. */
        const val MARGIN = 72f
        const val INSIDE = WIDE - MARGIN * 2

        /** The radius of the marks of where a trip started and ended ([marks]). */
        const val DOT = 18f


        /** Around the path inside its panel, so that the marks at its ends are whole. */
        private const val INSET = 44f
        private const val LEGEND = INSIDE - INSET * 2
        private const val GAP = 40f


        /** From the line that letters stand on to their top, and from one line to the next, as parts of their size. */
        const val RISE = 0.75f
        const val LINE = 1.25f
        private const val ROW = 46f
        private const val SAMPLE = 36f
        private const val TICK = 9f

        /** The scale takes at most this part of the drawing's width. */
        private const val SCALE_PART = 3
        /** From the top of the foot's letters to that of the band behind them, and how much lower they are on it. */
        private const val BAND = 12f
        private const val BAND_DROP = 22f
        private const val BRAND = "RE"
        private const val BRAND_END = "au"
    }
}
