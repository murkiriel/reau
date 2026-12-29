package com.reau.app.ui

import com.reau.app.trips.TripGeo
import com.reau.app.trips.TripKind
import com.reau.app.trips.TripPoint
import com.reau.app.trips.TripShape
import java.io.File
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The picture of a trip that goes to other people: what is painted and where, with letters that are all of one width. How it looks is for a phone to show. */
class TripCardTest {
    private class Written(val text: String, val x: Float, val y: Float, val wide: Float, val type: TripType) {
        val top get() = y - type.size * 0.75f
        val bottom get() = y + type.size * 0.25f
        val end get() = x + wide

        fun covers(other: Written) = x < other.end && other.x < end && top < other.bottom && other.top < bottom
    }

    /** What the card asked for, in its order. */
    private class Paper(private val letter: Float = 0.52f) : TripBrush {
        val texts = ArrayList<Written>()
        val lines = ArrayList<Pair<TripStroke, List<TripSpot>>>()
        val marks = ArrayList<Pair<TripSpot, Boolean>>()
        val panels = ArrayList<Pair<TripSpot, TripSpot>>()

        override fun width(text: String, type: TripType) = text.length * type.size * letter

        override fun text(text: String, x: Float, y: Float, type: TripType) {
            texts += Written(text, x, y, width(text, type), type)
        }

        /** The numbers written smaller, with how much. */
        val small = HashMap<String, Float>()

        override fun smaller(text: String, x: Float, y: Float, type: TripType, by: Float) {
            small[text] = by
            texts += Written(text, x, y, width(text, type) * by, type)
        }

        override fun panel(from: TripSpot, to: TripSpot) {
            assertTrue("the ground goes under the path", lines.isEmpty() && marks.isEmpty())
            panels += from to to
        }

        override fun line(through: List<TripSpot>, stroke: TripStroke) {
            lines += stroke to through
        }

        override fun bothMark(at: TripSpot) = Unit

        override fun mark(at: TripSpot, start: Boolean) {
            marks += at to start
        }

        override fun fill(corners: List<TripSpot>, ahead: Boolean) = Unit

        override fun bike(at: TripSpot, known: Boolean) = Unit

        fun said(type: TripType) = texts.filter { it.type == type }.map { it.text }
    }

    private val marks = TripCardWords.Marks("Início", "Fim", "Sem sinal de GPS", "Norte")
    private val figures = listOf("41,7 km" to "Distância", "1 h 5 min" to "Tempo total", "52 min" to "Em movimento", "48 km/h" to "Média em movimento", "97 km/h" to "Velocidade máxima", "320 m" to "Subida (aproximada)")
    private val brazil = Locale.forLanguageTag("pt-BR")

    /** From one to the next of [places], in metres to the east and to the north, ten seconds each; one [lost] was reached with no GPS. */
    private fun shape(vararg places: Pair<Int, Int>, lost: Set<Int> = emptySet()) = TripShape.of(places.mapIndexed { i, (east, north) ->
        TripPoint(if (i in lost) TripKind.JUMP else TripKind.MOVE, i * 9_000, 100_000_000 + (north / TripGeo.DEGREE_M * 1e7).toInt(), 200_000_000 + (east / 0.985 / TripGeo.DEGREE_M * 1e7).toInt())
    })!!

    private fun paint(shape: TripShape, name: String = "Serra", day: String = "28 de dezembro de 2026 · 08:12 – 09:05", count: Int = 6, hidden: String? = null, miles: Boolean = false, letter: Float = 0.52f) =
        Paper(letter).also { TripCard(shape, TripCardWords(name, day, figures.take(count), marks, hidden), TripNumbers(miles, brazil), brazil).paint(it) }

    private val shapes = mapOf(
        "a square" to shape(0 to 0, 9_000 to 0, 9_000 to 9_000),
        "to the east" to shape(0 to 0, 400_000 to 900),
        "to the north" to shape(0 to 0, 0 to 90_000),
        "around the block" to shape(0 to 0, 60 to 0, 60 to 60, 0 to 60),
        "with a tunnel" to shape(0 to 0, 5_000 to 0, 5_000 to 3_000, 9_000 to 3_000, lost = setOf(2)),
    )
    private val names = listOf("Serra", "Uma volta bem comprida pela serra e de novo pela beira do mar", "W".repeat(60), "\uD83C\uDFCD\uFE0F".repeat(20), "28 de dezembro de 2026")

    @Test
    fun `a time of 10 hours or more is whole in the 10 languages, in smaller letters only when its column is too narrow`() {
        val column = (TripCard.WIDE - 2 * 72) / 3 - 10
        var smaller = 0
        for (folder in listOf("values", "values-de", "values-es", "values-fr", "values-hi", "values-in", "values-it", "values-ko", "values-pt", "values-th")) {
            val strings = File("src/main/res/$folder/strings.xml").readText()
            val format = checkNotNull(Regex("""<string name="trip_time_h_min">(.*?)</string>""").find(strings)) { folder }.groupValues[1]
            for ((hours, minutes) in listOf(1 to 5, 10 to 59, 999 to 59)) {
                val time = format.replace("%1\$d", "$hours").replace("%2\$d", "$minutes")
                val words = TripCardWords("Serra", "28 de dezembro", listOf(time to "Tempo total"), marks, null)
                // Narrower letters than in the other tests: about those of the font of the app.
                val paper = Paper(0.44f).also { TripCard(shapes.getValue("a square"), words, TripNumbers(false, brazil), brazil).paint(it) }
                val written = paper.texts.single { it.type == TripType.NUMBER }
                assertEquals(folder, time, written.text)
                assertTrue("$folder $time is ${written.wide}", written.wide <= column + 0.01f)
                val fits = paper.width(time, TripType.NUMBER) <= column
                assertEquals("$folder $time: smaller only when it does not fit", !fits, time in paper.small)
                if (hours < 10) assertTrue("$folder $time: under 10 hours nothing changes", fits)
                if (!fits) smaller++
            }
        }
        assertTrue("some did not fit", smaller > 0)
    }

    @Test
    fun `nothing is written over anything else nor out of the picture, whatever there is to write`() {
        for ((what, shape) in shapes) for (name in names) for (count in 1..6) for (hidden in listOf(null, "O início e o fim estão escondidos")) for (letter in listOf(0.4f, 0.52f, 0.75f)) {
            val card = paint(shape, name, count = count, hidden = hidden, miles = count % 2 == 0, letter = letter)
            val which = "$what, $name, $count, $hidden, $letter"
            val (from, to) = card.panels.single()
            for ((i, text) in card.texts.withIndex()) {
                assertTrue("$which: ${text.text}", text.x >= 71.9f && text.end <= TripCard.WIDE - 71.9f && text.top > 0 && text.bottom < TripCard.HIGH)
                for (other in card.texts.drop(i + 1)) assertFalse("$which: ${text.text} and ${other.text}", text.covers(other))
                assertTrue("$which: the panel's edge goes through ${text.text}", text.bottom <= from.y || text.top >= to.y || text.top > from.y && text.bottom < to.y)
            }
            assertTrue("$which: there is room for the path", to.y - from.y > 420)
        }
    }

    @Test
    fun `the path is in its panel, over its legend, and as large as it can be`() {
        for ((what, shape) in shapes) for (name in names) for (hidden in listOf(null, "Escondidos")) {
            val card = paint(shape, name, hidden = hidden)
            val (from, to) = card.panels.single()
            val path = card.lines.take(shape.lines.size).flatMap { it.second }
            val legend = card.texts.filter { it.top > from.y && it.bottom < to.y }
            val under = legend.minOf { it.top }
            assertTrue("$what $name: the legend is as far from the panel's edge as the path is", legend.maxOf { it.bottom } <= to.y - 44)
            for (spot in path) assertTrue("$what $name", spot.x >= from.x + 40 && spot.x <= to.x - 40 && spot.y >= from.y + 40 && spot.y < under - 10)
            val wide = path.maxOf { it.x } - path.minOf { it.x }
            val high = path.maxOf { it.y } - path.minOf { it.y }
            if (what != "around the block") assertTrue("$what $name: $wide by $high", wide > to.x - from.x - 100 || high > under - from.y - 130)
        }
    }

    @Test
    fun `it says the name, the day, every number with its name, and REau`() {
        val card = paint(shapes.getValue("with a tunnel"))
        assertEquals(listOf("Serra"), card.said(TripType.NAME))
        assertEquals(listOf("28 de dezembro de 2026 · 08:12 – 09:05"), card.said(TripType.DAY))
        assertEquals(figures.map { it.first }.toSet(), card.said(TripType.NUMBER).toSet())
        for ((number, name) in figures) {
            val over = card.texts.single { it.text == number }
            val under = card.texts.filter { it.type == TripType.LABEL && it.x == over.x && it.y > over.y }.minBy { it.y }
            assertTrue("$number is over $name, not ${under.text}", name.startsWith(under.text.removeSuffix("…")))
        }
        assertEquals("REau", (card.said(TripType.BRAND) + card.said(TripType.BRAND_END)).joinToString(""))
        assertEquals(card.texts.single { it.type == TripType.BRAND }.end, card.texts.single { it.type == TripType.BRAND_END }.x, 0.01f)
        assertTrue(listOf("2 km", "↑ Norte", "Início", "Fim", "Sem sinal de GPS").all { it in card.said(TripType.LABEL) })
    }

    @Test
    fun `what does not fit goes on to a second line, between words, and ends in three points`() {
        val long = names[1]
        val two = paint(shapes.getValue("a square"), long, letter = 0.45f).said(TripType.NAME)
        assertEquals(2, two.size)
        assertTrue(two.toString(), long.startsWith("${two[0]} ") && two[1].isNotEmpty() && long.endsWith(two[1]))
        val cut = paint(shapes.getValue("a square"), long, letter = 0.75f).said(TripType.NAME)
        assertEquals(2, cut.size)
        assertTrue(cut.toString(), cut[1].endsWith("…") && long.startsWith(cut.joinToString(" ").removeSuffix("…")))
        val one = paint(shapes.getValue("a square"), "W".repeat(60)).said(TripType.NAME)
        assertEquals("one word is broken nowhere else", 1, one.size)
        assertTrue(one[0], Regex("W{20,59}…").matches(one[0]))
        val bikes = paint(shapes.getValue("a square"), names[3]).said(TripType.NAME).joinToString("")
        assertEquals("no letter is cut in two", 0, bikes.removeSuffix("…").replace("\uD83C\uDFCD\uFE0F", "").length)
    }

    @Test
    fun `the start and the end have their marks, and with the ends hidden there are none, and it says so`() {
        val shape = shapes.getValue("a square")
        val whole = paint(shape)
        val path = whole.lines.first().second
        assertEquals(listOf(path.first() to true, path.last() to false), whole.marks.take(2))
        assertEquals("and one of each in the legend", listOf(true, false), whole.marks.drop(2).map { it.second })
        val cut = paint(shape, hidden = "O início e o fim estão escondidos")
        assertEquals(emptyList<Any>(), cut.marks)
        assertTrue(cut.said(TripType.LABEL).containsAll(listOf("O início e o fim estão escondidos", "↑ Norte")))
        assertFalse("Início" in cut.said(TripType.LABEL) || "Fim" in cut.said(TripType.LABEL))
        assertEquals("the path is the same", whole.lines.first().second.size, cut.lines.first().second.size)
    }

    @Test
    fun `a way that the GPS did not see is in another line, under the rest, and named only when there is one`() {
        val card = paint(shapes.getValue("with a tunnel"))
        assertEquals(listOf(TripStroke.GAP, TripStroke.PATH, TripStroke.PATH), card.lines.take(3).map { it.first })
        assertEquals(2, card.lines.first().second.size)
        assertFalse("Sem sinal de GPS" in paint(shapes.getValue("a square")).said(TripType.LABEL))
    }

    @Test
    fun `the scale is as long as it says`() {
        for (miles in listOf(false, true)) for (name in listOf("a square", "to the north", "with a tunnel")) {
            val shape = shapes.getValue(name)
            val card = paint(shape, miles = miles)
            val path = card.lines.take(shape.lines.size).flatMap { it.second }
            val perMetre = (path.maxOf { it.x } - path.minOf { it.x } + path.maxOf { it.y } - path.minOf { it.y }) / (shape.wide + shape.high)
            val (from, to) = card.lines.first { it.first == TripStroke.SCALE }.second
            val said = card.said(TripType.LABEL).single { Regex("[\\d.]+ (km|mi|m|ft)").matches(it) }
            val metres = said.substringBefore(' ').replace(".", "").toInt() * mapOf("km" to 1_000.0, "mi" to 1_609.344, "m" to 1.0, "ft" to 0.3048).getValue(said.substringAfter(' '))
            assertEquals("$name $said", metres, (to.x - from.x) / perMetre, metres * 0.01)
            assertTrue(to.x - from.x > 60)
        }
    }

    @Test
    fun `who does not see it is told all that is written on it`() {
        val words = TripCardWords("Serra", "28 de dezembro de 2026", figures.take(2), marks, "Escondidos")
        assertEquals("Serra, 28 de dezembro de 2026, Distância 41,7 km, Tempo total 1 h 5 min, Escondidos", words.said)
        assertEquals("Serra, hoje", TripCardWords("Serra", "hoje", emptyList(), marks, null).said)
        assertTrue("and no text of its own says it", words.toString().startsWith("com.reau.app.ui.TripCardWords@"))
    }
}
