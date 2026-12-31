package com.reau.app.ui

import com.reau.app.trips.TripChoices
import com.reau.app.trips.TripHeights
import com.reau.app.trips.TripKind
import com.reau.app.trips.TripReel
import com.reau.app.trips.TripShape
import com.reau.app.trips.TripView
import com.reau.app.trips.route
import com.reau.app.trips.sentOf
import java.io.File
import java.util.Locale
import kotlin.math.pow
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** What the rider picks for what is shared, and what follows from it: which numbers, in which colours, and the drawing in three dimensions of a picture. */
class TripShareRulesTest {
    @get:Rule val tmp = TemporaryFolder()

    private val six = listOf(TripKpi.DISTANCE, TripKpi.TOTAL_TIME, TripKpi.MOVING, TripKpi.AVERAGE_MOVING, TripKpi.TOP, TripKpi.CLIMB)

    @Test
    fun `picture and video have six numbers until others are picked, in this order`() {
        assertEquals(six, TripKpi.DEFAULT)
        for (video in listOf(true, false)) assertEquals(six, TripKpi.chosen(emptyList(), video))
    }

    @Test
    fun `the eight of the page go in both, and those of a moment in the video alone`() {
        val page = listOf("trip_distance", "trip_total_time", "trip_moving", "trip_standing", "trip_average_moving", "trip_average", "trip_top", "trip_climb")
        assertEquals(page, TripKpi.all(video = false).map { it.tag })
        assertEquals(page + listOf("trip_speed_now", "trip_clock", "trip_altitude_now"), TripKpi.all(video = true).map { it.tag })
        assertEquals("the lost time is not offered", null, TripKpi.of("trip_lost"))
        val moment = listOf("trip_speed_now", "trip_clock")
        assertEquals(listOf(TripKpi.SPEED_NOW, TripKpi.CLOCK), TripKpi.chosen(moment, video = true))
        assertEquals("kept for a picture, they are not taken", six, TripKpi.chosen(moment, video = false))
        assertEquals(listOf(TripKpi.TOP), TripKpi.chosen(moment + "trip_top", video = false))
    }

    @Test
    fun `whatever was kept comes back to something that may be shown`() {
        for (video in listOf(true, false)) {
            for (bad in listOf(listOf(""), listOf("x", "y"), listOf("trip_lost"), listOf("DISTANCE", " trip_top"))) assertEquals("$bad", six, TripKpi.chosen(bad, video))
            assertEquals("each once", listOf(TripKpi.TOP, TripKpi.DISTANCE), TripKpi.chosen(listOf("trip_top", "what", "trip_distance", "trip_top", ""), video))
            val all = TripKpi.entries.map { it.tag }.reversed()
            assertEquals("six at most, the first ones", TripKpi.chosen(all, video).map { it.tag }, all.filter { video || !TripKpi.of(it)!!.moment }.take(6))
            assertEquals(1, TripKpi.chosen(listOf("trip_average"), video).size)
        }
    }

    @Test
    fun `the arrows move a number one place, and nothing past the ends`() {
        val list = listOf("a", "b", "c")
        assertEquals(listOf("b", "a", "c"), moved(list, 1, -1))
        assertEquals(listOf("a", "c", "b"), moved(list, 1, 1))
        assertEquals(list, moved(list, 0, -1))
        assertEquals(list, moved(list, 2, 1))
        assertEquals(list, moved(list, -1, 1))
    }

    @Test
    fun `the numbers of the picture and of the video are kept apart, and the colours are dark until light is picked`() {
        fun choices() = TripChoices(tmp.root)
        assertFalse(choices().light)
        assertEquals(emptyList<String>(), choices().pictureNumbers)
        assertEquals(emptyList<String>(), choices().videoNumbers)
        choices().light = true
        choices().pictureNumbers = listOf("trip_top", "trip_distance")
        assertTrue(choices().light)
        assertEquals(listOf("trip_top", "trip_distance"), choices().pictureNumbers)
        assertEquals("the video's are its own", emptyList<String>(), choices().videoNumbers)
        choices().videoNumbers = listOf("trip_clock")
        assertEquals(listOf("trip_top", "trip_distance"), choices().pictureNumbers)
        assertEquals(listOf("trip_clock"), choices().videoNumbers)
        choices().light = false
        choices().pictureNumbers = emptyList()
        choices().videoNumbers = emptyList()
        assertEquals("nothing is left of them", emptyList<String>(), tmp.root.list()!!.toList())
        File(tmp.root, "video.numbers").writeBytes(byteArrayOf(-1, 0, 10, -2))
        assertEquals(six, TripKpi.chosen(choices().videoNumbers, video = true))
        File(tmp.root, "picture.numbers").mkdirs()
        assertEquals("a folder in its place is nothing", emptyList<String>(), choices().pictureNumbers)
        choices().pictureNumbers = listOf("trip_top")
        assertFalse("the drawing picked here is not the page's", choices().solid)
    }

    private fun light(argb: Int): Double {
        fun part(shift: Int): Double {
            val c = ((argb shr shift) and 0xFF) / 255.0
            return if (c <= 0.03928) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * part(16) + 0.7152 * part(8) + 0.0722 * part(0)
    }

    private fun contrast(a: Int, b: Int): Double = (maxOf(light(a), light(b)) + 0.05) / (minOf(light(a), light(b)) + 0.05)

    @Test
    fun `every letter on what is shared reads at 4,5 to 1 on where it stands, dark and light`() {
        for (paper in TripPaper.entries) for (type in TripType.entries) {
            val grounds = when (type.role) {
                TripRole.ON_GOLD -> listOf(TripPaper.GOLD)
                else -> listOf(paper.grounds.ground, paper.grounds.panel)
            }
            for (ground in grounds) assertTrue("$paper $type: ${contrast(paper.colorOf(type), ground)}", contrast(paper.colorOf(type), ground) >= 4.5)
        }
        assertTrue("the icon on its square", contrast(TripPaper.ON_GOLD, TripPaper.GOLD) >= 4.5 && contrast(TripPaper.ON_GOLD, TripPaper.GOLD_SHADE) >= 4.5)
    }

    @Test
    fun `the lines and the marks are seen on their ground, and the faint ones are solid and fainter`() {
        for (paper in TripPaper.entries) {
            assertTrue("$paper the scale and the stem", contrast(paper.letters.ink, paper.grounds.panel) >= 3)
            assertTrue("$paper the way not seen", contrast(paper.way.gap, paper.grounds.panel) >= 3)
            val way = if (paper.way.casing == 0) TripPaper.GOLD else paper.way.casing
            assertTrue("$paper the way or what is around it", contrast(way, paper.grounds.panel) >= 3)
            val faint = listOf(paper.ahead.way, paper.ahead.gap, paper.way.shade, paper.ahead.casing).filter { it != 0 }
            for (color in faint) {
                assertEquals("$paper: solid", 0xFF, color ushr 24)
                assertTrue("$paper: fainter than the way", contrast(color, paper.grounds.panel) < contrast(way, paper.grounds.panel))
                assertNotEquals("$paper: and seen", paper.grounds.panel, color)
            }
            assertTrue("$paper the curtain lets be seen, the one ahead more", (paper.ahead.curtain ushr 24) < (paper.way.curtain ushr 24) && (paper.way.curtain ushr 24) < 0x80)
            for (dot in listOf(0xFFD64A4A.toInt(), 0xFF3E8C45.toInt())) assertTrue("$paper", contrast(dot, paper.grounds.panel) >= 3)
        }
        assertEquals(TripPaper.DARK, TripPaper.of(light = false))
        assertEquals(TripPaper.LIGHT, TripPaper.of(light = true))
        assertEquals("the dark one is dark", true, light(TripPaper.DARK.grounds.ground) < 0.05 && light(TripPaper.LIGHT.grounds.ground) > 0.7)
    }

    @Test
    fun `the video is in the colours that were picked`() {
        val film = File("src/main/java/com/reau/app/ui/TripFilm.kt").readText()
        assertEquals(2, Regex("""val paper = TripPaper\.of\(wish\.light\)""").findAll(film).count())
        assertEquals(2, Regex("""canvas\.drawColor\(paper\.grounds\.ground\)""").findAll(film).count())
        assertTrue("TripPainter.picture(context, card, TripPaper.of(light))" in File("src/main/java/com/reau/app/ui/TripShareScreen.kt").readText())
    }

    private class Sheet : TripBrush {
        val lines = ArrayList<Pair<TripStroke, List<TripSpot>>>()
        val labels = ArrayList<String>()
        var fills = 0
        var marks = 0
        var bikes = 0

        override fun width(text: String, type: TripType) = text.length * type.size * 0.5f

        override fun text(text: String, x: Float, y: Float, type: TripType, by: Float) {
            if (type == TripType.LABEL) labels += text
        }

        override fun panel(from: TripSpot, to: TripSpot) = Unit

        override fun tile(from: TripSpot, to: TripSpot, filled: Boolean) = Unit

        override fun icon(icon: Int, from: TripSpot, side: Float, filled: Boolean) = Unit

        override fun line(through: List<TripSpot>, stroke: TripStroke) {
            lines += stroke to through
        }

        override fun mark(at: TripSpot, start: Boolean) {
            marks++
        }

        override fun bothMark(at: TripSpot) = Unit

        override fun fill(corners: List<TripSpot>, ahead: Boolean) {
            assertFalse("a picture has nothing ahead", ahead)
            fills++
        }

        override fun bike(at: TripSpot, known: Boolean) {
            bikes++
        }
    }

    private val hill = route(0 to 0, 0 to 6_000, 6_000 to 6_000, 6_000 to 0, height = { 100 + 300.0 * sin(it / 200.0) })

    private fun picture(meters: Int, view: TripView): Pair<Sheet, TripFilmSolid> {
        val sent = sentOf(hill, meters)!!
        val shape = TripShape.ofParts(sent.seen.parts)!!
        val solid = tripFilmSolid(sent, shape, TripHeights.ofParts(sent.seen.parts)!!, TripFilmWish(true, view, moving = false)) { "taller $it" }!!
        val words = TripCardWords("Serra", "today", emptyList(), TripCardWords.Marks("Start", "End", "No GPS", "North"), "Hidden".takeIf { meters > 0 })
        return Sheet().also { TripCard(shape, words, TripNumbers(false, Locale.ROOT), Locale.ROOT, TripCardLook(solid)).paint(it) } to solid
    }

    @Test
    fun `a picture in three dimensions has the whole way raised, no bike, and is seen from where the page was left`() {
        val left = TripView(yaw = 70f, pitch = 25f)
        val (sheet, solid) = picture(0, left)
        assertTrue(sheet.fills > 4)
        assertEquals(0, sheet.bikes)
        assertTrue(sheet.lines.none { it.first == TripStroke.AHEAD || it.first == TripStroke.STEM })
        assertEquals("the start and the end, on the way and in the legend", 4, sheet.marks)
        assertEquals(left, solid.view)
        assertTrue("North" in sheet.labels)
        val (hidden, _) = picture(1_000, TripView())
        assertEquals("hidden, no mark", 0, hidden.marks)
        assertTrue(hidden.fills > 0 && "Start" !in hidden.labels)
    }

    @Test
    fun `the speed of the ride is the leg's, 0 while it stands and none with no GPS`() {
        val points = hill.mapIndexed { i, point -> point.copy(speedCms = 1_000 + i % 300) }
        val halting = points.mapIndexed { i, point -> point.copy(tMs = point.tMs + if (i > 400) 600_000 else 0, kind = if (i == 400) TripKind.STOP else point.kind) }
        val sent = sentOf(halting)!!
        val reel = TripReel.of(sent.seen, TripShape.ofParts(sent.seen.parts)!!)!!
        val speeds = (0 until TripReel.FRAMES).map { reel.at(it).speedCms }
        assertTrue(0 in speeds)
        assertNotNull(speeds.last())
        assertTrue(speeds.filterNotNull().toSet().size > 10)
        assertTrue(speeds.filterNotNull().all { it <= 1_299 })
    }
}
