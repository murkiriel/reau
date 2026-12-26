package com.reau.app.card

import com.reau.app.service.DayNight
import com.reau.app.weather.AirQuality
import com.reau.app.weather.CurrentWeather
import com.reau.app.weather.HourlyWeather
import com.reau.app.weather.PointForecast
import com.reau.app.weather.WeatherCondition
import com.reau.app.weather.WeatherKeeper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/** What the weather puts on the default wallpaper ([RoadAir], [RoadLook]): the clouds, what falls and how hard, the wind, the rainbow, the dust, the heat and the frost, each only when the answer says so. */
class RoadAirTest {
    private val saoPaulo = DayNight.Place(-23.5, -46.6)
    private val zone = -3 * 3_600_000L

    private fun ms(local: String) = Instant.parse(local + "Z").toEpochMilli() - zone
    private val nine = ms("2026-12-23T07:40:00")
    private fun look(air: RoadAir, at: Long = nine) = RoadWallpaper.pick(saoPaulo, air, at, zone)

    private fun snapshot(code: Int? = 0, mm: Double? = 0.0, hours: Map<String, Double?> = emptyMap(), at: Long = nine, gusts: Double? = 60.0, aqi: Int? = 160) = WeatherKeeper.Snapshot(
        PointForecast(
            CurrentWeather(31.0, null, null, mm, code, 12.0, null, gusts, null, 40, null),
            hours.map { (time, rain) -> HourlyWeather(time, 20.0, null, null, null, rain) }, emptyList(), utcOffsetSeconds = -3 * 3600,
        ),
        at, aqi?.let { AirQuality(it, null, null, null) },
    )

    @Test
    fun `it is read from the weather REau has, the rain of a quarter as an hour's`() {
        assertEquals(RoadAir(WeatherCondition.RAIN, 31.0, 40, 60.0, 8.0, false, 160), RoadAir.of(snapshot(code = 61, mm = 2.0), nine))
        assertEquals("the wind when the gusts are not said", 12.0, RoadAir.of(snapshot(gusts = null), nine).gustsKmh!!, 0.0)
        assertNull(RoadAir.of(snapshot(aqi = null), nine).usAqi)
        assertEquals("none", RoadAir(), RoadAir.of(null, nine))
        assertEquals("too old", RoadAir(), RoadAir.of(snapshot(), nine + WeatherKeeper.USABLE_MS + 1))
    }

    @Test
    fun `the rain that just passed is the hour's before, with a dry sky now`() {
        // It is 7:40 there: the entry of 7:00 is the rain from 6 to 7, the one of 8:00 is still to end, the one of 6:00 is long gone.
        fun passed(hour: String, rain: Double?, code: Int = 1, mm: Double? = 0.0) = RoadAir.of(snapshot(code, mm, mapOf("2026-12-23T$hour" to rain)), nine).rainJustPassed
        assertTrue(passed("07:00", 0.3))
        assertFalse("a trace", passed("07:00", 0.2))
        assertFalse(passed("07:00", null))
        assertFalse(passed("08:00", 5.0))
        assertFalse(passed("06:00", 5.0))
        assertFalse("still raining", passed("07:00", 5.0, code = 61))
        assertFalse("still wet", passed("07:00", 5.0, mm = 0.1))
    }

    @Test
    fun `a dry sky has the clouds that are said`() {
        fun sky(percent: Int?, condition: WeatherCondition = WeatherCondition.PARTLY_CLOUDY) = RoadWallpaper.sky(RoadAir(condition, cloudPercent = percent))
        assertEquals(
            listOf(RoadSky.CLEAR, RoadSky.CLEAR, RoadSky.PARTLY, RoadSky.PARTLY, RoadSky.MOSTLY, RoadSky.MOSTLY, RoadSky.CLOUDY, RoadSky.CLOUDY),
            listOf(0, 24, 25, 59, 60, 87, 88, 100).map { sky(it) },
        )
        assertEquals(RoadSky.PARTLY, sky(null))
        for (falls in listOf(WeatherCondition.RAIN, WeatherCondition.DRIZZLE)) assertEquals(RoadSky.RAIN, sky(10, falls))
        assertEquals(RoadSky.FOG, sky(10, WeatherCondition.FOG))
        assertEquals("no weather at all", RoadSky.CLEAR, RoadWallpaper.sky(RoadAir()))
    }

    @Test
    fun `a sky with no cloud has none painted and the fog is only of the fog`() {
        fun clear(moment: RoadMoment, percent: Int?) = RoadWallpaper.versions(moment, RoadSky.CLEAR, null, RoadAir(cloudPercent = percent))
        assertEquals(listOf("2a-clear", "2c-clear"), clear(RoadMoment.MORNING, 9))
        assertEquals(listOf("2a-clear", "2b-clear", "2c-clear"), clear(RoadMoment.MORNING, 10))
        assertEquals(listOf("2a-clear", "2b-clear", "2c-clear"), clear(RoadMoment.MORNING, null))
        for (moment in RoadMoment.entries) for (sky in RoadSky.entries - RoadSky.FOG) assertTrue(RoadWallpaper.versions(moment, sky).none { it == "1b-clear" || it == "8c-clear" })
    }

    @Test
    fun `the heat on the asphalt is of a hot day`() {
        fun hot(degrees: Double?, sky: RoadSky = RoadSky.CLEAR) = "3c-${sky.key}" in RoadWallpaper.versions(RoadMoment.MIDDAY, sky, null, RoadAir(temperatureC = degrees))
        assertTrue(hot(30.0))
        assertFalse(hot(29.9))
        assertFalse(hot(null))
        assertFalse(hot(20.0, RoadSky.CLOUDY))
        assertTrue("the rain hides it", hot(20.0, RoadSky.RAIN))
    }

    @Test
    fun `what falls is as hard as it is said, else as the condition's name`() {
        fun amount(mm: Double?, condition: WeatherCondition = WeatherCondition.RAIN) = RoadAir(condition, fallMmPerHour = mm).amount
        assertEquals(listOf(FallAmount.LIGHT, FallAmount.LIGHT, FallAmount.STEADY, FallAmount.STEADY, FallAmount.HEAVY), listOf(0.4, 2.4, 2.5, 7.6, 7.7).map { amount(it) })
        assertEquals(FallAmount.STEADY, amount(null))
        assertEquals("rain with nothing measured", FallAmount.STEADY, amount(0.0))
        assertEquals(FallAmount.LIGHT, amount(null, WeatherCondition.DRIZZLE))
        assertEquals(listOf(FallAmount.LIGHT, FallAmount.STEADY, FallAmount.HEAVY), listOf(0.9, 1.0, 2.6).map { amount(it, WeatherCondition.SNOW) })
        assertEquals(RoadFall(snow = false, storm = true, FallAmount.STEADY, 0), look(RoadAir(WeatherCondition.THUNDERSTORM, fallMmPerHour = 0.5)).fall)
        assertEquals(RoadFall(snow = true, storm = false, FallAmount.HEAVY, 2), look(RoadAir(WeatherCondition.SNOW, gustsKmh = 70.0, fallMmPerHour = 5.0)).fall)
        assertEquals(RoadFall(snow = false, storm = false, FallAmount.HEAVY, 1), look(RoadAir(WeatherCondition.RAIN, gustsKmh = 40.0, fallMmPerHour = 9.0)).fall)
        for (dry in listOf(WeatherCondition.CLEAR, WeatherCondition.CLOUDY, WeatherCondition.FOG)) assertNull(look(RoadAir(dry, fallMmPerHour = 0.0)).fall)
    }

    @Test
    fun `the wind and the dust go by the levels the dash warns with`() {
        assertEquals(listOf(0, 0, 1, 1, 2), listOf(null, 39.9, 40.0, 54.9, 55.0).map { RoadAir(gustsKmh = it).wind })
        assertEquals(listOf(0, 0, 1, 1, 2, 2, 3), listOf(null, 100, 101, 150, 151, 200, 201).map { RoadAir(usAqi = it).haze })
        assertEquals(2, look(RoadAir(WeatherCondition.CLEAR, usAqi = 180)).haze)
        for (hidden in listOf(WeatherCondition.RAIN, WeatherCondition.FOG, WeatherCondition.SNOW)) assertEquals(0, look(RoadAir(hidden, usAqi = 180)).haze)
    }

    @Test
    fun `the frost is of a freezing dry day`() {
        assertTrue(look(RoadAir(WeatherCondition.CLEAR, temperatureC = 1.0)).frost)
        assertTrue(look(RoadAir(WeatherCondition.FOG, temperatureC = -4.0)).frost)
        assertFalse(look(RoadAir(WeatherCondition.CLEAR, temperatureC = 1.1)).frost)
        assertFalse(look(RoadAir(WeatherCondition.CLEAR)).frost)
        assertFalse("the snow has its own white", look(RoadAir(WeatherCondition.SNOW, temperatureC = -4.0)).frost)
    }

    @Test
    fun `the rainbow is across from a sun that is up and not high, in a sky that opened`() {
        val after = RoadAir(WeatherCondition.PARTLY_CLOUDY, cloudPercent = 40, rainJustPassed = true)
        assertEquals(RoadLook("2b-clear", rainbow = true), look(after))
        assertEquals("2b-mostly", look(after.copy(cloudPercent = 70)).picture)
        assertEquals("4c-clear", look(after, ms("2026-12-23T17:00:00")).picture)
        assertEquals("the low sun of the end of the afternoon", RoadLook("4c-clear", rainbow = true), look(after, ms("2026-12-23T18:20:00")))
        assertFalse("still covered", look(after.copy(cloudPercent = 95)).rainbow)
        assertFalse("no rain before", look(after.copy(rainJustPassed = false)).rainbow)
        assertFalse("the sun is too high", look(after, ms("2026-12-23T12:00:00")).rainbow)
        assertFalse("night", look(after, ms("2026-12-23T22:00:00")).rainbow)
    }

    @Test
    fun `with no place there is only the original, whatever the air`() {
        val all = RoadAir(WeatherCondition.CLEAR, -5.0, 0, 90.0, 9.0, true, 300)
        assertEquals(RoadLook(RoadWallpaper.ORIGINAL), RoadWallpaper.pick(null, all, nine, zone))
    }
}
