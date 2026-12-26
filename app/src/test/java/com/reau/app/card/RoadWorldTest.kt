package com.reau.app.card

import com.reau.app.data.MoonClock
import com.reau.app.data.SolarClock
import com.reau.app.service.DayNight
import com.reau.app.weather.WeatherCondition
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

/** The default wallpaper over the whole Earth and the whole year: the picture shown always has the light, the sun and the moon of the sky there is ([RoadWallpaper]). */
class RoadWorldTest {
    private val latitudes = listOf(-78.0, -55.0, -33.5, -10.0, 0.0, 28.6, 51.5, 60.0, 69.6)
    private val skies = listOf(
        RoadAir(WeatherCondition.CLEAR, 15.0, 0), RoadAir(WeatherCondition.PARTLY_CLOUDY, 32.0, 45), RoadAir(WeatherCondition.CLOUDY, 15.0, 75), RoadAir(WeatherCondition.FOG), RoadAir(),
        RoadAir(WeatherCondition.CLOUDY, 15.0, 100), RoadAir(WeatherCondition.RAIN), RoadAir(WeatherCondition.THUNDERSTORM), RoadAir(WeatherCondition.SNOW),
    )

    private fun check(condition: Boolean, what: () -> String) { if (!condition) throw AssertionError(what()) }

    @Test
    fun `everywhere, all the year, the picture is of the sky there is`() {
        val shown = HashSet<String>()
        for (lat in latitudes) for (month in 1..12) for (step in 0 until 144) {
            val place = DayNight.Place(lat, 20.0)
            // Days apart in the moon's month too.
            val at = LocalDate.of(2027, month, 1 + (month * 7) % 28).atStartOfDay().toEpochSecond(ZoneOffset.UTC) * 1000 + step * 600_000L
            val sun = SolarClock.elevationDeg(lat, 20.0, at)
            val moon = MoonClock.at(lat, 20.0, at)
            for ((i, air) in skies.withIndex()) {
                val look = RoadWallpaper.pick(place, air, at, 0L)
                val said = { "$look at $lat, month $month, step $step: sun %.1f, moon $moon".format(sun) }
                shown += look.picture
                val version = look.picture.substringBefore('-')
                // The light: a day's picture with the sun up, a night's with it well down, the twilight's between.
                when (version[0]) {
                    '1' -> check(sun in -12.0..8.0, said)
                    '2', '4' -> check(sun in 8.0..45.0, said)
                    '3' -> check(sun >= 30.0, said)
                    '5' -> check(sun in -0.8..8.0, said)
                    '6' -> check(sun in -12.0..-0.8, said)
                    else -> check(sun < -12.0, said)
                }
                if (version == "1a" || version == "1b") check(sun >= -0.8, said)
                if (version == "1d") check(sun <= -0.8, said)
                if (i <= 4) {
                    // The moon: none drawn or painted under the horizon, and the painted ones only full.
                    if (look.moon != null || version == "7a" || version == "8c") check(moon.elevationDeg > 0, said)
                    if (version == "7a" || version == "8c") check(moon.elongationDeg > 158, said)
                    if (version == "7a") check(moon.elevationDeg < 30, said)
                    if (sun < -12 && moon.elevationDeg > 0 && moon.elongationDeg > 20) check(look.moon != null || version == "7a" || version == "8c", said)
                } else check(look.moon == null, said)
            }
        }
        val versions = RoadMoment.entries.flatMap { m -> RoadSky.entries.flatMap { RoadWallpaper.versions(m, it) } }.map { it.substringBefore('-') }.toSet()
        assertEquals("every version has its turn somewhere", versions, shown.map { it.substringBefore('-') }.toSet())
    }
}
