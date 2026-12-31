package com.reau.app.ui

import com.reau.app.trips.TripHeights
import com.reau.app.trips.TripKind
import com.reau.app.trips.TripPlace
import com.reau.app.trips.TripPoint
import com.reau.app.trips.TripReel
import com.reau.app.trips.TripRules
import com.reau.app.trips.TripSent
import com.reau.app.trips.TripShape
import com.reau.app.trips.TripView
import com.reau.app.trips.route
import com.reau.app.trips.sentOf
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.hypot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What is painted on the frames of a video, asked for frame by frame as the picture's is ([TripCardTest]). */
class TripFilmTest {
    private class Placed(val text: String, val x: Float, val y: Float, val type: TripType)

    private class Frame : TripBrush {
        val texts = ArrayList<Pair<String, TripType>>()
        val lines = ArrayList<Pair<TripStroke, List<TripSpot>>>()
        val marks = ArrayList<Pair<TripSpot, Boolean>>()
        val fills = ArrayList<List<TripSpot>>()
        val bikes = ArrayList<TripSpot>()
        val both = ArrayList<TripSpot>()
        val placed = ArrayList<Placed>()
        var panel: Pair<TripSpot, TripSpot>? = null

        override fun width(text: String, type: TripType) = text.length * type.size * 0.52f

        override fun text(text: String, x: Float, y: Float, type: TripType) {
            assertTrue("$text is in the frame", x >= 71.9f && y > 0 && y <= TripFilmFrames.HIGH - 71.9f)
            texts += text to type
            placed += Placed(text, x, y, type)
        }

        override fun panel(from: TripSpot, to: TripSpot) {
            panel = from to to
        }

        override fun line(through: List<TripSpot>, stroke: TripStroke) {
            lines += stroke to through
        }

        override fun mark(at: TripSpot, start: Boolean) {
            marks += at to start
        }

        override fun bothMark(at: TripSpot) {
            both += at
        }

        override fun fill(corners: List<TripSpot>, ahead: Boolean) {
            fills += corners
        }

        override fun bike(at: TripSpot, known: Boolean) {
            bikes += at
        }

        fun said(type: TripType) = texts.filter { it.second == type }.map { it.first }
    }

    private val marks = TripCardWords.Marks("Start", "End", "No GPS", "North")
    private val brazil = Locale.forLanguageTag("pt-BR")
    private val names = listOf("Distance", "Total time", "Moving", "Top speed")
    private val numbers = listOf("41,7 km", "1 h 5 min", "52 min", "97 km/h")
    private val trip = route(0 to 0, 0 to 6_000, 6_000 to 6_000, 6_000 to 0, 0 to 0, -6_000 to 0, -6_000 to -6_000, height = { 100 + 300.0 * sin(it / 200.0) })
        .mapIndexed { i, point -> point.copy(speedCms = 1_200 + i % 900) }

    private fun frames(meters: Int = 0, solid: Boolean = false, view: TripView = TripView(), figures: Int = 4, points: List<TripPoint> = trip): Pair<TripFilmFrames, TripSent> {
        val sent = sentOf(points, meters)!!
        val words = TripCardWords("Saturday", "today", numbers.zip(names).take(figures), marks, "Hidden".takeIf { meters > 0 }, TAGS.take(figures))
        val story = TripFilmStory(sent, TripShape.ofParts(sent.seen.parts)!!, words, TripNumbers(false, brazil), brazil, "trip_altitude")
        return TripFilmFrames.of(story, TripFilmWish(solid, view), { "${it / 1_000} s" }, { "taller $it" })!! to sent
    }

    private fun paint(frames: TripFilmFrames, frame: Int) = Frame().also { frames.card(frame).paint(it) }

    private val some = (0 until TripReel.FRAMES step 7) + (TripReel.FRAMES - 1)

    @Test
    fun `it stands as a screen does, 720 by 1280`() {
        assertEquals(TripCard.WIDE * 1_280 / 720, TripFilmFrames.HIGH)
    }

    /** The frames with the numbers that the trip does come to, as the screen writes them, with or without the speeds. */
    private fun told(points: List<TripPoint> = trip, meters: Int = 0, speeds: Boolean = true, solid: Boolean = false): TripFilmFrames {
        val sent = sentOf(points, meters)!!
        val numbers = TripNumbers(false, brazil)
        val shown = tripFigures(sent.seen.totals, numbers).filter { it.tag in TAGS && (speeds || it.tag !in SPEEDS) }
        fun time(ms: Long) = "${ms / 1_000} s"
        val words = TripCardWords("Saturday", "today", shown.map { (it.text ?: time((it.ms ?: 0).toLong())) to it.tag }, marks, null, shown.map { it.tag })
        val story = TripFilmStory(sent, TripShape.ofParts(sent.seen.parts)!!, words, numbers, brazil, "trip_altitude")
        return TripFilmFrames.of(story, TripFilmWish(solid, TripView()), ::time) { "taller $it" }!!
    }

    /** Each number of a frame by its name, which is over its label. */
    private fun read(frame: Frame): Map<String, String> {
        val numbers = frame.placed.filter { it.type == TripType.NUMBER }
        // In a row of four the longest name of these does not fit, and ends in "…".
        fun tag(label: String) = TAGS.single { it == label || label.endsWith("…") && it.startsWith(label.dropLast(1)) }
        return numbers.associate { number -> tag(frame.placed.filter { it.type == TripType.LABEL && it.x == number.x && it.y > number.y }.minBy { it.y }.text) to number.text }
    }

    private fun value(text: String) = if (text == "–") 0.0 else text.substringBefore(' ').replace(".", "").replace(',', '.').toDouble()

    /** Trips with all that can be in one: a tunnel, two of them joined, ends to hide, stops (one of them about where the start is cut), and a phone that loses the altitude on the way. */
    private fun trips(): Map<String, Pair<List<TripPoint>, Int>> {
        val later = trip.map { it.copy(tMs = it.tMs + trip.last().tMs + 1_800_000) }
        val gaps = trip.mapIndexed { i, point -> if (i in trip.size * 3 / 10..trip.size * 13 / 20) point.copy(altitudeHalfM = null) else point }
        val stops = listOf(134, 700)
        val halting = trip.mapIndexed { i, point -> point.copy(tMs = point.tMs + 300_000 * stops.count { it < i }, kind = if (i in stops) TripKind.STOP else point.kind) }
        return mapOf(
            "stops" to (halting to 0), "stops, hidden" to (halting to 2_000),
            "plain" to (trip to 0), "a tunnel" to (trip.take(500) + trip.drop(900) to 0), "joined" to (trip + later.first().copy(kind = TripKind.JUMP) + later.drop(1) to 0),
            "hidden" to (trip to 500), "hidden more" to (trip to 2_000), "altitude with a hole" to (gaps to 0),
        )
    }

    @Test
    fun `every number is on the way from the first frame, and the last one of the ride says what the whole does`() {
        for ((what, made) in trips()) for (solid in listOf(false, true)) {
            val frames = told(made.first, made.second, solid = solid)
            val whole = read(paint(frames, TripReel.FRAMES - 1))
            assertEquals("$what", TAGS.toSet(), whole.keys)
            assertEquals("$what, $solid", whole, read(paint(frames, TripReel.RIDE_FRAMES - 1)))
            for (frame in some) assertEquals("$what at $frame", whole.keys, read(paint(frames, frame)).keys)
        }
    }

    @Test
    fun `but for the average and the altitude, no number gets less on the way`() {
        for ((what, made) in trips()) {
            val frames = told(made.first, made.second)
            var before = read(paint(frames, 0))
            for (frame in 1 until TripReel.FRAMES) {
                val now = read(paint(frames, frame))
                for (tag in TAGS - "trip_average_moving" - "trip_altitude") {
                    assertTrue("$what, $tag at $frame: ${before[tag]} then ${now[tag]}", value(now.getValue(tag)) >= value(before.getValue(tag)))
                }
                before = now
            }
        }
    }

    @Test
    fun `they grow with the bike, and are not the ones of the whole ride before it ends`() {
        val frames = told()
        val whole = read(paint(frames, TripReel.FRAMES - 1))
        val half = read(paint(frames, TripReel.RIDE_FRAMES / 2))
        for (tag in listOf("trip_distance", "trip_total_time", "trip_moving", "trip_climb")) {
            assertTrue("$tag: ${half[tag]}", value(half.getValue(tag)) in value(whole.getValue(tag)) * 0.1..value(whole.getValue(tag)) * 0.9)
        }
        val start = read(paint(frames, 0))
        assertEquals("–", start["trip_average_moving"])
        assertEquals("0 s", start["trip_moving"])
        assertEquals("0 m", start["trip_climb"])
    }

    @Test
    fun `numbers and names stand where they are from the first frame to the last`() {
        val frames = told()
        fun places(frame: Int) = paint(frames, frame).placed.filter { it.type == TripType.NUMBER || it.type == TripType.LABEL && it.text.startsWith("trip_") }.map { Triple(it.type, it.x, it.y) }
        val first = places(0)
        assertEquals(14, first.size)
        for (frame in some) assertEquals("at $frame", first, places(frame))
        assertEquals(paint(frames, 0).panel, paint(frames, TripReel.FRAMES - 1).panel)
    }

    @Test
    fun `with the speeds off none is in any frame, and with no altitude neither the climb nor the height is`() {
        val quiet = told(speeds = false)
        for (frame in some) {
            val painted = paint(quiet, frame)
            assertEquals(TAGS.toSet() - SPEEDS, read(painted).keys)
            assertFalse(painted.texts.any { "km/h" in it.first })
        }
        val flat = told(trip.map { it.copy(altitudeHalfM = null) })
        for (frame in some) assertEquals(TAGS.toSet() - "trip_climb" - "trip_altitude", read(paint(flat, frame)).keys)
    }

    @Test
    fun `how high the bike is goes with it, and stays at the last point's when the ride is over`() {
        val frames = told()
        val heights = TripHeights.of(trip)!!
        val numbers = TripNumbers(false, brazil)
        val said = some.map { read(paint(frames, it)).getValue("trip_altitude") }
        assertTrue("it goes up and down with the road", said.toSet().size > 20)
        assertEquals(numbers.aboutHeight(heights.at(trip.first().tMs)), said.first())
        assertEquals(numbers.aboutHeight(heights.at(trip.last().tMs)), read(paint(frames, TripReel.FRAMES - 1)).getValue("trip_altitude"))
        val gaps = trip.mapIndexed { i, point -> if (i in trip.size * 3 / 10..trip.size * 13 / 20) point.copy(altitudeHalfM = null) else point }
        val holed = told(gaps)
        assertTrue("–" in some.map { read(paint(holed, it)).getValue("trip_altitude") })
    }

    @Test
    fun `what is hidden says nothing of how high the bike is, at the cut either`() {
        val sent = sentOf(trip, 2_000)!!
        val visible = sent.seen.parts.flatten().map { it.tMs }.toSet()
        val wild = trip.map { if (it.tMs in visible) it else it.copy(altitudeHalfM = 9_000) }
        fun said(points: List<TripPoint>) = told(points, 2_000).let { frames -> (0 until TripReel.FRAMES).map { read(paint(frames, it))["trip_altitude"] } }
        assertEquals(said(trip), said(wild))
    }

    @Test
    fun `the two sides of a short cut are not smoothed into each other`() {
        // A road that goes by the start so far from it that only some seconds of it are hidden: so few that, in one, the two sides would be joined, and smoothed over.
        fun past(north: Int) = route(0 to 0, 0 to 2_000, 2_000 to 2_000, 2_000 to north, -2_000 to north, -2_000 to -2_000, height = { 100.0 })
        fun cuts(points: List<TripPoint>) = sentOf(points, 100)!!.seen.parts.zipWithNext { a, b -> a.last().tMs to b.first().tMs }.filter { (from, to) -> to - from <= TripRules.LOST_MS }
        val road = (-300..300 step 5).asSequence().map(::past).first { cuts(it).isNotEmpty() }
        val (from, to) = cuts(road).single()
        val climbed = road.map { if (it.tMs > (from + to) / 2) it.copy(altitudeHalfM = 1_000) else it }
        val frames = told(climbed, 100)
        val said = (0 until TripReel.FRAMES).map { read(paint(frames, it)).getValue("trip_altitude") }.toSet()
        assertEquals(setOf("100 m", "500 m"), said - "–")
    }

    @Test
    fun `the numbers of a video leave none alone in a row, and seven take two rows`() {
        fun rows(frames: TripFilmFrames) = paint(frames, 0).placed.filter { it.type == TripType.NUMBER }.groupBy { it.y }.toSortedMap().values.map { it.size }
        val flat = trip.map { it.copy(altitudeHalfM = null) }
        assertEquals(listOf(3, 4), rows(told()))
        assertEquals(listOf(3, 2), rows(told(speeds = false)))
        assertEquals(listOf(3, 3), rows(told(trip.map { it.copy(speedCms = null) })))
        assertEquals(listOf(3, 2), rows(told(flat)))
        assertEquals(listOf(3), rows(told(flat, speeds = false)))
        assertEquals(listOf(2, 2), rows(frames(points = flat).first))
    }

    @Test
    fun `the times are in the same words to the last frame, also under a minute`() {
        val short = trip.take(20).map { it.copy(altitudeHalfM = null) }
        val sent = sentOf(short)!!
        val names = listOf("trip_distance", "trip_total_time", "trip_moving")
        val words = TripCardWords("Saturday", "today", listOf("0,3 km", "less than 1 min", "less than 1 min").zip(names), marks, null, names)
        val story = TripFilmStory(sent, TripShape.ofParts(sent.seen.parts)!!, words, TripNumbers(false, brazil), brazil, "trip_altitude")
        val frames = TripFilmFrames.of(story, TripFilmWish(false, TripView()), { ms -> tripFilmTime(ms, { "$it min" }) { h, min -> "$h h $min min" } }) { "" }!!
        val end = read(paint(frames, TripReel.FRAMES - 1))
        assertEquals(mapOf("trip_distance" to "0,3 km", "trip_total_time" to "0 min", "trip_moving" to "0 min"), end)
        assertEquals(end, read(paint(frames, TripReel.RIDE_FRAMES - 1)))
    }

    @Test
    fun `under a minute on the way is zero minutes, in the words of the minutes`() {
        fun said(ms: Long) = tripFilmTime(ms, { "$it min" }) { h, min -> "$h h $min min" }
        assertEquals("0 min", said(0))
        assertEquals("0 min", said(29_000))
        assertEquals("59 min", said(59 * 60_000L))
        assertEquals("1 h 5 min", said(65 * 60_000L))
    }

    @Test
    fun `a trip that ends where it started has one mark of both when the bike arrives, and two apart before it moves off`() {
        val round = route(0 to 0, 0 to 6_000, 6_000 to 6_000, 6_000 to 0, 0 to 0, height = { 100.0 })
        for (solid in listOf(false, true)) {
            val (frames, _) = frames(solid = solid, points = round)
            val start = paint(frames, TripReel.RIDE_FRAMES / 2)
            assertTrue("$solid", start.both.isEmpty())
            assertEquals("the start on the path and in the legend, the end in the legend alone", listOf(2, 1), listOf(true, false).map { s -> start.marks.count { it.second == s } })
            val end = paint(frames, TripReel.FRAMES - 1)
            assertEquals("$solid", 1, end.both.size)
            assertEquals("whole in the legend alone, the start before the end", listOf(true, false), end.marks.map { it.second })
            assertTrue(end.marks[0].first.x < end.marks[1].first.x)
            val (there, _) = frames(solid = solid)
            assertTrue(paint(there, TripReel.FRAMES - 1).both.isEmpty())
            val (hidden, _) = frames(meters = 1_000, solid = solid, points = round)
            for (frame in some) assertTrue(paint(hidden, frame).let { it.both.isEmpty() && it.marks.isEmpty() })
        }
    }

    @Test
    fun `the way is gone over as the bike goes, over the whole of it faint, and at the end it is all there`() {
        val (frames, _) = frames()
        fun done(frame: Frame) = frame.lines.filter { it.first == TripStroke.PATH }.sumOf { (_, spots) -> spots.zipWithNext().sumOf { (a, b) -> hypot(b.x - a.x, b.y - a.y).toDouble() } }
        val whole = done(paint(frames, TripReel.FRAMES - 1))
        var before = 0.0
        for (frame in (0 until TripReel.RIDE_FRAMES step 30)) {
            val painted = paint(frames, frame)
            assertTrue(painted.lines.any { it.first == TripStroke.AHEAD })
            assertEquals(1, painted.bikes.size)
            assertEquals("its own and the legend's of the start, and only the legend's of the end", listOf(1, 2), listOf(false, true).map { start -> painted.marks.count { it.second == start } })
            val now = done(painted)
            assertTrue("$frame: $now after $before", now >= before - 1 && now <= whole + 1)
            before = now
        }
        assertTrue(before > whole * 0.9)
        val end = paint(frames, TripReel.FRAMES - 1)
        assertTrue(end.bikes.isEmpty() && end.lines.none { it.first == TripStroke.AHEAD })
        assertEquals("the start and the end, and their two in the legend", 4, end.marks.size)
    }

    @Test
    fun `with the ends hidden no frame has a mark, nor a bike, a line or a curtain near them`() {
        for (solid in listOf(false, true)) {
            val (frames, sent) = frames(meters = 1_000, solid = solid)
            assertTrue(sent.seen.parts.size > 1)
            assertEquals(solid, frames.solid != null)
            for (frame in some) {
                val painted = paint(frames, frame)
                assertTrue(painted.marks.isEmpty())
                assertFalse(painted.said(TripType.LABEL).any { it == "Start" || it == "End" })
                assertTrue("Hidden" in painted.said(TripType.LABEL))
                if (solid) assertNothingOnHidden(frames, painted, sent, 1_000) else assertNothingNear(painted, sent, 1_000)
            }
        }
    }

    /** Nothing that is painted of the path is within [meters] of the trip's two ends: where a metre is on the frame is told by two points of the path. */
    private fun assertNothingNear(painted: Frame, sent: TripSent, meters: Int) {
        val shape = TripShape.ofParts(sent.seen.parts)!!
        val (from, to) = painted.panel!!
        val path = painted.lines.filter { it.second.all { spot -> spot.y > from.y && spot.y < to.y - 100 } }.filter { it.first == TripStroke.PATH || it.first == TripStroke.AHEAD }
        val spots = path.flatMap { it.second } + painted.bikes
        val places = shape.lines.flatMap { it.places }
        val perMetre = (path.flatMap { it.second }.maxOf { it.x } - path.flatMap { it.second }.minOf { it.x }) / (places.maxOf { it.east } - places.minOf { it.east })
        val left = path.flatMap { it.second }.minOf { it.x } - places.minOf { it.east } * perMetre
        val bottom = path.flatMap { it.second }.maxOf { it.y } + places.minOf { it.north } * perMetre
        for (end in listOf(trip.first(), trip.last()).map(shape::placeOf)) {
            for (spot in spots) assertTrue(hypot(spot.x - (left + end.east * perMetre), spot.y - (bottom - end.north * perMetre)) >= meters * perMetre * 0.98)
        }
    }

    /** In three dimensions: no foot of the road, nor of the bike, nor anything between two of them, is on the ground within [meters] of the trip's two ends, as the frame shows that ground. */
    private fun assertNothingOnHidden(frames: TripFilmFrames, painted: Frame, sent: TripSent, meters: Int) {
        val shape = TripShape.ofParts(sent.seen.parts)!!
        val solid = frames.solid!!
        val pieces = painted.lines.filter { it.first == TripStroke.SHADOW }.map { it.second } +
            painted.lines.filter { it.first == TripStroke.STEM }.map { listOf(it.second.first(), it.second.first()) }
        assertTrue(pieces.size > 4)
        val spots = pieces.flatMap { (a, b) -> (0..4).map { TripSpot(a.x + (b.x - a.x) * it / 4, a.y + (b.y - a.y) * it / 4) } }
        for (end in listOf(trip.first(), trip.last()).map(shape::placeOf)) {
            val around = (0 until 72).map { solid.ground(TripPlace(end.east + meters * 0.97 * cos(it * PI / 36), end.north + meters * 0.97 * sin(it * PI / 36))) }
            for (spot in spots) assertFalse("$spot is where it is hidden", inside(spot, around))
        }
    }

    private fun inside(at: TripSpot, around: List<TripSpot>): Boolean {
        var odd = false
        for ((a, b) in around.zip(around.drop(1) + around.first())) {
            if (a.y > at.y != b.y > at.y && at.x < a.x + (at.y - a.y) / (b.y - a.y) * (b.x - a.x)) odd = !odd
        }
        return odd
    }

    /** The road and its shadow, of the frame where all of it is there. */
    private fun drawn(frames: TripFilmFrames, frame: Int = TripReel.FRAMES - 1): Pair<List<TripSpot>, Pair<TripSpot, TripSpot>> {
        val end = paint(frames, frame)
        return end.lines.filter { it.first == TripStroke.SHADOW || it.first == TripStroke.PATH }.flatMap { it.second } to end.panel!!
    }

    @Test
    fun `what there is of it in three dimensions is as large as the frame allows`() {
        for (view in listOf(TripView(), TripView(yaw = 40f, pitch = 20f, zoom = 6f, panX = 2f))) for (meters in listOf(0, 1_000)) {
            val (frames, _) = frames(meters, solid = true, view = view)
            val widest = some.maxOf { frame ->
                val (spots, panel) = drawn(frames, frame)
                val (from, to) = panel
                for (spot in spots) assertTrue("$view $meters $frame: $spot", spot.x in from.x + 40..to.x - 40 && spot.y in from.y + 40..to.y - 40)
                (spots.maxOf { it.x } - spots.minOf { it.x }) / (to.x - from.x - 2 * (44 + 24))
            }
            assertEquals("$view $meters: at its widest it takes the whole width", 1f, widest, 0.02f)
        }
    }

    @Test
    fun `a ride of some metres is not blown up to fill the frame, in three dimensions either`() {
        val yard = route(0 to 0, 0 to 20, 20 to 20, 20 to 0, height = { 100.0 })
        for (solid in listOf(false, true)) {
            val end = paint(frames(solid = solid, points = yard).first, TripReel.FRAMES - 1)
            val spots = end.lines.filter { it.first == TripStroke.PATH }.flatMap { it.second }
            val wide = spots.maxOf { it.x } - spots.minOf { it.x }
            assertTrue("$solid: $wide", wide in 40f..(end.panel!!.second.x - end.panel!!.first.x) / 3)
        }
    }

    @Test
    fun `the camera goes around the path, and stopped it is where the page was left all along`() {
        fun yaws(moving: Boolean, view: TripView): List<TripView> {
            val sent = sentOf(trip)!!
            val words = TripCardWords("Saturday", "today", numbers.zip(names), marks, null, TAGS.take(4))
            val story = TripFilmStory(sent, TripShape.ofParts(sent.seen.parts)!!, words, TripNumbers(false, brazil), brazil, "trip_altitude")
            val frames = TripFilmFrames.of(story, TripFilmWish(true, view, moving), { "$it" }, { "taller $it" })!!
            return some.map { paint(frames, it); frames.solid!!.view }
        }
        val left = TripView(yaw = 40f, pitch = 20f)
        assertTrue(yaws(true, left).map { it.yaw }.toSet().size > 10)
        assertEquals(setOf(TripView(40f, 20f)), yaws(false, left).toSet())
        assertEquals("not moved on the page, it is still from the south and higher", setOf(TripView(0f, 46f)), yaws(false, TripView()).toSet())
    }

    @Test
    fun `with the view not moved it is looked down on more than on the page, to use the height`() {
        fun tall(view: TripView) = drawn(frames(solid = true, view = view).first).first.let { spots -> spots.maxOf { it.y } - spots.minOf { it.y } }
        assertTrue(tall(TripView()) > tall(TripView(pitch = TripView.HOME_PITCH + 0.1f)) * 1.1f)
    }

    @Test
    fun `in three dimensions nothing is drawn across a cut`() {
        val (frames, sent) = frames(meters = 2_000, solid = true)
        val end = paint(frames, TripReel.FRAMES - 1)
        val road = end.lines.filter { it.first == TripStroke.PATH && it.second.size == 2 }.map { it.second }
        assertTrue(road.size > 4 && end.fills.isNotEmpty())
        val lengths = road.map { (a, b) -> hypot(b.x - a.x, b.y - a.y) }.sorted()
        assertTrue("no piece crosses the drawing", lengths.last() < (end.panel!!.second.x - end.panel!!.first.x) / 5)
        assertTrue(sent.seen.parts.size > 1)
        assertTrue("and it is not taken for a way that the GPS did not see", end.lines.none { it.first == TripStroke.GAP })
    }

    @Test
    fun `three dimensions have the road up, what it is drawn taller and a north, around what the rider left`() {
        val (frames, _) = frames(solid = true, view = TripView(yaw = 90f, pitch = 50f))
        val first = paint(frames, 0)
        assertTrue(first.fills.isNotEmpty())
        assertEquals("the bike is on it", 1, paint(frames, TripReel.RIDE_FRAMES / 2).bikes.size)
        assertTrue(first.said(TripType.LABEL).any { it.startsWith("taller ") })
        assertTrue("North" in first.said(TripType.LABEL))
        fun shadow(frame: Frame) = frame.lines.filter { it.first == TripStroke.SHADOW }.map { it.second }
        val (north, _) = frames(solid = true)
        assertTrue("it is turned as the rider left it", shadow(paint(north, 0)) != shadow(first))
    }

    /** How many degrees the drawing has gone around at [frame]: the way of the arrow to the north, which is the last line but one of the long ones in the legend. */
    private fun north(frames: TripFilmFrames, frame: Int): Double {
        val arrow = paint(frames, frame).lines.last { it.first == TripStroke.SCALE && it.second.size == 2 }.second
        return Math.toDegrees(kotlin.math.atan2((arrow[1].x - arrow[0].x).toDouble(), (arrow[0].y - arrow[1].y).toDouble()))
    }

    @Test
    fun `the eye goes around it once, softly, half to each side of how the rider left it, and as near all the way`() {
        for (yaw in listOf(0f, 40f)) {
            val (frames, sent) = frames(solid = true, view = TripView(yaw = yaw, pitch = 50f))
            val turns = (0 until TripReel.FRAMES).map { north(frames, it) }
            val middle = TripShape.ofParts(sent.seen.parts)!!.let { TripPlace(it.wide / 2, it.high / 2) }
            val steps = turns.zipWithNext { a, b -> a - b }
            assertTrue("one way alone, and never by a jump", steps.all { it in -0.01..0.35 })
            assertEquals(130.0, turns.first() - turns.last(), 0.5)
            assertEquals("half way it is as the rider left it", -yaw.toDouble(), turns[TripReel.FRAMES / 2], 0.5)
            val metres = (0 until TripReel.FRAMES step 5).map { frame ->
                val turn = Math.toRadians(-turns[frame])
                fun at(far: Double) = middle.let { TripPlace(it.east + far * cos(turn), it.north - far * sin(turn)) }
                paint(frames, frame)
                frames.solid!!.run { ground(at(50.0)).x - ground(at(-50.0)).x }
            }
            assertEquals("a metre in the middle takes as much of the frame all the way", 1f, metres.max() / metres.min(), 0.001f)
            assertTrue("it sets off and stops softly", steps.first() < 0.01 && steps.last() < 0.01)
        }
    }

    @Test
    fun `flat when it was chosen so, or when the altitudes are not enough`() {
        assertNull(frames(solid = false).first.solid)
        assertNotNull(frames(solid = true).first.solid)
        val flat = route(0 to 0, 6_000 to 0, 6_000 to 6_000)
        val (frames, _) = frames(solid = true, points = flat)
        assertNull(frames.solid)
        assertTrue(paint(frames, 100).fills.isEmpty())
    }

    private companion object {
        val TAGS = listOf("trip_distance", "trip_total_time", "trip_moving", "trip_average_moving", "trip_top", "trip_climb", "trip_altitude")
        val SPEEDS = setOf("trip_average_moving", "trip_top")
    }
}
