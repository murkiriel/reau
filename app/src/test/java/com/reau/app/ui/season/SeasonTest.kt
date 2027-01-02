package com.reau.app.ui.season

import com.reau.app.ui.CalmLoop
import java.io.File
import java.time.LocalDate
import kotlin.math.abs
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The name at the top of the main screen, dressed on four days of the year. */
class SeasonTest {
    private fun day(text: String) = LocalDate.parse(text)

    /** A phone of 360 dp, as the stage sees it. */
    private fun phone(icons: Float = 256f) = SeasonStage(0f, 360f, 56.7f, 58f, icons)

    /** A flat name: letters from 151 to 209, their tops at 15. */
    private fun tops() = NameTops(FloatArray(400) { i -> if (NameTops.X0 + i / NameTops.STEPS in 151f..209f) 15f else NameTops.NONE })

    @Test
    fun `Christmas is two days, the new year two, and every other day of the year has nothing`() {
        val dressed = generateSequence(day("2026-01-01")) { it.plusDays(1) }.takeWhile { it.year == 2026 }.associateWith(Season::of).filterValues { it != null }
        assertEquals(
            mapOf(
                day("2026-01-01") to Season.NEW_YEAR, day("2026-12-24") to Season.CHRISTMAS, day("2026-12-25") to Season.CHRISTMAS, day("2026-12-31") to Season.NEW_YEAR,
            ),
            dressed,
        )
    }

    @Test
    fun `the year is the one that begins, on both days`() {
        assertEquals(2027, Season.newYear(day("2026-12-31")))
        assertEquals(2027, Season.newYear(day("2027-01-01")))
        assertEquals(2028, Season.newYear(day("2027-12-31")))
        assertEquals("20" to "27", Season.halves(2027))
        assertEquals("21" to "05", Season.halves(2105))
    }

    @Test
    fun `it moves with the projection on too, and stops only under the lock`() {
        assertEquals(SeasonPace.FULL, Season.pace(projecting = false, covered = false))
        assertEquals("calmer: the processor is the video's", SeasonPace.CALM, Season.pace(projecting = true, covered = false))
        assertEquals(SeasonPace.STILL, Season.pace(projecting = false, covered = true))
        assertEquals(SeasonPace.STILL, Season.pace(projecting = true, covered = true))
        assertTrue("30 a second with the projection off, as everything that moves: each frame costs an old phone", SeasonPace.FULL.restMs == CalmLoop.REST_MS)
        assertTrue("some 7 a second with it on", SeasonPace.CALM.restMs in 100L..130L)
    }

    @Test
    fun `after a rest the scene is where the clock says, in short steps, and a long stop counts little`() {
        fun after(ms: Long) = ChristmasScene(phone(), tops(), Random(1)).apply { goOn(ms) }.t
        for (ms in listOf(0L, 16L, 50L, 107L, 200L)) assertEquals("$ms ms", ms / 1000f, after(ms), 0.001f)
        assertEquals("a long stop", 0.2f, after(5_000L), 0.001f)
        assertEquals("the clock went back", 0f, after(-40L), 0f)
        val rested = ChristmasScene(phone(), tops(), Random(1)).apply { repeat(40) { goOn(100L) } }
        val stepped = ChristmasScene(phone(), tops(), Random(1)).apply { repeat(80) { goOn(50L) } }
        assertEquals(stepped.t, rested.t, 0.01f)
        assertTrue("the bar asks it of the scene", "made.goOn(now - last)" in File("src/main/java/com/reau/app/ui/season/SeasonBar.kt").readText())
        assertTrue("short steps", "val dt = minOf(left, STEP_S)" in File("src/main/java/com/reau/app/ui/season/SeasonScenes.kt").readText())
    }

    @Test
    fun `the halves of the year stay between the name and the icons, on any bar`() {
        for (icons in listOf(225f, 235f, 256f, 300f, 700f)) {
            val s = phone(icons)
            val half = 13f * s.digitScale
            assertTrue("$icons: over the name", s.digitsRight - half >= 208f)
            assertTrue("$icons: under the icons", s.digitsRight + half <= icons + 1f)
            assertEquals("$icons: both at the same distance of the name", 179.6f - s.digitsLeft, s.digitsRight - 179.6f, 0.01f)
        }
        assertEquals("whole on a phone", 1f, phone().digitScale, 0f)
    }

    @Test
    fun `the still Christmas has the motorcycle gone and the hat at rest, on a wide bar too`() {
        for (right in listOf(360f, 800f, 1400f)) {
            val s = SeasonStage(0f, right, 56.7f, 58f, right - 104f)
            val still = SeasonScene.stillAt(Season.CHRISTMAS, s)
            assertTrue("$right: still riding", s.bikeAt(still) > right + 40f)
            assertTrue("$right: already the next pass", still < s.pass)
            assertEquals("$right", 0f, ChristmasScene(s, tops(), Random(1)).gust(still, 156f), 0f)
        }
        assertEquals("a phone", 8f, SeasonScene.stillAt(Season.CHRISTMAS, phone()), 0f)
    }

    @Test
    fun `the motorcycle leaves the bar before the next pass, on a tablet too`() {
        for (right in listOf(360f, 800f, 1400f)) {
            val s = SeasonStage(0f, right, 56.7f, 58f, right - 104f)
            assertTrue(s.bikeAt(0f) < -30f)
            assertTrue(s.bikeAt(s.pass) > right + 40f)
            assertEquals(100f, s.bikeAt(s.whenAt(100f)), 0.01f)
        }
        assertEquals(12f, phone().pass, 0f)
    }

    @Test
    fun `the hat stays still on the first pass and is stirred by the next ones`() {
        val stage = phone()
        val scene = ChristmasScene(stage, tops(), Random(1))
        val here = stage.whenAt(156f)
        assertEquals("the first pass brings it", 0f, scene.gust(here + 0.2f, 156f), 0f)
        assertTrue(abs(scene.gust(here + stage.pass + 0.2f, 156f)) > 0.3f)
        assertEquals("it settles", 0f, scene.gust(here + stage.pass + 1.7f, 156f), 0f)
        assertTrue("and again", abs(scene.gust(here + 5 * stage.pass + 0.2f, 156f)) > 0.3f)
    }

    @Test
    fun `the snow gathers on the letters and on the line, and never past its height`() {
        val snow = SeasonSnow(phone(), tops(), Random(2))
        var t = 0f
        repeat(60_000) { t += 0.05f; snow.step(0.05f, t) }
        assertTrue(snow.onName.max() > 0.5f && snow.onName.max() <= SeasonSnow.MAX_ON_NAME)
        assertTrue(snow.onLine.max() > 0.5f && snow.onLine.max() <= SeasonSnow.MAX_ON_LINE)
        assertEquals("none where there is no letter", 0f, snow.onName.filterIndexed { i, _ -> tops().at(i) == NameTops.NONE }.max(), 0f)
        assertEquals("the same flakes for ever", 24, snow.flakes.size)
    }

    @Test
    fun `every firework ends, and none is left behind`() {
        for (kind in SeasonFireworks.Kind.entries) {
            val f = SeasonFireworks(56.7f, Random(3))
            f.launch(180f, 20f, SeasonInk.gold, 1f, kind)
            var most = 0
            repeat(400) { f.step(1 / 60f); most = maxOf(most, f.sparks.size) }
            assertTrue("$kind burst", most >= 26)
            assertTrue("$kind ended", f.sparks.isEmpty() && f.rockets.isEmpty() && f.lights.isEmpty())
        }
    }

    @Test
    fun `the sparks go from the burst to the digits, stay, and fall`() {
        val stage = phone()
        val year = SeasonYear.of(stage, listOf(-5f to -10f), listOf(5f to -3f), Random(4))
        val (left, right) = year.all()
        val start = requireNotNull(year.place(left, 0f))
        assertEquals(stage.digitsLeft, start.x, 0.01f)
        assertEquals(SeasonYear.BURST_Y, start.y, 0.01f)
        for (t in listOf(SeasonYear.GATHER_S, 3f, SeasonYear.FALL_S)) {
            assertEquals(stage.digitsLeft - 5f, requireNotNull(year.place(left, t)).x, 0.01f)
            assertEquals(stage.digitsRight + 5f, requireNotNull(year.place(right, t)).x, 0.01f)
            assertEquals(SeasonStage.BASE - 1f - 3f, requireNotNull(year.place(right, t)).y, 0.01f)
        }
        assertTrue(left.left && !right.left)
        assertNull("gone before the next round", year.place(left, 8f))
    }

    @Test
    fun `the new year's scene shows the year in each round, and its still moment shows it whole`() {
        val year = SeasonYear.of(phone(), List(200) { 0f to -5f }, List(200) { 0f to -5f }, Random(5))
        val scene = NewYearScene(phone(), year, null, Random(5))
        val shown = ArrayList<Pair<Float, Boolean>>()
        repeat(30 * 60) { scene.step(1 / 60f); shown += scene.t to scene.yearShown }
        for (round in 0..2) assertTrue("round $round", shown.first { it.first >= round * 9f + SeasonScene.STILL_NEW_YEAR_S }.second)
        assertFalse(shown.first { it.first >= 8f }.second)
    }

    @Test
    fun `the golden willows never open behind the digits`() {
        for (place in NewYearScene.WILLOW_PLACES) {
            val s = phone()
            val x = s.left + s.width * place
            assertTrue("$x", abs(x - s.digitsLeft) > 40f && abs(x - s.digitsRight) > 40f)
        }
    }

    // Reads the source: the net of the CI, which runs no emulator. The behaviour is proven by SeasonBarTest (instrumented).
    @Test
    fun `only the main screen's bar is dressed, and a common day draws the bar as it always was`() {
        val src = File("src/main/java/com/reau/app/ui")
        val users = src.walkTopDown().filter { it.extension == "kt" && "seasonPace = " in it.readText() }.map { it.name }.toList()
        assertEquals(listOf("MainScreen.kt"), users)
        val main = File(src, "MainScreen.kt").readText()
        assertTrue("val seasonPace = Season.pace(projecting = p.phase != Phase.STOPPED, covered = extras.screenCovered)\n" in main)
        val bar = File(src, "components/TopBar.kt").readText()
        assertTrue("val season = seasonPace?.let { Season.of(day) }" in bar)
        assertTrue("if (season == null) kept(Modifier) else SeasonBar(season, day, pace = seasonPace) { kept(it.name) }" in bar)
        assertTrue("the same bar on both sides of midnight", "val kept = remember { movableContentOf { name: Modifier -> latest(name) } }" in bar)
        val drawings = File("src/main/java/com/reau/app/ui/season/SeasonBar.kt").readText()
        assertTrue("the date at each return", "        day = today()\n        onPauseOrDispose" in drawings)
        val layer = File(src, "season/SeasonBar.kt").readText()
        assertTrue("the rest is before each frame, and the scene goes on when it changes", "            if (rest > 0L) delay(rest)\n            val now = nextFrameMs()\n" in layer && "LaunchedEffect(season, day, moving, size)" in layer)
        assertTrue("still, no frame is asked", "        if (!moving) return@LaunchedEffect\n        var last = nextFrameMs()" in layer)
        assertFalse("the drawings take no touch and say nothing", Regex("clickable|pointerInput|contentDescription").containsMatchIn(layer))
        assertNotNull(Season.of(day("2026-12-24")))
    }
}
