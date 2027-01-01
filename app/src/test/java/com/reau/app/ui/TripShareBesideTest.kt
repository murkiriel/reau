package com.reau.app.ui

import com.reau.app.data.LogFiles
import com.reau.app.trips.TripEntry
import com.reau.app.trips.TripHeights
import com.reau.app.trips.TripHiding
import com.reau.app.trips.TripKind
import com.reau.app.trips.TripLog
import com.reau.app.trips.TripPoint
import com.reau.app.trips.TripReading
import com.reau.app.trips.TripSent
import com.reau.app.trips.TripShape
import com.reau.app.trips.TripSign
import com.reau.app.trips.TripTotals
import com.reau.app.trips.TripTrouble
import com.reau.app.trips.TripView
import java.io.File
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The flags and the points of attention on the picture and the video: their two switches, what they let go, what of it is hidden, and the drawing. */
class TripShareBesideTest {
    private val main = File("src/main/java/com/reau/app")
    private fun source(name: String) = File(main, name).readText()

    /** Twenty minutes going north, about 12 km, climbing; a point a second. */
    private val points = (0..1_200).map { TripPoint(TripKind.MOVE, it * 1_000, 100_000_000 + it * 900, 200_000_000, 1_000, 200 + it) }

    private fun sent(meters: Int = 0): TripSent {
        val reading = TripReading(1_000_000, 0, keepPoints = true).also { of -> points.forEach(of::add) }
        return TripSent.of(TripEntry(1_000_000, 0, 0, reading.sum.totals), reading, TripHiding(TripHiding.endsOf(points), meters))!!
    }

    private val middle = points[600]
    private val all = TripBeside(listOf(points[300]), listOf(middle))

    @Test
    fun `a kind goes only with its switch on, and has no switch with nothing of it to be seen`() {
        val both = TripToShare(all, places = true, signs = true)
        assertEquals(listOf(true, true), listOf(both.places, both.signs))
        assertEquals(all.places, both.beside.places)
        assertEquals(all.signs, both.beside.signs)
        val off = TripToShare(all, places = false, signs = false)
        assertEquals("the switches are still there", listOf(false, false), listOf(off.places, off.signs))
        assertTrue(off.beside.places.isEmpty() && off.beside.signs.isEmpty())
        val none = TripToShare(TripBeside(), places = true, signs = true)
        assertNull(none.places)
        assertNull(none.signs)
    }

    @Test
    fun `in the release build there is no switch of the points of attention nor any on the drawing, whatever was chosen before`() {
        val log = TripLog(signs = listOf(TripSign(TripTrouble.PHONE_HOT, 1, 0, LogFiles.Spot(File("r.log"), 0), points[300])))
        val release = TripToShare(TripBeside(sent().shown(shownSigns(log, false)), emptyList()), places = true, signs = true)
        assertNull(release.signs)
        assertTrue(release.beside.signs.isEmpty())
        assertEquals(1, TripToShare(TripBeside(sent().shown(shownSigns(log, true)), emptyList()), places = true, signs = true).beside.signs.size)
        // And that one rule is the only way in: the page of sharing reads no log of its own.
        assertTrue("TripShareScreen(trip, numbers, store, viewer.view, shownSigns(log, logShown && !trip.received), placesShown)" in source("ui/TripScreen.kt"))
        assertTrue("signs: List<TripPoint> = emptyList(),\n" in source("ui/TripShareScreen.kt"))
        assertTrue("seen?.sent?.shown(signs)" in source("ui/TripShareScreen.kt"))
    }

    @Test
    fun `what is in a hidden area goes no more to the picture than to the file`() {
        val hidden = sent(1_000)
        assertEquals(listOf(middle), hidden.shown(listOf(points[0], middle, points.last())))
        assertEquals("with nothing to hide, all", 3, sent().shown(listOf(points[0], middle, points.last())).size)
        assertTrue("one off the way within a hidden area", hidden.shown(listOf(TripPoint(TripKind.MOVE, 600_000, points[0].latE7, points[0].lonE7))).isEmpty())
        assertTrue("one of a moment that is not seen", hidden.shown(listOf(TripPoint(TripKind.MOVE, 0, middle.latE7, middle.lonE7))).isEmpty())
    }

    /** What the card asked for: its lines by kind, and what it wrote as labels. */
    private class Paper : TripBrush {
        val lines = ArrayList<Pair<TripStroke, List<TripSpot>>>()
        val labels = ArrayList<String>()
        var panel = TripSpot(0f, 0f) to TripSpot(0f, 0f)

        override fun width(text: String, type: TripType) = text.length * type.size * 0.5f
        override fun text(text: String, x: Float, y: Float, type: TripType, by: Float) {
            if (type == TripType.LABEL) labels += text
        }
        override fun panel(from: TripSpot, to: TripSpot) {
            panel = from to to
        }
        override fun tile(from: TripSpot, to: TripSpot, filled: Boolean) = Unit
        override fun icon(icon: Int, from: TripSpot, side: Float, filled: Boolean) = Unit
        override fun line(through: List<TripSpot>, stroke: TripStroke) {
            lines += stroke to through
        }
        override fun mark(at: TripSpot, start: Boolean) = Unit
        override fun bothMark(at: TripSpot) = Unit
        override fun fill(corners: List<TripSpot>, ahead: Boolean) = Unit
        override fun bike(at: TripSpot, known: Boolean) = Unit

        fun of(stroke: TripStroke) = lines.filter { it.first == stroke }.map { it.second }
    }

    private val words = TripCardWords("Serra", "today", emptyList(), TripCardWords.Marks("Start", "End", "No GPS", "North", "Marked", "Attention"), null)

    private fun card(beside: TripBeside, solid: Boolean = false): Paper {
        val sent = sent()
        val shape = TripShape.ofParts(sent.seen.parts)!!
        val standing = if (solid) tripFilmSolid(sent, shape, TripHeights.ofParts(sent.seen.parts)!!, TripFilmWish(true, TripView(), moving = false, beside = beside)) { "x$it" }!! else null
        return Paper().also { TripCard(shape, words, TripNumbers(false, Locale.ROOT), Locale.ROOT, TripCardLook(standing, beside = beside)).paint(it) }
    }

    /** A flag 20 km to the east of the way, which is 12 km long. */
    private val aside = TripPoint(TripKind.MOVE, 600_000, middle.latE7, 201_800_000)

    /** And one 20 km to the north of where it ends. */
    private val beyond = TripPoint(TripKind.MOVE, 1_200_000, points.last().latE7 + 1_800_000, 200_000_000)

    @Test
    fun `the drawing has a flag at each place and a triangle at each point, named under it, and nothing of them with the switches off`() {
        for (solid in listOf(false, true)) {
            val with = card(TripBeside(listOf(points[300]), listOf(middle, points[900])), solid)
            assertEquals("two on the drawing and one in the legend", 3, with.of(TripStroke.CLOTH).size)
            assertEquals(2, with.of(TripStroke.SIGN).size)
            assertTrue("Marked" in with.labels && "Attention" in with.labels)
            val without = card(TripBeside(), solid)
            assertTrue(without.of(TripStroke.CLOTH).isEmpty() && without.of(TripStroke.SIGN).isEmpty())
            assertTrue("Marked" !in without.labels && "Attention" !in without.labels)
        }
    }

    @Test
    fun `a flag off the way is within the drawing, flat or in three dimensions`() {
        for (solid in listOf(false, true)) for (flag in listOf(aside, beyond)) {
            val paper = card(TripBeside(places = listOf(flag)), solid)
            val foot = paper.of(TripStroke.CLOTH).first().first()
            val (from, to) = paper.panel
            assertTrue("$solid ${flag.latE7} $foot in $from $to", foot.x > from.x && foot.x + CARD_FLAG_WIDE < to.x && foot.y >= from.y && foot.y + CARD_FLAG_HIGH < to.y)
        }
    }

    @Test
    fun `the switches are on the page for the picture and the video, give up what was made, and the choice is kept`() {
        val page = source("ui/TripSharePage.kt")
        assertTrue("ui.look.places?.let { on -> add { SwitchRow(stringResource(R.string.trip_share_places), on, actions.onPlaces," in page)
        assertTrue("ui.look.signs?.let { on -> add { SwitchRow(stringResource(R.string.trip_share_signs), on, actions.onSigns," in page)
        val screen = source("ui/TripShareScreen.kt")
        assertTrue("onPlaces = { changed(choice.showPlaces(it)) }, onSigns = { changed(choice.showSigns(it)) }," in screen)
        assertTrue("TripToShare(TripBeside(seen?.sent?.shown(signs).orEmpty(), seen?.places.orEmpty()), choice.places, choice.signs)" in screen)
        assertTrue("val marks = if (placesShown) store.marksOf(trip.id) else emptyList()" in screen)
        assertTrue("TripSent.of(trip, it, plan.hiding, marks, store.pins.of(trip.id))" in screen)
        assertTrue("nearPins(of.seen.parts.flatten(), of.pins)" in screen)
        assertTrue("TripCardLook(standing, beside = wanted.beside)" in screen && "moving = false, beside = wanted.beside)" in screen)
        assertTrue("TripCardLook(solid, ride, kept, story.beside))" in source("ui/TripFilm.kt") && "moving, beside = story.beside)" in source("ui/TripFilm.kt").replace("wish.moving", "moving"))
    }
}
