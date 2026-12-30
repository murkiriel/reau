package com.reau.app.weather

import com.reau.app.service.DayNight
import java.time.LocalDateTime
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What the dash's info ring says: the pages the forecast gives rise to, their urgency, their words and the order they take turns in.
 * The place's clock is 2026-10-26 12:07 (offset 0), so the quarter ending 12:00 is the one just past and the next ends at 12:15.
 */
class InfoRingTest {
    private val words = RingWords(
        "em", "min", "até", "chovendo", "sem chuva", "trovoada", "UV", "IQAr",
        skyClear = "limpo", skyPartly = "nuvens", skyCloudy = "nublado", skyFog = "neblina", skyDrizzle = "garoa", skyRain = "chuva", skySnow = "neve",
    )
    private val now = LocalDateTime.parse("2026-10-26T12:07")
    private val nowMs = now.toEpochSecond(ZoneOffset.UTC) * 1000

    private fun current(code: Int? = 1, gusts: Double? = null, wind: Double? = 8.0, isDay: Boolean? = true, rainMm: Double? = 0.0) = CurrentWeather(
        24.0, null, null, rainMm, code, wind, null, gusts, null, null, isDay, timeIso = "2026-10-26T12:00",
    )

    /** A quarter ending at [end] (e.g. "12:15") that had [mm] of rain, with [code] and [gust]. */
    private fun q(end: String, mm: Double = 0.0, code: Int? = null, gust: Double? = null) = MinutelyWeather("2026-10-26T$end", mm, code, gust)

    private val dry = listOf(q("12:00"), q("12:15"), q("12:30"), q("12:45"), q("13:00"), q("13:15"), q("13:30"), q("13:45"))

    private fun day(sunrise: String? = null, sunset: String? = null, date: String = "2026-10-26") =
        DailyWeather(date, 31.0, 22.0, null, null, sunrise, sunset, null, null, null, null)

    private fun forecast(
        minutely: List<MinutelyWeather> = dry,
        current: CurrentWeather? = current(),
        hourly: List<HourlyWeather> = emptyList(),
        daily: List<DailyWeather> = listOf(day()),
        offset: Int? = 0,
    ) = PointForecast(current, hourly, daily, minutely, offset)

    private fun pages(
        f: PointForecast = forecast(),
        air: AirQuality? = null,
        real: Boolean = true,
        units: WeatherUnits = WeatherUnits(),
    ) = InfoRing.pages(f, air, now, real, units, words)

    private fun kinds(p: List<RingPage>) = p.map { it.kind }

    private fun line(page: RingPage) = page.line.joinToString(" ") { it.text }

    private fun page(kind: RingKind, p: List<RingPage>) = p.first { it.kind == kind }

    private fun hour(at: String, uv: Double? = null, probability: Int? = null) =
        HourlyWeather("2026-10-26T$at", 25.0, probability, null, uv)

    // The rain.

    @Test
    fun `a dry day says the sky with no rain and the day's temperatures`() {
        val p = pages()
        assertEquals(listOf(RingKind.SKY, RingKind.TEMPS), kinds(p))
        assertEquals(RingIcon.PARTLY_CLOUDY, p[0].icon)
        assertEquals("sem chuva", line(p[0]))
        assertEquals(RingIcon.THERMOMETER, p[1].icon)
        assertEquals("31/22°", line(p[1]))
        assertEquals(listOf(4, 4), p.map { it.level })
    }

    @Test
    fun `rain on the way within half an hour is level one, with the minutes of the earliest it can start`() {
        val p = pages(forecast(minutely = dry.map { if (it.timeIso.endsWith("12:45")) q("12:45", 0.4) else it }))
        val rain = page(RingKind.RAIN_SOON, p)
        assertEquals(1, rain.level)
        assertEquals(RingTone.RAIN, rain.tone)
        assertEquals(RingIcon.RAIN, rain.icon)
        // The quarter ending 12:45 began at 12:30: 23 minutes from 12:07.
        assertEquals("em 23 min", line(rain))
        assertEquals(listOf(false, true, false), rain.line.map { it.big })
    }

    @Test
    fun `rain between half an hour and an hour away is level two`() {
        val p = pages(forecast(minutely = dry.map { if (it.timeIso.endsWith("13:15")) q("13:15", 0.4) else it }))
        val rain = page(RingKind.RAIN_SOON, p)
        assertEquals(2, rain.level)
        assertEquals("em 53 min", line(rain))
    }

    @Test
    fun `rain more than an hour away is not said`() {
        val p = pages(forecast(minutely = dry.map { if (it.timeIso.endsWith("13:45")) q("13:45", 0.4) else it }))
        assertNull(p.firstOrNull { it.kind == RingKind.RAIN_SOON })
        assertEquals("sem chuva", line(page(RingKind.SKY, p)))
    }

    /** The rain page's kind and line with [minutely] at [time] of the day, or "none". */
    private fun rainAt(time: String, minutely: List<MinutelyWeather>, current: CurrentWeather = current()): String =
        InfoRing.pages(forecast(minutely = minutely, current = current), null, LocalDateTime.parse("2026-10-26T$time"), true, WeatherUnits(), words)
            .firstOrNull { it.kind == RingKind.RAIN_NOW || it.kind == RingKind.RAIN_SOON }?.let { "${it.kind} ${line(it)}" } ?: "none"

    private fun wetAt(vararg ends: String) = dry.map { if (it.timeIso.substringAfter('T') in ends) q(it.timeIso.substringAfter('T'), 0.4) else it }

    @Test
    fun `the quarter that holds the present moment counts as now, with a quarter already past in the answer`() {
        val p = pages(forecast(minutely = wetAt("12:15")))
        // It rains now and the quarter ending 12:30 is dry: it stops at 12:15, 8 minutes from 12:07.
        assertEquals("até 8 min", line(page(RingKind.RAIN_NOW, p)))
        assertNull(p.firstOrNull { it.kind == RingKind.RAIN_SOON })
        assertEquals("chovendo", line(page(RingKind.RAIN_NOW, pages(forecast(minutely = wetAt("12:15", "12:30", "12:45", "13:00", "13:15", "13:30", "13:45"))))))
    }

    @Test
    fun `a quarter counts as now from its start up to just before its end`() {
        val rain = wetAt("12:15")
        assertEquals("RAIN_SOON em 1 min", rainAt("11:59", rain))
        assertEquals("RAIN_NOW até 15 min", rainAt("12:00", rain))
        assertEquals("RAIN_NOW até 1 min", rainAt("12:14", rain))
        // At 12:15 it is the quarter just past: as before, it is said until half of the dry quarter now.
        assertEquals("RAIN_NOW até 8 min", rainAt("12:15", rain))
        assertEquals("none", rainAt("12:30", rain))
        assertEquals("none", rainAt("12:31", rain))
    }

    @Test
    fun `rain that has ended does not come back`() {
        assertEquals("none", rainAt("12:37", wetAt("12:00", "12:15")))
        assertEquals("none", rainAt("14:00", wetAt("13:00")))
        assertEquals("none", rainAt("12:07", emptyList()))
    }

    @Test
    fun `with every quarter gone the last one does not say it rains, and the sky does not say dry`() {
        val wet = dry.map { q(it.timeIso.substringAfter('T'), 0.5) }
        // The last quarter ended 13:45: not the quarter, nor the reading of 12:00, is of 14:00.
        for (mm in listOf(0.0, 0.5)) {
            assertEquals("none", rainAt("14:00", wet, current(rainMm = mm)))
            assertEquals("none", rainAt("13:45", wet, current(rainMm = mm)))
        }
        val gone = InfoRing.pages(forecast(), null, LocalDateTime.parse("2026-10-26T14:00"), true, WeatherUnits(), words)
        assertEquals("nuvens", line(page(RingKind.SKY, gone)))
    }

    @Test
    fun `a dry reading as new as the wet quarter just past ends its rain, an older or a wet one does not`() {
        val past = wetAt("12:00")
        assertEquals("none", rainAt("12:07", past, current(rainMm = 0.0)))
        assertEquals("RAIN_NOW até 4 min", rainAt("12:07", past, current(rainMm = 0.4)))
        assertEquals("the code says rain", "RAIN_NOW até 4 min", rainAt("12:07", past, current(code = 61, rainMm = 0.0)))
        assertEquals("no amount said", "RAIN_NOW até 4 min", rainAt("12:07", past, current(rainMm = null)))
        assertEquals("a reading of before the quarter ended", "RAIN_NOW até 8 min", rainAt("12:15", wetAt("12:15"), current(rainMm = 0.0)))
    }

    @Test
    fun `a first quarter that has not begun is not now, it is rain to come`() {
        val later = listOf(q("12:45", 0.4), q("13:00", 0.4))
        assertEquals("RAIN_SOON em 23 min", rainAt("12:07", later))
    }

    @Test
    fun `the quarter now is taken on the place's clock, whatever its offset`() {
        for (offset in listOf(-10_800, 19_800)) {
            val at = (now.toEpochSecond(ZoneOffset.ofTotalSeconds(offset))) * 1000
            val f = forecast(minutely = wetAt("12:15"), offset = offset)
            val local = InfoRing.localNow(WeatherKeeper.Snapshot(f, at), at, 0L)!!
            assertEquals(now, local)
            assertEquals("RAIN_NOW(RAIN) until 8 min", InfoRing.rainPageLine(f, local, true))
        }
    }

    @Test
    fun `the rain of the quarter now gives the icon, not the dry one before it`() {
        val p = pages(forecast(minutely = dry.map { if (it.timeIso.endsWith("12:15")) q("12:15", 2.5) else it }))
        assertEquals(RingIcon.HEAVY_RAIN, page(RingKind.RAIN_NOW, p).icon)
    }

    @Test
    fun `where the quarters are only spread, the quarter now rains only if the hour is likely`() {
        val wet = wetAt("12:15")
        val unlikely = pages(forecast(minutely = wet, hourly = listOf(hour("12:00", probability = 10))), real = false)
        assertNull(unlikely.firstOrNull { it.kind == RingKind.RAIN_NOW || it.kind == RingKind.RAIN_SOON })
        val likely = pages(forecast(minutely = wet, hourly = listOf(hour("12:00", probability = 60))), real = false)
        assertEquals("até ~10 min", line(page(RingKind.RAIN_NOW, likely)))
    }

    @Test
    fun `rain falling now says until when it stops, or just that it rains`() {
        val stops = pages(forecast(minutely = dry.map { if (it.timeIso.endsWith("12:00")) q("12:00", 0.5) else it }, current = current(rainMm = 0.5)))
        val now = page(RingKind.RAIN_NOW, stops)
        assertEquals(2, now.level)
        assertEquals("até 4 min", line(now))
        val goesOn = pages(forecast(minutely = dry.map { q(it.timeIso.substringAfter('T'), 0.5) }))
        assertEquals("chovendo", line(page(RingKind.RAIN_NOW, goesOn)))
    }

    @Test
    fun `the ring says the rain and the minutes only, never how hard it falls`() {
        // 3.5 mm in each quarter is 14 mm/h with no end in sight; 2 mm in the first wet quarter ahead is 8 mm/h: neither is written on the ring.
        val goesOn = pages(forecast(minutely = dry.map { q(it.timeIso.substringAfter('T'), 3.5) }))
        val soon = pages(forecast(minutely = dry.map { if (it.timeIso.endsWith("12:45")) q("12:45", 0.4) else if (it.timeIso.endsWith("13:00")) q("13:00", 2.0) else it }))
        assertEquals("chovendo", line(page(RingKind.RAIN_NOW, goesOn)))
        for (p in listOf(page(RingKind.RAIN_NOW, goesOn), page(RingKind.RAIN_SOON, soon))) {
            val written = line(p) + " " + p.extra.joinToString(" ")
            assertFalse("${p.kind}: $written", written.contains("mm") || written.contains("14") || written.contains("8"))
        }
        val stops = forecast(minutely = dry.map { if (it.timeIso.endsWith("12:00")) q("12:00", 3.5) else it }, current = current(rainMm = 3.5))
        assertEquals("with minutes it is as before", "até 4 min", line(page(RingKind.RAIN_NOW, pages(stops))))
    }

    @Test
    fun `a day with rain going on or coming has no sky page saying dry`() {
        val p = pages(forecast(minutely = dry.map { q(it.timeIso.substringAfter('T'), 0.5) }, current = current(code = 61)))
        assertEquals("rain on the sky card is said in a word, never a bare icon", "chuva", line(page(RingKind.SKY, p)))
        assertEquals(RingIcon.RAIN, page(RingKind.SKY, p).icon)
    }

    @Test
    fun `the sky card always has a word, rain due and a cloudy sky, each icon its own word, and a dry sky keeps saying so`() {
        // Rain due within the hour and a cloudy sky now: the card the rider saw as a bare cloud.
        val due = pages(forecast(minutely = listOf(q("12:15"), q("12:30"), q("12:45", 0.6), q("13:00", 0.6), q("13:15", 0.6)), current = current(code = 3)))
        assertTrue(RingKind.RAIN_SOON in kinds(due))
        assertEquals("nublado", line(page(RingKind.SKY, due)))
        val byCode = mapOf(0 to "limpo", 2 to "nuvens", 3 to "nublado", 45 to "neblina", 51 to "garoa", 61 to "chuva", 71 to "neve", 95 to "trovoada")
        for ((code, word) in byCode) {
            // No quarters of an hour at all: nothing says it is dry, so the card says the sky.
            val sky = page(RingKind.SKY, pages(forecast(minutely = emptyList(), current = current(code = code))))
            assertEquals("code $code", word, line(sky))
        }
        assertEquals("a night's clear sky is a clear sky", "limpo", line(page(RingKind.SKY, pages(forecast(minutely = emptyList(), current = current(code = 0, isDay = false))))))
        assertEquals("a dry hour still says it is dry", "sem chuva", line(page(RingKind.SKY, pages(forecast(current = current(code = 3))))))
    }

    @Test
    fun `the rain's icon follows how hard and what kind it is`() {
        fun icon(mm: Double, code: Int? = null) =
            page(RingKind.RAIN_SOON, pages(forecast(minutely = dry.map { if (it.timeIso.endsWith("12:45")) q("12:45", mm, code) else it }))).icon
        assertEquals(RingIcon.RAIN, icon(0.4))
        // 2.5 mm in a quarter is 10 mm/h, over the 7.6 that is heavy.
        assertEquals(RingIcon.HEAVY_RAIN, icon(2.5))
        assertEquals(RingIcon.RAIN, icon(1.9))
        assertEquals(RingIcon.DRIZZLE, icon(0.2, code = 53))
        assertEquals(RingIcon.SNOW, icon(0.4, code = 73))
    }

    @Test
    fun `where the quarters are only the hourly forecast spread, rain counts only if the hour is likely and the minutes are rounded to tens`() {
        val wet = dry.map { if (it.timeIso.endsWith("12:45")) q("12:45", 0.4) else it }
        val unlikely = pages(forecast(minutely = wet, hourly = listOf(hour("12:00", probability = 10))), real = false)
        assertNull(unlikely.firstOrNull { it.kind == RingKind.RAIN_SOON })
        val likely = pages(forecast(minutely = wet, hourly = listOf(hour("12:00", probability = 60))), real = false)
        assertEquals("em ~20 min", line(page(RingKind.RAIN_SOON, likely)))
        val unsaid = pages(forecast(minutely = wet), real = false)
        assertNotNull("no probability in the answer: the rain is taken as it is", unsaid.firstOrNull { it.kind == RingKind.RAIN_SOON })
    }

    @Test
    fun `no quarters at all and a dry reading say nothing of rain`() {
        val p = pages(forecast(minutely = emptyList()))
        assertEquals(listOf(RingKind.SKY, RingKind.TEMPS), kinds(p))
        assertEquals("no 'dry' without the forecast that says it: the sky in a word instead", "nuvens", line(p[0]))
    }

    // The wind.

    @Test
    fun `the gust says its level at 40, 55 and 70 km per hour and nothing below`() {
        fun tone(g: Double) = InfoRing.windTone(g)
        assertNull(tone(39.9))
        assertEquals(RingTone.ATTENTION, tone(40.0))
        assertEquals(RingTone.ATTENTION, tone(54.9))
        assertEquals(RingTone.ALERT, tone(55.0))
        assertEquals(RingTone.DANGER, tone(70.0))
    }

    @Test
    fun `wind pages say the gust with its level, danger and alert first and attention with the rest`() {
        fun wind(g: Double) = pages(forecast(current = current(gusts = g)))
        assertNull(wind(39.0).firstOrNull { it.kind in setOf(RingKind.WIND_ATTENTION, RingKind.WIND_ALERT, RingKind.WIND_DANGER) })
        val attention = page(RingKind.WIND_ATTENTION, wind(45.4))
        assertEquals(2, attention.level)
        assertEquals(RingTone.ATTENTION, attention.tone)
        assertEquals("45 km/h", line(attention))
        assertEquals(1, page(RingKind.WIND_ALERT, wind(60.0)).level)
        val danger = wind(81.0)
        assertEquals(RingKind.WIND_DANGER, danger.first().kind)
        assertEquals(RingTone.DANGER, danger.first().tone)
        assertEquals(RingIcon.WIND, danger.first().icon)
    }

    @Test
    fun `the strongest gust of the next hour counts, a later one does not, and with no gust said the steady wind does`() {
        val soon = dry.map { if (it.timeIso.endsWith("12:45")) q("12:45", gust = 62.0) else it }
        assertEquals("62 km/h", line(page(RingKind.WIND_ALERT, pages(forecast(minutely = soon)))))
        val late = dry.map { if (it.timeIso.endsWith("13:45")) q("13:45", gust = 90.0) else it }
        assertNull(pages(forecast(minutely = late)).firstOrNull { it.kind == RingKind.WIND_DANGER })
        val steady = pages(forecast(current = current(gusts = null, wind = 43.0)))
        assertEquals("43 km/h", line(page(RingKind.WIND_ATTENTION, steady)))
    }

    @Test
    fun `the wind is written in miles per hour for a dash that counts in miles`() {
        val p = pages(forecast(current = current(gusts = 66.0)), units = WeatherUnits(miles = true))
        assertEquals("41 mph", line(page(RingKind.WIND_ALERT, p)))
        assertEquals(listOf(true, false), page(RingKind.WIND_ALERT, p).line.map { it.big })
    }

    // Storms.

    @Test
    fun `a storm now is level one danger with its word, one within the hour says the minutes`() {
        val now = page(RingKind.THUNDER, pages(forecast(current = current(code = 95))))
        assertEquals(1, now.level)
        assertEquals(RingTone.DANGER, now.tone)
        assertEquals(RingIcon.THUNDER, now.icon)
        assertEquals("trovoada", line(now))
        val soon = pages(forecast(minutely = dry.map { if (it.timeIso.endsWith("12:45")) q("12:45", code = 96) else it }))
        assertEquals("em 38 min", line(page(RingKind.THUNDER, soon)))
        val far = pages(forecast(minutely = dry.map { if (it.timeIso.endsWith("13:45")) q("13:45", code = 99) else it }))
        assertNull(far.firstOrNull { it.kind == RingKind.THUNDER })
    }

    @Test
    fun `a storm in the quarter that holds the present moment is now, as the rain page says of its rain`() {
        fun at(time: String) = InfoRing.pages(
            forecast(minutely = dry.map { if (it.timeIso.endsWith("12:30")) q("12:30", 0.4, code = 95) else it }),
            null, LocalDateTime.parse("2026-10-26T$time"), true, WeatherUnits(), words,
        )
        assertEquals("em 16 min", line(page(RingKind.THUNDER, at("12:14"))))
        for (time in listOf("12:15", "12:20", "12:29")) {
            assertEquals(time, "trovoada", line(page(RingKind.THUNDER, at(time))))
            assertNotNull(time, at(time).firstOrNull { it.kind == RingKind.RAIN_NOW })
        }
    }

    @Test
    fun `with every quarter gone neither the last one nor the older reading says a storm is on`() {
        val stormy = dry.map { q(it.timeIso.substringAfter('T'), code = 95) }
        for (time in listOf("13:45", "14:00")) {
            val p = InfoRing.pages(forecast(minutely = stormy, current = current(code = 95)), null, LocalDateTime.parse("2026-10-26T$time"), true, WeatherUnits(), words)
            assertNull(time, p.firstOrNull { it.kind == RingKind.THUNDER })
        }
    }

    @Test
    fun `a dry reading as new as the quarter just past ends its storm, an older one does not`() {
        fun said(end: String, time: String, current: CurrentWeather) = InfoRing.pages(
            forecast(minutely = dry.map { if (it.timeIso.endsWith(end)) q(end, code = 95) else it }, current = current),
            null, LocalDateTime.parse("2026-10-26T$time"), true, WeatherUnits(), words,
        ).firstOrNull { it.kind == RingKind.THUNDER }?.let(::line)
        assertNull(said("12:00", "12:07", current()))
        assertEquals("trovoada", said("12:00", "12:07", current(rainMm = null)))
        assertEquals("a reading of before the quarter ended", "trovoada", said("12:15", "12:20", current()))
    }

    @Test
    fun `with no quarter at all a reading marked old says neither rain nor storm now`() {
        fun now(code: Int, mm: Double, age: Long) = InfoRing.titlePages(
            WeatherKeeper.Snapshot(forecast(minutely = emptyList(), current = current(code = code, rainMm = mm)), nowMs - age, air = null),
            nowMs, 0L, DayNight.Place(-23.5, -46.6), WeatherUnits(), words,
        ).map { it.kind }.filter { it == RingKind.RAIN_NOW || it == RingKind.THUNDER }
        val halfHour = 30 * 60_000L
        assertEquals(listOf(RingKind.RAIN_NOW), now(61, 0.5, halfHour))
        assertEquals(emptyList<RingKind>(), now(61, 0.5, halfHour + 1))
        assertEquals(listOf(RingKind.THUNDER), now(95, 0.0, halfHour))
        assertEquals(emptyList<RingKind>(), now(95, 0.0, halfHour + 1))
    }

    // UV and air.

    @Test
    fun `the UV of this hour is said from 6, with the colour of its band`() {
        fun uv(v: Double) = pages(forecast(hourly = listOf(hour("12:00", uv = v)))).firstOrNull { it.kind == RingKind.UV }
        assertNull(uv(5.9))
        assertEquals(RingTone.UV_HIGH, uv(6.0)?.tone)
        assertEquals("UV 7", line(uv(7.4)!!))
        assertEquals(RingTone.UV_VERY_HIGH, uv(8.2)?.tone)
        assertEquals(RingTone.UV_EXTREME, uv(11.0)?.tone)
        assertEquals(3, uv(7.0)?.level)
        assertEquals(RingIcon.UV, uv(7.0)?.icon)
    }

    @Test
    fun `the UV of another hour does not count`() {
        assertNull(pages(forecast(hourly = listOf(hour("13:00", uv = 9.0)))).firstOrNull { it.kind == RingKind.UV })
    }

    @Test
    fun `the air is said above 100 with the colour of its band`() {
        fun air(aqi: Int?) = pages(air = aqi?.let { AirQuality(it, null, null, null) }).firstOrNull { it.kind == RingKind.AIR }
        assertNull(air(null))
        assertNull(air(100))
        assertEquals(RingTone.AIR_SENSITIVE, air(101)?.tone)
        assertEquals(RingTone.AIR_UNHEALTHY, air(160)?.tone)
        assertEquals(RingTone.AIR_VERY_UNHEALTHY, air(250)?.tone)
        assertEquals(RingTone.AIR_HAZARDOUS, air(350)?.tone)
        assertEquals("IQAr 160", line(air(160)!!))
        assertEquals(3, air(160)?.level)
    }

    // The sun.

    @Test
    fun `the sunset is said in the last hour only`() {
        fun sun(set: String) = pages(forecast(daily = listOf(day(sunset = "2026-10-26T$set")))).firstOrNull { it.kind == RingKind.SUN }
        val near = sun("12:49")
        assertEquals(RingIcon.SUNSET, near?.icon)
        assertEquals("em 42 min", line(near!!))
        assertEquals(2, near.level)
        assertEquals(RingIcon.SUNSET, sun("13:07")?.icon)
        assertNull("61 minutes", sun("13:08"))
        assertNull("it already set", sun("12:00"))
    }

    @Test
    fun `the next sunrise is said in the last hour, even if it is tomorrow's`() {
        val daily = listOf(day(sunrise = "2026-10-26T05:40", sunset = "2026-10-26T18:30"), day(sunrise = "2026-10-27T05:39", date = "2026-10-27"))
        val at = LocalDateTime.parse("2026-10-27T04:50")
        val p = InfoRing.pages(forecast(daily = daily, minutely = emptyList()), null, at, true, WeatherUnits(), words)
        val sun = page(RingKind.SUN, p)
        assertEquals(RingIcon.SUNRISE, sun.icon)
        assertEquals("em 49 min", line(sun))
    }

    // The sky and the temperatures.

    @Test
    fun `the sky page has a night's moon and the temperatures follow the dash's unit`() {
        val night = pages(forecast(current = current(code = 0, isDay = false)))
        assertEquals(RingIcon.CLEAR_NIGHT, page(RingKind.SKY, night).icon)
        assertEquals(RingIcon.PARTLY_CLOUDY_NIGHT, page(RingKind.SKY, pages(forecast(current = current(code = 2, isDay = false)))).icon)
        assertEquals(RingIcon.CLEAR, page(RingKind.SKY, pages(forecast(current = current(code = 0)))).icon)
        assertEquals(RingIcon.CLOUDY, page(RingKind.SKY, pages(forecast(current = current(code = 3)))).icon)
        assertEquals(RingIcon.FOG, page(RingKind.SKY, pages(forecast(current = current(code = 45)))).icon)
        assertEquals("88/72°", line(page(RingKind.TEMPS, pages(units = WeatherUnits(fahrenheit = true)))))
    }

    @Test
    fun `a sky the table does not know is left out, and the temperatures are today's row or else the reading now`() {
        val p = pages(forecast(current = current(code = 123)))
        assertEquals(listOf(RingKind.TEMPS), kinds(p))
        val other = DailyWeather("2026-10-25", 40.0, 30.0, null, null, null, null, null, null, null, null)
        assertEquals("31/22°", line(page(RingKind.TEMPS, pages(forecast(daily = listOf(other, day()))))))
        val gone = page(RingKind.TEMPS, pages(forecast(daily = listOf(other))))
        assertEquals("another day's are never today's", "24°", line(gone))
        assertEquals(emptyList<String>(), gone.extra)
        for (offset in listOf(-43_200, 50_400)) {
            assertEquals("today at the place, offset $offset", "31/22°", line(page(RingKind.TEMPS, pages(forecast(daily = listOf(other, day()), offset = offset)))))
        }
        assertEquals("24°", line(page(RingKind.TEMPS, pages(forecast(daily = emptyList())))))
    }

    @Test
    fun `no current reading gives no page at all`() {
        assertTrue(pages(forecast(current = null)).isEmpty())
    }

    @Test
    fun `the pages come most urgent first`() {
        val p = pages(
            forecast(
                current = current(gusts = 75.0),
                minutely = dry.map { if (it.timeIso.endsWith("12:45")) q("12:45", 0.4, gust = 75.0) else it },
                hourly = listOf(hour("12:00", uv = 9.0)),
                daily = listOf(day(sunset = "2026-10-26T12:49")),
            ),
            air = AirQuality(180, null, null, null),
        )
        assertEquals(
            listOf(RingKind.WIND_DANGER, RingKind.RAIN_SOON, RingKind.SUN, RingKind.UV, RingKind.AIR, RingKind.SKY, RingKind.TEMPS),
            kinds(p),
        )
        assertEquals(listOf(1, 1, 2, 3, 3, 4, 4), p.map { it.level })
    }

    // Where the quarters are real.

    @Test
    fun `real quarters are the model's in North America and Central Europe only`() {
        fun real(lat: Double, lng: Double) = InfoRing.hasRealQuarters(DayNight.Place(lat, lng))
        assertTrue(real(40.7, -74.0))
        assertTrue(real(48.1, 11.6))
        assertTrue(real(48.9, 2.3))
        assertEquals(false, real(-23.5, -46.6))
        assertEquals(false, real(25.2, 55.3))
        assertEquals(false, real(38.7, -9.1))
        assertEquals(false, InfoRing.hasRealQuarters(null))
    }

    // The frame: the age, the clock and the turns.

    private fun snapshot(f: PointForecast = forecast(), at: Long = nowMs) = WeatherKeeper.Snapshot(f, at, air = null)

    private fun frame(snapshot: WeatherKeeper.Snapshot?, wall: Long = nowMs, rotation: InfoRingRotation = InfoRingRotation(), at: Long = 0L, night: Boolean = false) =
        InfoRing.frame(snapshot, rotation, wall, 0L, DayNight.Place(-23.5, -46.6), night, WeatherUnits(), words, at)

    @Test
    fun `no weather, or weather older than three hours, is no ring`() {
        assertNull(frame(null))
        assertNotNull(frame(snapshot(), wall = nowMs + WeatherKeeper.USABLE_MS))
        assertNull(frame(snapshot(), wall = nowMs + WeatherKeeper.USABLE_MS + 1))
    }

    @Test
    fun `with the weather's switch off a forecast still kept is not said, and the phone's cards are`() {
        val battery = PhoneReadings(battery = BatteryDetail(55, charging = false, saver = false))
        fun kind(weather: Boolean, phone: PhoneReadings) = InfoRing.frame(
            snapshot(), InfoRingRotation(), nowMs, 0L, DayNight.Place(-23.5, -46.6), false, WeatherUnits(), words, 0L, RingOptions(weather = weather), phone,
        )?.page?.kind
        assertNotNull(kind(weather = true, PhoneReadings()))
        assertNull(kind(weather = false, PhoneReadings()))
        assertEquals(RingKind.BATTERY, kind(weather = false, battery))
        fun title(weather: Boolean) =
            InfoRing.titlePages(snapshot(), nowMs, 0L, DayNight.Place(-23.5, -46.6), WeatherUnits(), words, RingOptions(weather = weather), battery).map { it.kind }
        assertTrue(title(weather = true).size > 1)
        assertEquals(listOf(RingKind.BATTERY), title(weather = false))
    }

    @Test
    fun `a forecast older than half an hour is marked old`() {
        val halfHour = 30 * 60_000L
        assertEquals(false, frame(snapshot(), wall = nowMs + halfHour)?.stale)
        assertEquals(true, frame(snapshot(), wall = nowMs + halfHour + 1)?.stale)
        assertEquals(false, frame(snapshot(), wall = nowMs + 10 * 60_000L)?.stale)
    }

    @Test
    fun `the frame carries the map's night for the palette`() {
        assertEquals(true, frame(snapshot(), night = true)?.night)
        assertEquals(false, frame(snapshot(), night = false)?.night)
    }

    @Test
    fun `with no offset in the answer the clock is the reading's time moved on by the answer's age`() {
        val f = forecast(offset = null)
        val snap = WeatherKeeper.Snapshot(f, fetchedAtMs = nowMs, air = null)
        // The reading is valid for 12:00; the answer is 7 minutes old when the clock is 7 minutes after the fetch: 12:07 for the ring.
        assertEquals(now, InfoRing.localNow(snap, nowMs + 7 * 60_000L, 0L))
        assertNull(InfoRing.localNow(WeatherKeeper.Snapshot(forecast(offset = null, current = current().copy(timeIso = null)), nowMs, air = null), nowMs, 0L))
    }

    @Test
    fun `with an offset in the answer the clock is the phone's moved to the place`() {
        val f = forecast(offset = -10_800)
        // 15:07 UTC is 12:07 in a place three hours behind.
        val at = LocalDateTime.parse("2026-10-26T15:07").toEpochSecond(ZoneOffset.UTC) * 1000
        assertEquals(now, InfoRing.localNow(snapshot(f, at), at, 0L))
    }

    // The battery's margin.

    @Test
    fun `the battery's warning on the ring holds until the level is five points over its limit, as the phone's notice does`() {
        val ring = InfoRingRotation()
        fun said(percent: Int, charging: Boolean = false, rotation: InfoRingRotation = ring): Pair<Int, RingTone> {
            val phone = PhoneReadings(battery = BatteryDetail(percent, charging, saver = false))
            val p = InfoRing.frame(null, rotation, nowMs, 0L, null, false, WeatherUnits(), words, 0L, RingOptions(data = RingData.BATTERY.bit), phone)!!.page
            return p.level to p.tone
        }
        val none = 4 to RingTone.NONE
        val low = 2 to RingTone.ATTENTION
        val critical = 1 to RingTone.ALERT
        assertEquals(none, said(21))
        assertEquals(low, said(20))
        for (percent in listOf(21, 20, 21, 24)) assertEquals("$percent", low, said(percent))
        assertEquals(none, said(25))
        assertEquals("armed again only at the limit", none, said(21))
        assertEquals(critical, said(10))
        for (percent in listOf(11, 10, 14)) assertEquals("$percent", critical, said(percent))
        assertEquals(low, said(15))
        assertEquals(low, said(11))
        assertEquals("the charger ends it", none, said(12, charging = true))
        assertEquals("and the margin with it", none, said(21))
        assertEquals("a ring with no memory is at the limits", none, said(21, rotation = InfoRingRotation()))
    }

    @Test
    fun `a warning held takes the battery ahead of the pages less urgent than it`() {
        val ring = InfoRingRotation()
        fun first(percent: Int) = InfoRing.frame(
            snapshot(), ring, nowMs, 0L, DayNight.Place(-23.5, -46.6), false, WeatherUnits(), words, 0L,
            RingOptions(carousel = false), PhoneReadings(battery = BatteryDetail(percent, charging = false, saver = false)),
        )?.page?.kind
        assertEquals(RingKind.BATTERY, first(20))
        assertEquals(RingKind.BATTERY, first(21))
        assertEquals(RingKind.SKY, first(25))
    }

    // The turns.

    private fun page(kind: RingKind, level: Int, text: String = "") = RingPage(kind, level, RingIcon.CLEAR, RingTone.NONE, listOf(RingText(text, true)))

    @Test
    fun `normal pages take turns seven seconds each, from the most urgent`() {
        val r = InfoRingRotation()
        val pages = listOf(page(RingKind.UV, 3), page(RingKind.SKY, 4), page(RingKind.TEMPS, 4))
        assertEquals(RingKind.UV, r.pick(pages, 1_000)?.kind)
        assertEquals(RingKind.UV, r.pick(pages, 7_999)?.kind)
        assertEquals(RingKind.SKY, r.pick(pages, 8_000)?.kind)
        assertEquals(RingKind.TEMPS, r.pick(pages, 15_000)?.kind)
        assertEquals(RingKind.UV, r.pick(pages, 22_000)?.kind)
    }

    /** The kinds the ring says in [count] turns of the carousel's time (7 s) from [from], one look at the start of each (the first look starts the count). */
    private fun turns(r: InfoRingRotation, pages: List<RingPage>, count: Int, from: Long = 0L, carousel: Boolean = true) =
        (0 until count).mapNotNull { r.pick(pages, from + it * 7_000L, carousel)?.kind }

    private val sky = page(RingKind.SKY, 4)
    private val temps = page(RingKind.TEMPS, 4)
    private val uv = page(RingKind.UV, 3)
    private val thunder = page(RingKind.THUNDER, 1)
    private val rainSoon = page(RingKind.RAIN_SOON, 1)

    @Test
    fun `the rule is five turns of danger and one of the others, owner's decision of 22 November 2026`() {
        assertEquals(5, InfoRingRotation.DANGER_TURNS)
        assertEquals(1, InfoRingRotation.NORMAL_TURNS)
        assertEquals(6, InfoRingRotation.CYCLE_TURNS)
    }

    @Test
    fun `one danger with others, five turns of it and one of the next normal page, the queue going on`() {
        val r = InfoRingRotation()
        val pages = listOf(thunder, uv, sky, temps)
        val d = RingKind.THUNDER
        assertEquals(
            "each cycle: the danger five times, then the next of the others in the order of urgency, round and round",
            listOf(d, d, d, d, d, RingKind.UV, d, d, d, d, d, RingKind.SKY, d, d, d, d, d, RingKind.TEMPS, d, d, d, d, d, RingKind.UV),
            turns(r, pages, 24),
        )
        assertEquals("the turn lasts the carousel's time", RingKind.THUNDER, r.pick(pages, 34_999)?.kind)
        assertEquals(RingKind.UV, r.pick(pages, 35_000)?.kind)
        assertEquals(RingKind.THUNDER, r.pick(pages, 42_000)?.kind)
    }

    @Test
    fun `two dangers alternate over the five turns in all, and the alternation goes on from one cycle to the next`() {
        val r = InfoRingRotation()
        val pages = listOf(thunder, rainSoon, uv, sky)
        val t = RingKind.THUNDER
        val c = RingKind.RAIN_SOON
        assertEquals(
            listOf(t, c, t, c, t, RingKind.UV, c, t, c, t, c, RingKind.SKY, t, c, t, c, t, RingKind.UV),
            turns(r, pages, 18),
        )
    }

    @Test
    fun `three dangers go round the five turns too`() {
        val r = InfoRingRotation()
        val pages = listOf(thunder, rainSoon, page(RingKind.WIND_DANGER, 1), sky)
        assertEquals(
            listOf(RingKind.THUNDER, RingKind.RAIN_SOON, RingKind.WIND_DANGER, RingKind.THUNDER, RingKind.RAIN_SOON, RingKind.SKY, RingKind.WIND_DANGER),
            turns(r, pages, 7),
        )
    }

    @Test
    fun `with no normal page only the dangers turn, as they always did`() {
        val r = InfoRingRotation()
        val two = listOf(thunder, rainSoon)
        assertEquals(listOf(RingKind.THUNDER, RingKind.RAIN_SOON, RingKind.THUNDER, RingKind.RAIN_SOON, RingKind.THUNDER, RingKind.RAIN_SOON, RingKind.THUNDER), turns(r, two, 7))
        val one = InfoRingRotation()
        assertEquals(List(8) { RingKind.THUNDER }, turns(one, listOf(thunder), 8))
    }

    @Test
    fun `a new danger shows at once and the count of five starts again`() {
        val r = InfoRingRotation()
        val normal = listOf(uv, sky)
        // Four danger turns in, the second danger comes: it shows now, from the first turn of a new cycle.
        assertEquals(List(4) { RingKind.THUNDER }, turns(r, listOf(thunder) + normal, 4))
        val both = listOf(thunder, rainSoon) + normal
        assertEquals(RingKind.THUNDER, r.pick(both, 28_000)?.kind)
        assertEquals(
            listOf(RingKind.THUNDER, RingKind.RAIN_SOON, RingKind.THUNDER, RingKind.RAIN_SOON, RingKind.THUNDER, RingKind.UV),
            turns(r, both, 6, from = 28_000),
        )
    }

    @Test
    fun `the others changing do not restart the five, and the queue goes on from where its block is`() {
        val r = InfoRingRotation()
        assertEquals(listOf(RingKind.THUNDER, RingKind.THUNDER, RingKind.THUNDER, RingKind.THUNDER, RingKind.THUNDER, RingKind.UV), turns(r, listOf(thunder, uv, sky), 6))
        // A page appears among the others: the danger is the same, so the cycle keeps its place (the second turn of the cycle after the normal one).
        val later = listOf(thunder, page(RingKind.AIR, 3), uv, sky)
        assertEquals(RingKind.THUNDER, r.pick(later, 6 * 7_000L + 1)?.kind)
        assertEquals(RingKind.THUNDER, r.pick(later, 10 * 7_000L)?.kind)
        assertEquals("the normal turn of the second cycle is the second of the queue", RingKind.UV, r.pick(later, 11 * 7_000L)?.kind)
    }

    @Test
    fun `with the carousel off it is five turns of the most urgent danger and one of the most urgent of the others, over and over`() {
        val r = InfoRingRotation()
        val pages = listOf(thunder, rainSoon, uv, sky)
        val t = RingKind.THUNDER
        assertEquals(listOf(t, t, t, t, t, RingKind.UV, t, t, t, t, t, RingKind.UV), turns(r, pages, 12, carousel = false))
        // with no danger it stays on the most urgent one, as before
        val plain = InfoRingRotation()
        assertEquals(List(8) { RingKind.UV }, turns(plain, listOf(uv, sky, temps), 8, carousel = false))
        // with only dangers, always the most urgent
        val only = InfoRingRotation()
        assertEquals(List(7) { RingKind.THUNDER }, turns(only, listOf(thunder, rainSoon), 7, carousel = false))
    }

    @Test
    fun `with no danger nothing changed, the pages turn one after the other`() {
        val r = InfoRingRotation()
        assertEquals(listOf(RingKind.UV, RingKind.SKY, RingKind.TEMPS, RingKind.UV, RingKind.SKY, RingKind.TEMPS, RingKind.UV), turns(r, listOf(uv, sky, temps), 7))
    }

    @Test
    fun `the turn says which pages are in play, the danger ones and the others`() {
        val turn = InfoRingRotation().turn(listOf(thunder, uv, rainSoon, sky), 0L)!!
        assertEquals(listOf(RingKind.THUNDER, RingKind.RAIN_SOON), turn.danger.map { it.kind })
        assertEquals(listOf(RingKind.UV, RingKind.SKY), turn.normal.map { it.kind })
        assertEquals(listOf(RingKind.THUNDER, RingKind.RAIN_SOON), turn.restartKinds)
        val off = InfoRingRotation().turn(listOf(thunder, rainSoon, uv, sky), 0L, carousel = false)!!
        assertEquals(listOf(RingKind.THUNDER), off.danger.map { it.kind })
        assertEquals(listOf(RingKind.UV), off.normal.map { it.kind })
    }

    @Test
    fun `when the danger is gone the others start again from the top`() {
        val r = InfoRingRotation()
        val normal = listOf(page(RingKind.SKY, 4), page(RingKind.TEMPS, 4))
        r.pick(listOf(page(RingKind.THUNDER, 1)) + normal, 0)
        assertEquals(RingKind.SKY, r.pick(normal, 2_000)?.kind)
        assertEquals(RingKind.TEMPS, r.pick(normal, 9_000)?.kind)
    }

    @Test
    fun `new words in a page already shown do not restart the turns`() {
        val r = InfoRingRotation()
        val first = listOf(page(RingKind.SKY, 4), page(RingKind.TEMPS, 4, "31/22°"))
        assertEquals(RingKind.SKY, r.pick(first, 0)?.kind)
        val second = listOf(page(RingKind.SKY, 4), page(RingKind.TEMPS, 4, "32/22°"))
        assertEquals("32/22°", r.pick(second, 7_500)?.line?.first()?.text)
    }

    @Test
    fun `with no page nothing is picked, and the next page shows at once`() {
        val r = InfoRingRotation()
        assertNull(r.pick(emptyList(), 0))
        assertEquals(RingKind.SKY, r.pick(listOf(page(RingKind.SKY, 4), page(RingKind.TEMPS, 4)), 100_000)?.kind)
    }

    // What the rider chose: the data, the carousel and its time.

    private fun busy() = forecast(
        current = current(gusts = 60.0),
        minutely = dry.map { if (it.timeIso.endsWith("12:45")) q("12:45", 0.4) else it },
        hourly = listOf(hour("12:00", uv = 9.0)),
    )

    private fun kindsShown(options: RingOptions, snap: WeatherKeeper.Snapshot = snapshot(busy())): List<RingKind> {
        // One look per turn of the shortest carousel (seven seconds), to see every page that comes round.
        val r = InfoRingRotation()
        return (0 until 12).mapNotNull { frame0(snap, r, it * 7_000L, options)?.page?.kind }.distinct()
    }

    private fun frame0(snap: WeatherKeeper.Snapshot, r: InfoRingRotation, at: Long, options: RingOptions) =
        InfoRing.frame(snap, r, nowMs, 0L, DayNight.Place(-23.5, -46.6), false, WeatherUnits(), words, at, options)

    @Test
    fun `a kind of data the rider unticked is never said, the others are`() {
        val all = kindsShown(RingOptions(seconds = 7))
        assertTrue(RingKind.RAIN_SOON in all && RingKind.WIND_ALERT in all)
        val noRain = kindsShown(RingOptions(data = RingData.ALL and RingData.RAIN.bit.inv(), seconds = 7))
        assertTrue(RingKind.RAIN_SOON !in noRain && RingKind.WIND_ALERT in noRain)
        val noWind = kindsShown(RingOptions(data = RingData.ALL and RingData.WIND.bit.inv(), seconds = 7))
        assertTrue(RingKind.WIND_ALERT !in noWind && RingKind.RAIN_SOON in noWind)
    }

    @Test
    fun `with every kind unticked there is no ring, and with one only that kind`() {
        assertNull(frame0(snapshot(busy()), InfoRingRotation(), 0L, RingOptions(data = 0)))
        assertEquals(listOf(RingKind.TEMPS), kindsShown(RingOptions(data = RingData.TEMPS.bit)))
        assertEquals(listOf(RingKind.UV), kindsShown(RingOptions(data = RingData.UV.bit)))
    }

    @Test
    fun `every page belongs to one kind of data and every kind has a page`() {
        assertEquals(RingKind.entries.map { RingData.of(it) }.toSet(), RingData.entries.toSet())
        assertEquals(RingData.ALL, RingData.entries.sumOf { it.bit })
        assertEquals(RingData.entries.size, RingData.entries.map { it.bit }.toSet().size)
        assertTrue(RingData.shown(RingData.ALL, RingData.AIR))
        assertEquals(false, RingData.shown(RingData.ALL and RingData.AIR.bit.inv(), RingData.AIR))
        assertEquals(RingData.WIND, RingData.of(RingKind.WIND_DANGER))
        assertEquals(RingData.RAIN, RingData.of(RingKind.RAIN_NOW))
        assertEquals(RingData.STORM, RingData.of(RingKind.THUNDER))
    }

    @Test
    fun `with the carousel off the ring stays on the most urgent page, however long it goes`() {
        val r = InfoRingRotation()
        val options = RingOptions(carousel = false, seconds = 7)
        val first = frame0(snapshot(busy()), r, 0L, options)?.page?.kind
        assertEquals(RingKind.WIND_ALERT, first)
        for (at in listOf(7_000L, 8_000L, 14_000L, 100_000L)) assertEquals(first, frame0(snapshot(busy()), r, at, options)?.page?.kind)
        assertEquals("on, it turns", true, kindsShown(RingOptions(seconds = 7)).size > 1)
    }

    @Test
    fun `the carousel turns after the time the rider set`() {
        val pages = listOf(page(RingKind.UV, 3), page(RingKind.SKY, 4))
        val r = InfoRingRotation()
        assertEquals(RingKind.UV, r.pick(pages, 0, true, 10_000)?.kind)
        assertEquals(RingKind.UV, r.pick(pages, 9_999, true, 10_000)?.kind)
        assertEquals(RingKind.SKY, r.pick(pages, 10_000, true, 10_000)?.kind)
        assertEquals(RingKind.UV, r.pick(pages, 20_000, true, 10_000)?.kind)
    }

    @Test
    fun `the carousel's time is seven to thirty seconds, whatever was asked`() {
        assertEquals(7_000L, RingOptions().periodMs)
        assertEquals("under the least: the least", 7_000L, RingOptions(seconds = 1).periodMs)
        assertEquals("a time saved when five was the least", 7_000L, RingOptions(seconds = 5).periodMs)
        assertEquals(7_000L, RingOptions(seconds = 6).periodMs)
        assertEquals(7_000L, RingOptions(seconds = 7).periodMs)
        assertEquals(8_000L, RingOptions(seconds = 8).periodMs)
        assertEquals(7_000L, RingOptions(seconds = -3).periodMs)
        assertEquals(30_000L, RingOptions(seconds = 99).periodMs)
        assertEquals(12_000L, RingOptions(seconds = 12).periodMs)
        assertEquals(7..30, RingOptions.SECONDS)
        assertEquals(7, RingOptions.MIN_SECONDS)
        assertEquals(7, RingOptions.DEFAULT_SECONDS)
    }

    @Test
    fun `a carousel saved at five seconds turns every seven, in the ring itself`() {
        val pages = listOf(page(RingKind.UV, 3), page(RingKind.SKY, 4))
        val r = InfoRingRotation()
        val options = RingOptions(seconds = 5)
        assertEquals(RingKind.UV, r.pick(pages, 0, true, options.periodMs)?.kind)
        assertEquals("not at five", RingKind.UV, r.pick(pages, 5_000, true, options.periodMs)?.kind)
        assertEquals(RingKind.UV, r.pick(pages, 6_999, true, options.periodMs)?.kind)
        assertEquals(RingKind.SKY, r.pick(pages, 7_000, true, options.periodMs)?.kind)
    }

    @Test
    fun `the 5 + 1 turns of the ring are each at least seven seconds, whatever was saved`() {
        val danger = listOf(page(RingKind.THUNDER, 1), page(RingKind.WIND_DANGER, 1), page(RingKind.UV, 3), page(RingKind.SKY, 4))
        val r = InfoRingRotation()
        val options = RingOptions(seconds = 5)
        val runs = mutableListOf<Long>()
        var last: RingKind? = null
        var since = 0L
        for (t in 0L..120_000L step 100L) {
            val kind = r.pick(danger, t, true, options.periodMs)?.kind
            if (kind != last) {
                if (last != null && t > 0L) runs += t - since
                last = kind
                since = t
            }
        }
        assertTrue(runs.toString(), runs.size >= 10 && runs.all { it >= 7_000L })
    }

    // The phone's cards: the battery, the link, the GPS.

    private val ptWords = words.copy(
        charging = "carregando", onBattery = "bateria", saver = "economia", airplane = "avião", offline = "sem rede", mobile = "móvel",
        satellite = "satélite", satellites = "sat", noGps = "sem GPS",
        compass = listOf("N", "NNE", "NE", "ENE", "L", "ESE", "SE", "SSE", "S", "SSO", "SO", "OSO", "O", "ONO", "NO", "NNO"),
    )

    private fun phonePages(phone: PhoneReadings) = InfoRing.phonePages(phone, ptWords)

    private fun battery(percent: Int, charging: Boolean = false, saver: Boolean = false) =
        phonePages(PhoneReadings(battery = BatteryDetail(percent, charging, saver))).single()

    @Test
    fun `the phone has no card until it says something, and then the battery, the link and the GPS come in that order`() {
        assertTrue(phonePages(PhoneReadings()).isEmpty())
        val all = phonePages(
            PhoneReadings(BatteryDetail(80, false, false), LinkReading(LinkKind.WIFI), GpsReading(9, 4f, 90f, 10f)),
        )
        assertEquals(listOf(RingKind.BATTERY, RingKind.LINK, RingKind.GPS), kinds(all))
        assertEquals(listOf(RingIcon.BATTERY, RingIcon.LINK, RingIcon.GPS), all.map { it.icon })
    }

    @Test
    fun `the battery card carries the numbers it is drawn from and says charging, saver or battery`() {
        assertEquals(BatteryDetail(87, true, false), battery(87, charging = true).detail)
        assertEquals("carregando", line(battery(87, charging = true)))
        assertEquals("economia", line(battery(87, saver = true)))
        assertEquals("bateria", line(battery(87)))
        assertEquals("charging comes first, with the saver on too", "carregando", line(battery(87, charging = true, saver = true)))
        assertEquals("kept as it is for the picture", BatteryDetail(87, true, true), battery(87, charging = true, saver = true).detail)
    }

    @Test
    fun `a battery that runs low is a warning from 20, a stronger one from 10, and charging is never one`() {
        assertEquals(listOf(4, RingTone.NONE), battery(21).let { listOf(it.level, it.tone) })
        assertEquals(listOf(2, RingTone.ATTENTION), battery(20).let { listOf(it.level, it.tone) })
        assertEquals(listOf(2, RingTone.ATTENTION), battery(11).let { listOf(it.level, it.tone) })
        assertEquals(listOf(1, RingTone.ALERT), battery(10).let { listOf(it.level, it.tone) })
        assertEquals(listOf(1, RingTone.ALERT), battery(0).let { listOf(it.level, it.tone) })
        assertEquals(listOf(4, RingTone.NONE), battery(5, charging = true).let { listOf(it.level, it.tone) })
    }

    private fun link(r: LinkReading) = phonePages(PhoneReadings(link = r)).single()

    @Test
    fun `the link card names what carries the data`() {
        assertEquals("avião", line(link(LinkReading(LinkKind.AIRPLANE))))
        assertEquals("sem rede", line(link(LinkReading(LinkKind.OFFLINE))))
        assertEquals("Wi-Fi", line(link(LinkReading(LinkKind.WIFI, bars = 3))))
        assertEquals("Starlink", line(link(LinkReading(LinkKind.STARLINK, bars = 4))))
        assertEquals("satélite", line(link(LinkReading(LinkKind.SATELLITE))))
        assertEquals("Bluetooth", line(link(LinkReading(LinkKind.BLUETOOTH))))
        assertEquals("USB", line(link(LinkReading(LinkKind.CABLE))))
        assertEquals("5G Vivo", line(link(LinkReading(LinkKind.CELLULAR, 3, "5G", "Vivo"))))
        assertEquals(listOf(true, false), link(LinkReading(LinkKind.CELLULAR, 3, "5G", "Vivo")).line.map { it.big })
        assertEquals("4G", line(link(LinkReading(LinkKind.CELLULAR, 2, "4G", null))))
        assertEquals("8 letters at most", "Operador", line(link(LinkReading(LinkKind.CELLULAR, 2, null, "Operadora Nacional"))))
        assertEquals("móvel", line(link(LinkReading(LinkKind.CELLULAR, 1, null, null))))
    }

    @Test
    fun `the link card is a warning only with no network, and its bars are held between 0 and 4`() {
        for (kind in listOf(LinkKind.AIRPLANE, LinkKind.OFFLINE)) {
            assertEquals(listOf(2, RingTone.ATTENTION), link(LinkReading(kind)).let { listOf(it.level, it.tone) })
        }
        for (kind in LinkKind.entries - setOf(LinkKind.AIRPLANE, LinkKind.OFFLINE)) {
            assertEquals(listOf(4, RingTone.NONE), link(LinkReading(kind, 2)).let { listOf(it.level, it.tone) })
        }
        assertEquals(LinkDetail(LinkKind.CELLULAR, 4, "5G"), link(LinkReading(LinkKind.CELLULAR, 9, "5G")).detail)
        assertEquals(0, (link(LinkReading(LinkKind.WIFI, -3)).detail as LinkDetail).bars)
    }

    @Test
    fun `the GPS signal in bars follows the error of the fix, and none with no satellite in it`() {
        fun bars(error: Float?, used: Int = 8) = InfoRing.gpsBars(GpsReading(used, error, null, null))
        assertEquals(4, bars(3f))
        assertEquals(4, bars(5f))
        assertEquals(3, bars(5.1f))
        assertEquals(3, bars(12f))
        assertEquals(2, bars(12.1f))
        assertEquals(2, bars(25f))
        assertEquals(1, bars(25.1f))
        assertEquals(1, bars(300f))
        assertEquals("a fix that does not say its error", 2, bars(null))
        assertEquals("no satellite in the fix", 0, bars(3f, used = 0))
    }

    @Test
    fun `the heading counts only while the phone moves, whole degrees from 0 to 359`() {
        fun bearing(deg: Float?, speed: Float?) = InfoRing.gpsBearing(GpsReading(8, 5f, deg, speed))
        assertEquals(null, bearing(90f, 0.99f))
        assertEquals(90, bearing(90f, 1.0f))
        assertEquals(null, bearing(null, 10f))
        assertEquals(null, bearing(90f, null))
        assertEquals(0, bearing(359.6f, 10f))
        assertEquals(350, bearing(-10f, 10f))
        assertEquals(45, bearing(44.6f, 10f))
    }

    private fun gps(r: GpsReading) = phonePages(PhoneReadings(gps = r)).single()

    @Test
    fun `the GPS card says the point of the compass and the satellites, a dash while standing still, and no GPS with no fix`() {
        val moving = gps(GpsReading(12, 4f, 45f, 8f))
        assertEquals("NE 12 sat", line(moving))
        assertEquals(listOf(true, false), moving.line.map { it.big })
        assertEquals(GpsDetail(4, 12, 45, 4), moving.detail)
        assertEquals(listOf(4, RingTone.NONE), listOf(moving.level, moving.tone))
        assertEquals("— 9 sat", line(gps(GpsReading(9, 6f, 90f, 0.2f))))
        assertEquals("O 7 sat", line(gps(GpsReading(7, 10f, 270f, 5f))))
        val none = gps(GpsReading(0, null, null, null))
        assertEquals("sem GPS", line(none))
        assertEquals(listOf(3, RingTone.ATTENTION), listOf(none.level, none.tone))
    }

    @Test
    fun `the phone's cards join the weather's, the urgent ones first`() {
        val p = InfoRing.pages(
            forecast(), null, now, true, WeatherUnits(), words,
            PhoneReadings(BatteryDetail(8, false, false), LinkReading(LinkKind.OFFLINE), GpsReading(9, 4f, 10f, 9f)),
        )
        assertEquals(RingKind.BATTERY, p.first().kind)
        assertEquals(1, p.first().level)
        assertEquals(listOf(RingKind.BATTERY, RingKind.LINK, RingKind.SKY, RingKind.TEMPS, RingKind.GPS), kinds(p))
    }

    @Test
    fun `the phone's cards stand with no forecast at all`() {
        val phone = PhoneReadings(battery = BatteryDetail(60, true, false))
        val frame = InfoRing.frame(null, InfoRingRotation(), nowMs, 0L, null, false, WeatherUnits(), words, 0L, RingOptions(), phone)
        assertEquals(RingKind.BATTERY, frame?.page?.kind)
        assertEquals("no forecast, no stale mark", false, frame?.stale)
        assertNull("nothing from the phone and no forecast", InfoRing.frame(null, InfoRingRotation(), nowMs, 0L, null, false, WeatherUnits(), words, 0L))
    }

    @Test
    fun `a forecast too old leaves the phone's cards`() {
        val old = snapshot(at = nowMs - WeatherKeeper.USABLE_MS - 1)
        val phone = PhoneReadings(battery = BatteryDetail(60, false, false), link = LinkReading(LinkKind.WIFI))
        val shown = (0 until 4).mapNotNull { InfoRing.frame(old, InfoRingRotation(), nowMs, 0L, null, false, WeatherUnits(), words, it * 7_000L, RingOptions(), phone)?.page?.kind }
        assertTrue(shown.isNotEmpty() && shown.all { it == RingKind.BATTERY || it == RingKind.LINK })
    }

    @Test
    fun `an unticked card of the phone is never said`() {
        val phone = PhoneReadings(battery = BatteryDetail(8, false, false))
        val without = RingOptions(data = RingData.ALL and RingData.BATTERY.bit.inv())
        val frame = InfoRing.frame(null, InfoRingRotation(), nowMs, 0L, null, false, WeatherUnits(), words, 0L, without, phone)
        assertNull(frame)
    }

    @Test
    fun `each card of the phone belongs to its own kind of data`() {
        assertEquals(RingData.BATTERY, RingData.of(RingKind.BATTERY))
        assertEquals(RingData.LINK, RingData.of(RingKind.LINK))
        assertEquals(RingData.GPS, RingData.of(RingKind.GPS))
        assertEquals(2047, RingData.ALL)
        assertEquals(255, RingData.BEFORE_PHONE_CARDS)
        assertEquals(listOf(256, 512, 1024), listOf(RingData.BATTERY, RingData.LINK, RingData.GPS).map { it.bit })
    }
}
