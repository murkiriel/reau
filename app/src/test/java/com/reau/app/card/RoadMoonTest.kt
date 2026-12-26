package com.reau.app.card

import com.reau.app.service.DayNight
import com.reau.app.weather.MoonPhase
import com.reau.app.weather.MoonPhaseCalculator
import com.reau.app.weather.WeatherCondition
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import kotlin.math.hypot

/** The moon of the default wallpaper ([RoadMoon]): which roads have it, its shape in each phase, and none when there is none in the sky. */
class RoadMoonTest {
    private val saoPaulo = DayNight.Place(-23.5, -46.6)
    private val hot = RoadAir(temperatureC = 35.0)
    private val zone = -3 * 3_600_000L
    private fun ms(utc: String) = Instant.parse(utc).toEpochMilli()
    private fun night(moon: RoadMoon?, sky: RoadSky = RoadSky.CLEAR) = RoadWallpaper.versions(RoadMoment.NIGHT, sky, moon)
    private fun small(moon: RoadMoon?, sky: RoadSky = RoadSky.CLEAR) = RoadWallpaper.versions(RoadMoment.SMALL_HOURS, sky, moon)

    @Test
    fun `with no moon in the sky no road has one`() {
        assertEquals(listOf("7b-clear", "7c-clear", "7d-clear"), night(null))
        assertEquals(listOf("8a-clear", "8b-clear"), small(null))
        assertEquals(listOf("7c-fog", "7d-fog"), night(null, RoadSky.FOG))
        assertEquals(listOf("8a-fog"), small(null, RoadSky.FOG))
    }

    @Test
    fun `the painted full moon comes only with a full one, and a bright moon hides the Milky Way`() {
        assertEquals(listOf("7b-clear", "7c-clear", "7d-clear"), night(RoadMoon(60, 30)))
        assertEquals(listOf("7c-clear", "7d-clear"), night(RoadMoon(66, 30)))
        assertEquals(listOf("7c-clear", "7d-clear"), night(RoadMoon(156, 30)))
        assertEquals(listOf("7a-clear", "7c-clear", "7d-clear"), night(RoadMoon(162, 30, height = 1)))
        assertEquals("high in the sky it is not on the horizon", listOf("7c-clear", "7d-clear"), night(RoadMoon(162, 30, height = 2)))
        assertEquals("the fog of the third is only of the fog", listOf("8a-clear", "8b-clear"), small(RoadMoon(180, 0)))
        assertEquals(listOf("8a-fog", "8c-clear"), small(RoadMoon(180, 0), RoadSky.FOG))
    }

    @Test
    fun `under a covered sky and by day the roads are the ones they were`() {
        for (sky in listOf(RoadSky.CLOUDY, RoadSky.RAIN, RoadSky.STORM, RoadSky.SNOW)) for (moment in RoadMoment.entries) {
            assertEquals(RoadWallpaper.versions(moment, sky), RoadWallpaper.versions(moment, sky, RoadMoon(180, 0), hot))
            assertEquals(RoadWallpaper.versions(moment, sky), RoadWallpaper.versions(moment, sky, null, hot))
        }
        for (moment in RoadMoment.entries.filter { it < RoadMoment.DUSK }) assertEquals(RoadWallpaper.versions(moment, RoadSky.CLEAR), RoadWallpaper.versions(moment, RoadSky.CLEAR, RoadMoon(90, 0), hot))
    }

    @Test
    fun `every night road has a moon painted or a place for one, inside the glass and off the name`() {
        for (moment in listOf(RoadMoment.DUSK, RoadMoment.NIGHT, RoadMoment.SMALL_HOURS)) for (sky in listOf(RoadSky.CLEAR, RoadSky.PARTLY, RoadSky.MOSTLY, RoadSky.FOG)) for (height in 0..3) {
            for (name in RoadWallpaper.versions(moment, sky, RoadMoon(180, 0, height)).filter { !it.startsWith("7a") && !it.startsWith("8c") }) {
                val spot = RoadWallpaper.moonSpot(name, RoadMoon(90, 0, height))!!
                assertTrue(name, hypot(spot.x - 263.0, spot.y - 263.0) + spot.radius < 250)
                assertTrue(name, spot.x + spot.radius < 190 || spot.x - spot.radius > 336)
                assertEquals(name, if (sky == RoadSky.FOG) 0.75f else 1f, spot.strength)
            }
        }
        for (none in listOf("7a-clear", "8c-clear", "8a-rain", "2a-clear")) assertNull(none, RoadWallpaper.moonSpot(none, RoadMoon(90, 0)))
        fun y(picture: String, height: Int) = RoadWallpaper.moonSpot(picture, RoadMoon(90, 0, height))!!.y
        assertTrue("higher in an open sky", (0..3).map { y("7d-clear", it) }.zipWithNext().all { (low, high) -> high < low })
        assertEquals("between the clouds it has its place", y("7d-partly", 0), y("7d-partly", 3))
    }

    /** The area of the lit part, of a disc of radius 1. */
    private fun area(moon: RoadMoon): Double = moon.outline().let { p -> p.indices.sumOf { i -> p[i].first * p[(i + 1) % p.size].second - p[(i + 1) % p.size].first * p[i].second } } / 2

    @Test
    fun `the lit part is as large as the phase says and turns to its side`() {
        for (deg in 12..180 step 6) assertEquals("$deg", Math.PI * RoadMoon(deg, 45).lit, area(RoadMoon(deg, 45)), 0.01)
        assertEquals(0.5, RoadMoon(90, 0).lit, 1e-9)
        fun middle(lit: Int) = RoadMoon(90, lit).outline().let { p -> p.map { it.first }.average() to p.map { it.second }.average() }
        assertTrue(middle(0).first > 0.2)
        assertTrue("up is a smaller y", middle(90).second < -0.2)
        assertTrue(middle(180).first < -0.2)
        assertTrue(middle(270).second > 0.2)
    }

    @Test
    fun `the moon is the one in the sky at that hour`() {
        // The full moon of 2026-12-24 in Sao Paulo: up at night. Two weeks before, a new one. At the last quarter it is still under the horizon in the evening and up in the small hours.
        assertTrue(RoadMoon.over(saoPaulo, ms("2026-12-24T01:00:00Z"))!!.full)
        assertNull(RoadMoon.over(saoPaulo, ms("2026-12-09T01:00:00Z")))
        assertNull("the new moon by day is not seen", RoadMoon.over(saoPaulo, ms("2026-12-09T15:00:00Z")))
        assertNull(RoadMoon.over(saoPaulo, ms("2026-12-31T00:30:00Z")))
        val late = RoadMoon.over(saoPaulo, ms("2026-12-31T06:00:00Z"))
        assertNotNull(late)
        assertFalse(late!!.full)
        assertEquals(0, late.elongationDeg % 6)
        assertEquals(0, late.litDeg % 15)
        assertEquals("it rises through the night", listOf(0, 1, 2), listOf("03:20", "04:20", "07:00").map { RoadMoon.over(saoPaulo, ms("2026-12-31T$it:00Z"))!!.height })
    }

    @Test
    fun `the moon drawn is the one the weather screen names`() {
        for (hour in 0 until 60 * 24 step 5) {
            val at = ms("2026-11-01T00:00:00Z") + hour * 3_600_000L
            val drawn = RoadMoon.over(saoPaulo, at) ?: continue
            val phase = MoonPhaseCalculator.phaseFor(at)
            // The half slice of a phase and half a step of the drawing, with the moon's own five degrees off the sun's path.
            if (phase == MoonPhase.FULL) assertTrue("$hour $drawn", drawn.elongationDeg >= 150)
            if (drawn.full) assertEquals("$hour $drawn", MoonPhase.FULL, phase)
            if (phase == MoonPhase.FIRST_QUARTER || phase == MoonPhase.LAST_QUARTER) assertTrue("$hour $drawn", drawn.elongationDeg in 60..120)
        }
    }

    @Test
    fun `the road picked at night has that moon`() {
        val full = (0..3).map { RoadWallpaper.pick(saoPaulo, RoadAir(WeatherCondition.CLEAR), ms("2026-12-24T00:00:00Z") + it * 3_600_000L, zone) }
        assertTrue("$full", full.all { it.picture == "7a-clear" || it.moon!!.full })
        val none = (0..3).map { RoadWallpaper.pick(saoPaulo, RoadAir(), ms("2026-12-09T00:00:00Z") + it * 3_600_000L, zone) }
        assertTrue("$none", none.none { it.moon != null || it.picture[0] == '7' && it.picture[1] == 'a' || it.picture.startsWith("8c") })
    }
}
