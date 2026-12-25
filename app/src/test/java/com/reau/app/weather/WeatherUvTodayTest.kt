package com.reau.app.weather

import java.io.File
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.util.TimeZone
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** "UV today" is the entry of the date it is at the forecast's place, not the first day of a forecast that may be old. */
class WeatherUvTodayTest {
    private val phoneZone = TimeZone.getDefault()

    @Before
    fun setPhoneZone() = TimeZone.setDefault(TimeZone.getTimeZone("UTC"))

    @After
    fun restorePhoneZone() = TimeZone.setDefault(phoneZone)

    private fun day(date: String, uv: Double) = DailyWeather(
        dateIso = date, tempMaxC = 30.0, tempMinC = 20.0, precipitationProbabilityMaxPercent = null, uvIndexMax = uv,
        sunriseIso = null, sunsetIso = null, daylightDurationSec = null, windSpeedMaxKmh = null, windGustsMaxKmh = null, weatherCode = null,
    )

    private fun forecast(offset: Int?) = PointForecast(
        current = null, hourly = emptyList(), daily = listOf(day("2026-12-24", 4.0), day("2026-12-25", 9.0)), utcOffsetSeconds = offset,
    )

    private fun utc(iso: String) = LocalDateTime.parse(iso).toEpochSecond(ZoneOffset.UTC) * 1000

    @Test
    fun `a fresh forecast gives its first day`() {
        assertEquals(4.0, forecast(0).uvIndexMaxToday(utc("2026-12-24T12:00"))!!, 0.0)
    }

    @Test
    fun `a forecast read yesterday gives today's entry, not yesterday's`() {
        assertEquals(9.0, forecast(0).uvIndexMaxToday(utc("2026-12-25T12:00"))!!, 0.0)
    }

    @Test
    fun `a forecast without today gives no UV`() {
        assertNull(forecast(0).uvIndexMaxToday(utc("2026-12-26T12:00")))
    }

    @Test
    fun `the date turns at the place's midnight, not the phone's`() {
        // UTC+5:30: the place is at 00:00 of the 25th while the phone (UTC here) is still on the 24th.
        val east = forecast(5 * 3600 + 1800)
        assertEquals(4.0, east.uvIndexMaxToday(utc("2026-12-24T18:29"))!!, 0.0)
        assertEquals(9.0, east.uvIndexMaxToday(utc("2026-12-24T18:30"))!!, 0.0)
        // UTC-3: the phone is on the 25th and the place still on the 24th.
        val west = forecast(-3 * 3600)
        assertEquals(4.0, west.uvIndexMaxToday(utc("2026-12-25T02:59"))!!, 0.0)
        assertEquals(9.0, west.uvIndexMaxToday(utc("2026-12-25T03:00"))!!, 0.0)
    }

    @Test
    fun `with no offset in the answer the phone's own zone says the date`() {
        assertEquals(9.0, forecast(null).uvIndexMaxToday(utc("2026-12-25T00:00"))!!, 0.0)
    }

    @Test
    fun `the screen's UV row takes the value of today`() {
        val screen = File("src/main/java/com/reau/app/ui/WeatherScreen.kt").readText()
        assertTrue(screen.contains("UvGroup(snapshot.forecast.uvIndexMaxToday())"))
    }
}
