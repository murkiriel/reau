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

/** What the screen calls today, or next, goes by the date and hour at the forecast's place, not by the start of a forecast that may be old. */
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
    fun `sunrise and sunset come from today's entry, and from none without it`() {
        assertEquals("2026-12-24", forecast(0).today(utc("2026-12-24T12:00"))?.dateIso)
        assertEquals("2026-12-25", forecast(0).today(utc("2026-12-25T12:00"))?.dateIso)
        assertNull(forecast(0).today(utc("2026-12-26T12:00")))
    }

    @Test
    fun `the days start today at the place, and a fresh forecast keeps them all`() {
        fun dates(offset: Int, at: String) = forecast(offset).daysFromToday(utc(at)).map { it.dateIso }
        assertEquals(listOf("2026-12-24", "2026-12-25"), dates(0, "2026-12-24T12:00"))
        assertEquals(listOf("2026-12-25"), dates(0, "2026-12-25T00:00"))
        assertEquals(listOf("2026-12-25"), dates(5 * 3600 + 1800, "2026-12-24T18:30"))
        assertEquals(listOf("2026-12-24", "2026-12-25"), dates(-3 * 3600, "2026-12-25T02:59"))
        assertEquals(emptyList<String>(), dates(0, "2026-12-26T00:00"))
    }

    private fun hour(time: String) = HourlyWeather(timeIso = time, temperatureC = 20.0, precipitationProbabilityPercent = null, weatherCode = null, uvIndex = null)

    @Test
    fun `the next hours start at the place's hour, not the phone's`() {
        val times = listOf("2026-12-24T11:00", "2026-12-24T12:00", "2026-12-24T13:00", "not a time", "2026-12-24T18:00")
        fun next(offset: Int?, at: String) = forecast(offset).copy(hourly = times.map(::hour)).hoursFromNow(utc(at)).map { it.timeIso }
        // The phone is on UTC: the place at UTC+5:30 is at 17:59, and at UTC-3 at 09:29.
        assertEquals(listOf("2026-12-24T18:00"), next(5 * 3600 + 1800, "2026-12-24T12:29"))
        assertEquals(times - "not a time", next(-3 * 3600, "2026-12-24T12:29"))
        // The hour under way stays.
        assertEquals(listOf("2026-12-24T12:00", "2026-12-24T13:00", "2026-12-24T18:00"), next(0, "2026-12-24T12:59"))
        assertEquals(listOf("2026-12-24T12:00", "2026-12-24T13:00", "2026-12-24T18:00"), next(null, "2026-12-24T12:00"))
        assertEquals(emptyList<String>(), next(0, "2026-12-25T00:00"))
    }

    @Test
    fun `the screen's blocks take today, the days from today and the hours from the place's now`() {
        val screen = File("src/main/java/com/reau/app/ui/WeatherScreen.kt").readText()
        assertTrue(screen.contains("SunMoonGroup(snapshot.forecast.today())"))
        assertTrue(screen.contains("HoursGroup(snapshot.forecast.hoursFromNow(), u)"))
        assertTrue(screen.contains("val days = snapshot.forecast.daysFromToday()"))
        assertTrue(screen.contains("DaysGroup(days, u)") && screen.contains("ChartGroup(days, u)"))
        assertTrue("with no day left the list shows no title", screen.contains("if (days.isEmpty()) return"))
        assertTrue("with less than two the chart shows no title", screen.contains("if (daily.size < 2) return"))
        assertTrue("with no hour left the hours show no title", screen.contains("if (hours.isEmpty()) return"))
    }

    @Test
    fun `the screen's UV row takes the value of today`() {
        val screen = File("src/main/java/com/reau/app/ui/WeatherScreen.kt").readText()
        assertTrue(screen.contains("UvGroup(snapshot.forecast.uvIndexMaxToday())"))
    }
}
