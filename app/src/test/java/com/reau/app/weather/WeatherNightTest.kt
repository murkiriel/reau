package com.reau.app.weather

import com.reau.app.service.DayNight
import java.io.File
import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The moon on the app's weather screen: night is by the forecast's sunrise and sunset of that date, else by the sun at the saved place, else day. */
class WeatherNightTest {
    private fun day(date: String, rise: String?, set: String?) = DailyWeather(
        dateIso = date, tempMaxC = 30.0, tempMinC = 20.0, precipitationProbabilityMaxPercent = null, uvIndexMax = null,
        sunriseIso = rise, sunsetIso = set, daylightDurationSec = null, windSpeedMaxKmh = null, windGustsMaxKmh = null, weatherCode = null,
    )

    private val today = listOf(day("2026-12-02", "2026-12-02T05:20", "2026-12-02T18:40"))

    @Test
    fun `before the sunrise and from the sunset on is night, between them day`() {
        assertTrue(WeatherNight.isNight("2026-12-02T03:00", today, null, null))
        assertTrue(WeatherNight.isNight("2026-12-02T05:00", today, null, null))
        assertFalse(WeatherNight.isNight("2026-12-02T05:20", today, null, null))
        assertFalse(WeatherNight.isNight("2026-12-02T12:00", today, null, null))
        assertFalse(WeatherNight.isNight("2026-12-02T18:39", today, null, null))
        assertTrue("the sunset itself is already night", WeatherNight.isNight("2026-12-02T18:40", today, null, null))
        assertTrue(WeatherNight.isNight("2026-12-02T23:00", today, null, null))
    }

    @Test
    fun `each hour goes by the sun of its own date`() {
        val two = today + day("2026-12-03", "2026-12-03T05:21", "2026-12-03T18:41")
        assertFalse(WeatherNight.isNight("2026-12-03T05:30", two, null, null))
        assertTrue(WeatherNight.isNight("2026-12-03T05:00", two, null, null))
    }

    @Test
    fun `with no sunrise of that date the sun at the saved place answers, and with no place it is day`() {
        // São Paulo, UTC-3: midnight is night and noon is day, in December.
        val place = DayNight.Place(-23.5, -46.6)
        val offset = -3 * 3600
        assertTrue(WeatherNight.isNight("2026-12-02T00:00", emptyList(), place, offset))
        assertFalse(WeatherNight.isNight("2026-12-02T12:00", emptyList(), place, offset))
        assertFalse("no place, no moon", WeatherNight.isNight("2026-12-02T00:00", emptyList(), null, offset))
        assertFalse("no offset, no moon", WeatherNight.isNight("2026-12-02T00:00", emptyList(), place, null))
        assertFalse("a sunrise with no sunset is not enough", WeatherNight.isNight("2026-12-02T02:00", listOf(day("2026-12-02", "2026-12-02T05:20", null)), null, null))
    }

    @Test
    fun `a time that is not a time is day`() {
        assertFalse(WeatherNight.isNight("", today, null, null))
        assertFalse(WeatherNight.isNight("not a time", today, null, null))
    }

    @Test
    fun `the place's now is the phone's clock at the forecast's offset`() {
        val noonUtc = LocalDateTime.of(2026, 12, 2, 12, 0).toEpochSecond(java.time.ZoneOffset.UTC) * 1000
        assertEquals(LocalDateTime.of(2026, 12, 2, 9, 0), WeatherNight.placeNow(-3 * 3600, noonUtc))
        assertEquals(LocalDateTime.of(2026, 12, 2, 17, 30), WeatherNight.placeNow(5 * 3600 + 1800, noonUtc))
    }

    @Test
    fun `the screen asks for the moon on the now and on the hours but never on the days, and the dash keeps its icons`() {
        val screen = File("src/main/java/com/reau/app/ui/WeatherScreen.kt").readText()
        assertTrue(screen.contains("NowGroup(now, u, nowAtNight)"))
        assertTrue(screen.contains("night = atNight(h.timeIso)"))
        val days = screen.substringAfter("private fun DaysGroup").substringBefore("private fun ChartGroup")
        assertTrue("the days are always the day's icon", days.contains("ForecastEntry(") && !days.contains("night") && !days.contains("WeatherNight"))
        assertTrue(screen.contains("conditionName(entry.code, entry.night)") && screen.contains("night = entry.night"))
        assertTrue(
            "the moon's icon is described as night",
            screen.contains("if (night) R.string.weather_condition_clear_night else R.string.weather_condition_clear") &&
                screen.contains("if (night) R.string.weather_condition_partly_cloudy_night else R.string.weather_condition_partly_cloudy"),
        )
        assertTrue(screen.contains("conditionName(now.weatherCode, night)") && screen.contains("night = night"))
        // The dash's icon of a condition has no night in it.
        assertEquals(5, WeatherCondition.CLEAR.dashIcon)
        assertEquals(5, WeatherCondition.PARTLY_CLOUDY.dashIcon)
    }

    @Test
    fun `the description of the moon's icon says night in the four languages and the written name stays the same`() {
        val names = mapOf(
            "values" to listOf("Clear sky, night", "Partly cloudy, night"),
            "values-pt" to listOf("Céu limpo, noite", "Poucas nuvens, noite"),
            "values-es" to listOf("Cielo despejado, noche", "Parcialmente nublado, noche"),
            "values-hi" to listOf("साफ़ आसमान, रात", "आंशिक रूप से बादल, रात"),
            "values-it" to listOf("Cielo sereno, notte", "Parzialmente nuvoloso, notte"),
            "values-th" to listOf("ท้องฟ้าแจ่มใส กลางคืน", "มีเมฆบางส่วน ตอนกลางคืน"),
            "values-de" to listOf("Klarer Himmel, Nacht", "Teils bewölkt, Nacht"),
            "values-fr" to listOf("Ciel dégagé, nuit", "Partiellement nuageux, nuit"),
            "values-in" to listOf("Langit cerah, malam", "Berawan sebagian, malam"),
            "values-ko" to listOf("맑음, 밤", "구름 조금, 밤"),
        )
        for ((folder, want) in names) {
            val xml = File("src/main/res/$folder/strings.xml").readText()
            fun text(name: String) = Regex("""<string name="$name">([^<]*)</string>""").find(xml)!!.groupValues[1]
            assertEquals(folder, want, listOf(text("weather_condition_clear_night"), text("weather_condition_partly_cloudy_night")))
            assertFalse(folder, text("weather_condition_clear").contains(","))
        }
    }
}
