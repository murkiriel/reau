package com.reau.app.ui

/** The numbers of a [TripCard], each in its tile with its icon. */
internal class TripTiles(private val brush: TripBrush, private val words: TripCardWords, private val text: TripBreaks) {
    /** The tiles in rows that end at [bottom]; gives where the drawing over them ends. The first one is filled. */
    fun paint(bottom: Float): Float {
        val rows = rows()
        val labels = rows.map { row -> row.map { labelOf(words.figures[it].second, wideOf(row) - TEXT_AT - PAD) } }
        // As high as the longest name asks, the same in every row.
        val names = labels.flatten().maxOfOrNull(::tallOf) ?: 0f
        val tall = maxOf(ICON, TripType.NUMBER.size * DIGITS + names) + PAD * 2
        var end = bottom
        for ((r, row) in rows.withIndex().reversed()) {
            val wide = wideOf(row)
            for ((column, i) in row.withIndex()) {
                val x = TripCard.MARGIN + column * (wide + TILE_GAP)
                tile(i, TripSpot(x, end - tall), TripSpot(x + wide, end), labels[r][column])
            }
            end -= tall + TILE_GAP
        }
        return if (rows.isEmpty()) bottom else end + TILE_GAP - TO_DRAWING
    }

    /** How high a name is under its number: its first line as far from it whatever its size, so that smaller letters do not climb into the figures. */
    private fun tallOf(label: TripLines): Float = TripType.TILE.size * TripCard.LINE * (1 + (label.lines.size - 1) * label.by)

    private fun wideOf(row: IntRange): Float = (TripCard.INSIDE - TILE_GAP * (row.count() - 1)) / row.count()

    /** Which of the numbers are in each row: three at most, and none alone in a row under others (four are two and two). */
    private fun rows(): List<IntRange> {
        val all = words.figures.size
        if (all == COLUMNS + 1) return listOf(0..1, 2..COLUMNS)
        return (0 until all step COLUMNS).map { it until minOf(it + COLUMNS, all) }
    }

    private fun tile(i: Int, from: TripSpot, to: TripSpot, label: TripLines) {
        val filled = i == 0
        brush.tile(from, to, filled)
        words.tags.getOrNull(i)?.let(TripKpi::of)?.let { brush.icon(it.icon, TripSpot(from.x + PAD, (from.y + to.y - ICON) / 2), ICON, filled) }
        val x = from.x + TEXT_AT
        val y = (from.y + to.y - TripType.NUMBER.size * DIGITS - tallOf(label)) / 2 + TripType.NUMBER.size * TripCard.RISE
        number(words.figures[i].first, TripSpot(x, y), to.x - PAD - x, filled)
        val type = if (filled) TripType.TILE_ON else TripType.TILE
        for ((n, line) in label.lines.withIndex()) {
            brush.text(line, x, y + TripType.TILE.size * TripCard.LINE * (1 + n * label.by), type, label.by)
        }
    }

    /** The figures large and the units small. A number is never cut: one wider than [wide] (a time of 10 h or more, in the longest words) has smaller letters. */
    private fun number(value: String, at: TripSpot, wide: Float, filled: Boolean) {
        val parts = tripNumberParts(value).map { part ->
            val figure = part.first().isDigit() || part == NOT_THERE
            val type = if (figure) TripType.NUMBER else TripType.UNIT
            part to if (!filled) type else if (figure) TripType.NUMBER_ON else TripType.UNIT_ON
        }
        val whole = parts.sumOf { (part, type) -> brush.width(part, type).toDouble() }.toFloat()
        val by = if (whole > wide) wide / whole else 1f
        var x = at.x
        for ((part, type) in parts) {
            brush.text(part, x, at.y, type, by)
            x += brush.width(part, type) * by
        }
    }

    /** The name of a number in two lines of [wide] at most; one that does not fit so has smaller letters, and only then ends in "…". */
    private fun labelOf(name: String, wide: Float): TripLines {
        val fits = LABEL_SIZES.asSequence().map { TripLines(text.lines(brush, name, TripType.TILE, wide / it), it) }
        return fits.firstOrNull { fit -> fit.lines.none { it.endsWith("…") } } ?: fits.last()
    }

    private companion object {
        const val COLUMNS = 3

        /** What is around the contents of a tile, the square of its icon, and from its left edge to its letters; and from the tiles to the drawing over them. */
        const val TILE_GAP = 16f
        const val PAD = 14f
        const val ICON = 68f
        const val TEXT_AT = PAD * 2 + ICON
        const val TO_DRAWING = 30f
        const val DIGITS = 1.05f
        const val NOT_THERE = "–"
        val LABEL_SIZES = listOf(1f, 0.85f, 0.72f)
    }
}

/** [value] cut where figures begin and end; what is between two figures of one number, also the ":" of an hour, stays in it. */
internal fun tripNumberParts(value: String): List<String> = NUMBER_PARTS.findAll(value).map { it.value }.toList()

private val NUMBER_PARTS = Regex("""\d(?:[\d.,:\u00A0\u202F']*\d)?|\D+""")
