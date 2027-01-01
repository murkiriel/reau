package com.reau.app.ui

import androidx.compose.runtime.mutableStateOf
import com.reau.app.trips.TripChoices
import com.reau.app.trips.TripHeights
import com.reau.app.trips.TripKind
import com.reau.app.trips.TripReel
import com.reau.app.trips.TripShape
import com.reau.app.trips.TripView
import com.reau.app.trips.route
import com.reau.app.trips.sentOf
import java.io.File
import java.util.Collections
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.pow
import kotlin.math.sin
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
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

    @Test
    fun `a tap on what is already so changes nothing`() {
        val drawn = mutableStateOf(false)
        val choice = TripChoiceOfPage(TripChoices(tmp.root), drawn)
        assertFalse("dark is what it is", choice.inLight(false))
        assertTrue(choice.inLight(true))
        assertFalse(choice.inLight(true))
        assertFalse("flat is what is shown", choice.threeD(false, rises = true))
        assertTrue(choice.threeD(true, rises = true))
        assertFalse(choice.threeD(true, rises = true))
        assertFalse("without altitudes the page shows it flat", choice.threeD(false, rises = false))
        assertTrue("and what was chosen is left as it was", drawn.value)
        for (kind in listOf(TripFile.PICTURE, TripFile.VIDEO)) {
            assertFalse("back to the default, being at it", choice.pick(kind, TripKpi.DEFAULT))
            assertTrue(choice.pick(kind, moved(TripKpi.DEFAULT, 0, 1)))
            assertFalse(choice.pick(kind, choice.numbers(kind)))
            assertTrue(choice.pick(kind, TripKpi.DEFAULT))
        }
    }

    @Test
    fun `previews are drawn one at a time, and one that nobody waits for is not drawn, or stops between steps`() = runBlocking<Unit> {
        // Every wait has an end: what is broken here fails the test in seconds, and never hangs it.
        withTimeout(WAIT_MS) {
            val order = Collections.synchronizedList(ArrayList<String>())
            val inside = CountDownLatch(1)
            val goOn = CountDownLatch(1)
            val first = launch(Dispatchers.IO) {
                drawnAlone { alive ->
                    order += "first"
                    inside.countDown()
                    goOn.await(WAIT_S, TimeUnit.SECONDS)
                    alive()
                    order += "first, next step"
                }
            }
            assertTrue(inside.await(WAIT_S, TimeUnit.SECONDS))
            // Started here and now: each comes back only once it waits for its turn, or has had it, with no time to guess.
            val second = launch(Dispatchers.IO, CoroutineStart.UNDISPATCHED) { drawnAlone { order += "second" } }
            val third = launch(Dispatchers.IO, CoroutineStart.UNDISPATCHED) { drawnAlone { order += "third" } }
            // Whatever fails here, the first one is let go: a failure is said, and the test does not hang.
            try {
                assertEquals("the others wait for it", listOf("first"), order.toList())
                second.cancel()
                first.cancel()
            } finally {
                goOn.countDown()
            }
            joinAll(first, second, third)
            assertEquals(listOf("first", "third"), order.toList())
        }
    }

    @Test
    fun `the way ahead is seen in the light colours, and is not taken for the way behind`() {
        val paper = TripPaper.LIGHT
        assertTrue("${contrast(paper.ahead.way, paper.grounds.panel)}", contrast(paper.ahead.way, paper.grounds.panel) >= 2)
        assertTrue(contrast(paper.ahead.gap, paper.grounds.panel) >= 2)
        assertTrue("behind has a dark outline", contrast(paper.way.casing, paper.ahead.way) >= 3)
        assertEquals("and ahead none", 0, paper.ahead.casing)
        assertEquals("the dark colours have none at all", 0, TripPaper.DARK.way.casing)
        assertTrue("override val outlined = paper.way.casing != 0" in source("TripPainter.kt"))
        assertTrue("override val outlinedAhead = paper.ahead.casing != 0" in source("TripPainter.kt"))
    }

    @Test
    fun `the page gives up what was made only when something changed, and keeps what is open when it is laid out again`() {
        val screen = source("TripShareScreen.kt")
        assertTrue("fun changed(did: Boolean) {\n        if (did) video.giveUp()\n    }" in screen)
        assertTrue("onBack, { changed(it != hiding); hiding = it }," in screen)
        assertTrue("onSolid = { changed(choice.threeD(it, seen?.rises == true)) }, onLight = { changed(choice.inLight(it)) }," in screen)
        assertTrue("onNumbers = { changed(choice.pick(kind, it)) }," in screen)
        assertTrue("which takes the notice of a smaller video with it", "fun giveUp() = out.cancel().also { smaller = null }" in screen)
        assertEquals("both previews one at a time", 2, Regex("""rememberDrawn\(""").findAll(screen).count())
        assertTrue("film.still(TripFilmWish(solid, view, wanted.moving, light = light), alive)" in screen)
        assertEquals("between the steps of the picture", 2, screen.substringAfter("TripFile.PICTURE -> {").substringBefore("TripFile.VIDEO ->").split("alive()\n").size - 1)
        val page = source("TripSharePage.kt") + source("TripShareOut.kt")
        assertEquals("what is open is kept by the page", 2, page.substringAfter("internal fun TripSharePage(").substringBefore("AppTheme {").split("rememberSaveable {").size - 1)
        assertEquals(2, Regex("""rememberSaveable""").findAll(page.substringAfter("internal fun TripSharePage(")).count())
        val sheet = source("TripNumbersSheet.kt")
        assertTrue("a row is its number's", "key(kpi) { ChosenNumber(" in sheet && "key(kpi) {\n                    NumberRow(kpi)" in sheet)
        assertTrue("an arrow at an end stays, off", "\"\${kpi.tag}_up\", i > 0)" in sheet && "\"\${kpi.tag}_down\", i < chosen.lastIndex)" in sheet)
        assertTrue("the frame of a light preview", "if (ui.look.light) sized.border(1.dp, " in source("TripShareShown.kt"))
    }

    private fun source(name: String) = File("src/main/java/com/reau/app/ui/$name").readText()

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
                TripRole.BRAND, TripRole.ACCENT, TripRole.NOTE -> listOf(paper.grounds.foot.takeIf { it != 0 } ?: paper.grounds.ground)
                else -> listOf(paper.grounds.ground, paper.grounds.panel)
            }
            for (ground in grounds) assertTrue("$paper $type: ${contrast(paper.colorOf(type), ground)}", contrast(paper.colorOf(type), ground) >= 4.5)
        }
        assertEquals("the same name in both", 1, TripPaper.entries.map { it.colorOf(TripType.BRAND) to it.colorOf(TripType.BRAND_END) }.toSet().size)
        assertEquals("the day is written in the small letters' grey, no dark mustard", TripPaper.LIGHT.letters.soft, TripPaper.LIGHT.letters.day)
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

    private companion object {
        const val WAIT_S = 5L
        const val WAIT_MS = 15_000L
    }
}
