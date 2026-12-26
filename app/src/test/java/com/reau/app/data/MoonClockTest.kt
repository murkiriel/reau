package com.reau.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import kotlin.math.abs

/** The moon's place, phase and lit side ([MoonClock]) against published instants: Meeus' worked position, the eclipses, the quarters and what is seen from both hemispheres. */
class MoonClockTest {
    private fun ms(utc: String) = Instant.parse(utc).toEpochMilli()

    @Test
    fun `it is overhead where the published position says`() {
        // Meeus, Astronomical Algorithms, example 47.a: 1992-04-12 0h, right ascension 134.688, declination 13.768.
        val at = ms("1992-04-12T00:00:00Z")
        val greenwich = (280.46062 + 360.98564737 * -2820.5).mod(360.0)
        val lng = 134.688 - greenwich
        assertTrue(MoonClock.at(13.768, lng, at).elevationDeg > 89.0)
        // A quarter of the Earth to the north of there it is on the horizon, and the ground's own height hides one degree more.
        assertEquals(-0.95, MoonClock.at(13.768 - 90, lng, at).elevationDeg, 0.6)
    }

    @Test
    fun `an eclipse of the sun is a new moon and one of the moon a full one`() {
        assertTrue(MoonClock.at(65.0, -25.0, ms("2026-08-12T17:46:00Z")).elongationDeg < 1.6)
        assertTrue(MoonClock.at(0.0, 180.0, ms("2026-03-03T11:34:00Z")).elongationDeg > 178.4)
    }

    @Test
    fun `the quarters are a quarter of the circle from the sun`() {
        for (quarter in listOf(1_736_207_760_000L, 1_737_491_460_000L)) assertEquals(90.0, MoonClock.at(0.0, 0.0, quarter).elongationDeg, 1.2)
    }

    @Test
    fun `it goes round ahead of the sun, a quarter at a time`() {
        // Published instants of January 2025: first quarter, full moon, last quarter and the new moon of the 29th.
        assertEquals(90.0, MoonClock.aheadOfSunDeg(1_736_207_760_000L), 0.5)
        assertEquals(180.0, MoonClock.aheadOfSunDeg(1_736_807_220_000L), 0.5)
        assertEquals(270.0, MoonClock.aheadOfSunDeg(1_737_491_460_000L), 0.5)
        assertEquals(0.0, (MoonClock.aheadOfSunDeg(1_738_154_160_000L) + 180).mod(360.0) - 180, 0.5)
    }

    @Test
    fun `the first quarter is lit on the right in the north and on the left in the south`() {
        // 2026-05-23, the evening of the first quarter, high in the sky of both.
        val london = MoonClock.at(51.5, -0.1, ms("2026-05-23T19:30:00Z"))
        val buenosAires = MoonClock.at(-34.6, -58.4, ms("2026-05-23T21:30:00Z"))
        assertTrue("$london", london.elevationDeg > 20 && (london.litDeg < 60 || london.litDeg > 300))
        assertTrue("$buenosAires", buenosAires.elevationDeg > 20 && buenosAires.litDeg in 120.0..240.0)
    }

    @Test
    fun `the evening crescent of the tropics lies on its back`() {
        // Two days after the new moon of 2026-03-19, over Belem just after the sunset: the light is under it.
        val moon = MoonClock.at(-1.4, -48.5, ms("2026-03-20T21:45:00Z"))
        assertTrue("$moon", moon.elevationDeg > 0 && moon.elongationDeg in 12.0..30.0 && abs(moon.litDeg - 270) < 45)
    }
}
