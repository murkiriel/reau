package com.reau.app.video

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * The colour of the floating bar of Android Auto 18.3 as a judge of "a map or not a map", read from the same [PictureLook.SAMPLE_W]×[PictureLook.SAMPLE_H]
 * copy of the picture the net reads (RGBA, rows from the top), with nothing more asked of the graphics chip. Over a map the bar is white (by night, nearly
 * black); over the app menu and every other app it is grey (by night, a lighter near-black). It says nothing about which app it is.
 *
 * The colour alone is not enough: the solid black bar of the layouts before has nearly the colour of the night map. So the answer is [Answer.UNKNOWN] unless
 * all of these hold:
 * - the four colours of the assistant's star are where the bar has it, at the right or at the left (the older layouts have no coloured star there), or, on the
 *   day's grey of an app only, the grey star Android Auto draws while the assistant is not ready (seen over an app and over a call's card);
 * - the gaps of the bar between its icons are one flat colour;
 * - that colour is one of the four known, with a gap between a map's and an app's;
 * - the rest of the picture is not one flat colour (a loading or a blank screen).
 *
 * Measured on one phone, at 800×480 and the default density, with the bar at the right and at the left; another size, density or phone that moves the bar or
 * paints it otherwise gets [Answer.UNKNOWN] and the net's answer is used as before ([join]).
 */
object BarLook {
    enum class Answer { MAP, NOT_MAP, UNKNOWN }

    /** The answer and, when the bar was recognised, the colour read off it and its side. Reuse one instance: [read] allocates nothing then. */
    class Result(
        @JvmField var answer: Answer = Answer.UNKNOWN,
        @JvmField var red: Int = 0,
        @JvmField var green: Int = 0,
        @JvmField var blue: Int = 0,
        @JvmField var atRight: Boolean = false,
        /** Whether the bar's shape was found (the star and the flat gaps), whatever its colour said. */
        @JvmField var found: Boolean = false,
    )

    /**
     * What the screen is taken for, from what the bar said ([bar]) and what the net said ([net], and [best], the class it put first): the bar's map is a
     * map; its "not a map" keeps the net's menu or app, and turns a map or an unsure answer into the apps. An unsure answer that leaned to the menu stays
     * unsure: the menu and the apps have their own crops and the joystick's select counts only in the menu, and the bar does not tell the two apart. With
     * the bar unknown the net's answer is untouched.
     */
    fun join(bar: Answer, net: PictureLook.Kind, best: PictureLook.Kind?): PictureLook.Kind = when (bar) {
        Answer.UNKNOWN -> net
        Answer.MAP -> PictureLook.Kind.MAP
        Answer.NOT_MAP -> when {
            net == PictureLook.Kind.MENU || net == PictureLook.Kind.APPS -> net
            net == PictureLook.Kind.UNSURE && best == PictureLook.Kind.MENU -> net
            else -> PictureLook.Kind.APPS
        }
    }

    @Synchronized
    fun read(rgba: ByteArray, width: Int, height: Int, into: Result = Result()): Answer {
        into.answer = Answer.UNKNOWN
        into.found = false
        val sized = width == W && height == H && rgba.size >= W * H * BYTES
        if (sized && findBar(rgba, into)) {
            val said = colourSays(into.red, into.green, into.blue)
            if (said != Answer.UNKNOWN && !blankContent(rgba)) into.answer = said
        }
        return into.answer
    }

    /** The star at one of the sides and the gaps of the bar there one flat colour, which goes into [into]. */
    private fun findBar(rgba: ByteArray, into: Result): Boolean {
        into.atRight = hasStar(rgba, RIGHT)
        into.found = if (into.atRight || hasStar(rgba, LEFT)) {
            flatGaps(rgba, if (into.atRight) RIGHT else LEFT, into)
        } else {
            into.atRight = greyBar(rgba, RIGHT, into)
            into.atRight || greyBar(rgba, LEFT, into)
        }
        return into.found
    }

    /** The bar with its star grey: the gaps the day's grey of an app, and the star's six cells greys darker than them, the middle ones much darker. */
    private fun greyBar(rgba: ByteArray, base: Int, into: Result): Boolean {
        val dayApp = flatGaps(rgba, base, into) && into.red >= DAY_APP_FROM && colourSays(into.red, into.green, into.blue) == Answer.NOT_MAP
        val bar = into.red + into.green + into.blue
        fun darker(x: Int, y: Int, by: Int): Boolean {
            val r = at(rgba, x, y, 0)
            val g = at(rgba, x, y, 1)
            val b = at(rgba, x, y, 2)
            return max(r, max(g, b)) - min(r, min(g, b)) <= MAX_TINT && bar - (r + g + b) >= by * CHANNELS
        }
        val left = base + STAR_X
        return dayApp &&
            (left..left + 1).all { darker(it, STAR_Y - 1, GREY_TIP) && darker(it, STAR_Y, GREY_BODY) && darker(it, STAR_Y + 1, GREY_TIP) } &&
            !darker(left - 1, STAR_Y, GREY_BODY) && !darker(left + 2, STAR_Y, GREY_BODY)
    }

    /** The four colours of the assistant's star, [base] columns from the left: yellow at its left, blue at its right, red above and green below. */
    private fun hasStar(rgba: ByteArray, base: Int): Boolean {
        val yellow = base + STAR_X
        val blue = yellow + 1
        val top = STAR_Y - 1
        val red = max(at(rgba, yellow, top, 0) - at(rgba, yellow, top, 1), at(rgba, blue, top, 0) - at(rgba, blue, top, 1))
        return min(at(rgba, yellow, STAR_Y, 0), at(rgba, yellow, STAR_Y, 1)) - at(rgba, yellow, STAR_Y, 2) >= STAR_MARGIN &&
            at(rgba, blue, STAR_Y, 2) - at(rgba, blue, STAR_Y, 0) >= STAR_MARGIN &&
            red >= STAR_MARGIN &&
            at(rgba, yellow, STAR_Y + 1, 1) - at(rgba, yellow, STAR_Y + 1, 0) >= STAR_MARGIN
    }

    /** The colour of the bar's gaps (the median of their cells) into [into]; false when too few of them are near it (not a bar, or something over it). */
    private fun flatGaps(rgba: ByteArray, base: Int, into: Result): Boolean {
        fun median(channel: Int): Int {
            var n = 0
            for (row in GAP_ROWS) {
                for (x in base + 1..base + GAP_COLUMNS) gap[n++] = at(rgba, x, row, channel)
            }
            gap.sort()
            return gap[n / 2]
        }
        into.red = median(0)
        into.green = median(1)
        into.blue = median(2)
        middle[0] = into.red
        middle[1] = into.green
        middle[2] = into.blue
        var near = 0
        for (row in GAP_ROWS) {
            for (x in base + 1..base + GAP_COLUMNS) {
                if (nearMiddle(rgba, x, row, GAP_TOLERANCE)) near++
            }
        }
        return near >= GAP_NEAR
    }

    private val gap = IntArray(GAP_ROW_COUNT * GAP_COLUMNS)

    private fun colourSays(r: Int, g: Int, b: Int): Answer {
        val low = min(r, min(g, b))
        val high = max(r, max(g, b))
        return when {
            high - low > MAX_TINT -> Answer.UNKNOWN
            low >= DAY_MAP_FROM || high <= NIGHT_MAP_TO -> Answer.MAP
            low >= DAY_APP_FROM && high <= DAY_APP_TO -> Answer.NOT_MAP
            low >= NIGHT_APP_FROM && high <= NIGHT_APP_TO -> Answer.NOT_MAP
            else -> Answer.UNKNOWN
        }
    }

    private val histogram = IntArray(256 * 3)
    private val middle = IntArray(3)

    /** Whether the picture beside the bars is (almost) one colour: a screen still loading, or blank, whose bar is not yet the one of what comes. */
    private fun blankContent(rgba: ByteArray): Boolean {
        histogram.fill(0)
        for (y in 0 until H) {
            for (x in CONTENT_FROM until CONTENT_TO) {
                for (c in 0..2) histogram[c * 256 + at(rgba, x, y, c)]++
            }
        }
        val cells = (CONTENT_TO - CONTENT_FROM) * H
        for (c in 0..2) {
            var value = 0
            var seen = histogram[c * 256]
            while (seen <= cells / 2) seen += histogram[c * 256 + ++value]
            middle[c] = value
        }
        var same = 0
        for (y in 0 until H) {
            for (x in CONTENT_FROM until CONTENT_TO) {
                if (nearMiddle(rgba, x, y, BLANK_TOLERANCE)) same++
            }
        }
        return same * 100 >= cells * BLANK_PERCENT
    }

    /** Whether the cell is within [tolerance] of the colour in [middle], channel by channel. */
    private fun nearMiddle(rgba: ByteArray, x: Int, y: Int, tolerance: Int): Boolean =
        abs(at(rgba, x, y, 0) - middle[0]) <= tolerance && abs(at(rgba, x, y, 1) - middle[1]) <= tolerance && abs(at(rgba, x, y, 2) - middle[2]) <= tolerance

    private fun at(rgba: ByteArray, x: Int, y: Int, channel: Int): Int = rgba[(y * W + x) * BYTES + channel].toInt() and 0xFF

    private const val W = PictureLook.SAMPLE_W
    private const val H = PictureLook.SAMPLE_H
    private const val BYTES = 4

    // The bar's first column (of the 8 it takes) at each side; the two layouts are not mirrored inside, only placed at another edge.
    private const val RIGHT = 56
    private const val LEFT = 0

    private const val STAR_X = 3
    private const val STAR_Y = 35

    /** Every one of the four colour differences of the star: the older layouts measured 1 at most, the 18.3 one 14 at least. */
    private const val STAR_MARGIN = 8

    // The grey star by channel under the bar's grey: its tips measured 11 to 22, its middle 60 to 67.
    private const val GREY_TIP = 8
    private const val GREY_BODY = 30
    private const val CHANNELS = 3

    // Rows with no icon of the bar: under the status and between the last shortcut, the grid's button and the star.
    private val GAP_ROWS = intArrayOf(12, 26, 31, 32, 33)
    private const val GAP_ROW_COUNT = 5
    private const val GAP_COLUMNS = 6
    private const val GAP_NEAR = 27
    private const val GAP_TOLERANCE = 4

    // The colours measured: day, 255 over a map and 236 to 238 over the rest; night, 12 to 15 over a map and 29 to 31 over the rest.
    private const val DAY_MAP_FROM = 247
    private const val DAY_APP_FROM = 228
    private const val DAY_APP_TO = 243
    private const val NIGHT_MAP_TO = 17
    private const val NIGHT_APP_FROM = 22
    private const val NIGHT_APP_TO = 40
    private const val MAX_TINT = 10

    private const val CONTENT_FROM = 10
    private const val CONTENT_TO = 54
    private const val BLANK_TOLERANCE = 3
    private const val BLANK_PERCENT = 98
}
