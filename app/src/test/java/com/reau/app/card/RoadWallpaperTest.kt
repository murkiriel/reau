package com.reau.app.card

import com.reau.app.service.DayNight
import com.reau.app.weather.WeatherCondition
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset

/** The default wallpaper by the sun, the weather and the hour ([RoadWallpaper]): the part of the day in both hemispheres and near the pole, every scene with a picture, the turns of the versions. */
class RoadWallpaperTest {
    private val saoPaulo = DayNight.Place(-23.5, -46.6)
    private val london = DayNight.Place(51.5, -0.1)
    private val tromso = DayNight.Place(69.6, 19.0)
    private val june: LocalDate = LocalDate.of(2026, 6, 21)
    private val december: LocalDate = LocalDate.of(2026, 12, 23)

    private fun at(day: LocalDate, time: String, zone: Int): Long = day.atTime(LocalTime.parse(time)).toEpochSecond(ZoneOffset.ofHours(zone)) * 1000

    /** The parts of the day as they come from midnight to midnight (local time), each once in a row. */
    private fun day(place: DayNight.Place, date: LocalDate, zone: Int): List<RoadMoment> =
        (0 until 24 * 60 step 5).map { RoadWallpaper.moment(place, at(date, "00:00", zone) + it * 60_000L) }.fold(emptyList()) { seen, m -> if (seen.lastOrNull() == m) seen else seen + m }

    @Test
    fun `the parts of the day by the sun in Sao Paulo in summer`() {
        val expected = mapOf(
            "03:00" to RoadMoment.SMALL_HOURS, "05:20" to RoadMoment.DAWN, "08:00" to RoadMoment.MORNING, "12:00" to RoadMoment.MIDDAY, "15:30" to RoadMoment.AFTERNOON,
            "18:30" to RoadMoment.SUNSET, "19:20" to RoadMoment.DUSK, "21:30" to RoadMoment.NIGHT,
        )
        for ((time, moment) in expected) assertEquals(time, moment, RoadWallpaper.moment(saoPaulo, at(december, time, -3)))
    }

    @Test
    fun `the same clock is another part of the day in the other season and the other hemisphere`() {
        assertEquals(RoadMoment.SUNSET, RoadWallpaper.moment(saoPaulo, at(december, "18:30", -3)))
        assertEquals(RoadMoment.NIGHT, RoadWallpaper.moment(saoPaulo, at(june, "18:30", -3)))
        assertEquals(RoadMoment.AFTERNOON, RoadWallpaper.moment(london, at(june, "18:30", 1)))
        assertEquals(RoadMoment.NIGHT, RoadWallpaper.moment(london, at(december, "18:30", 0)))
    }

    @Test
    fun `the edges of the parts are the sun's height`() {
        // The minute before and after each crossing, found with the sun itself: the dawn from 12 degrees under, as the dusk, the low sun up to 8, the rim at the horizon, the dusk until 12 under.
        fun height(ms: Long) = com.reau.app.data.SolarClock.elevationDeg(saoPaulo.lat, saoPaulo.lng, ms)
        fun crossing(from: String, to: String, deg: Double): Long =
            (at(december, from, -3)..at(december, to, -3) step 1_000L).first { (height(it) < deg) != (height(it + 1_000L) < deg) }
        for ((edge, around) in listOf(
            crossing("03:30", "06:00", -12.0) to (RoadMoment.SMALL_HOURS to RoadMoment.DAWN),
            crossing("05:00", "07:00", 8.0) to (RoadMoment.DAWN to RoadMoment.MORNING),
            crossing("17:00", "19:30", 8.0) to (RoadMoment.AFTERNOON to RoadMoment.SUNSET),
            crossing("18:00", "19:30", -0.8) to (RoadMoment.SUNSET to RoadMoment.DUSK),
            crossing("19:00", "21:00", -12.0) to (RoadMoment.DUSK to RoadMoment.NIGHT),
        )) {
            assertEquals(around.first, RoadWallpaper.moment(saoPaulo, edge - 5_000L))
            assertEquals(around.second, RoadWallpaper.moment(saoPaulo, edge + 5_000L))
        }
    }

    @Test
    fun `midday is a high sun, or one near its highest of that day that is not low`() {
        assertEquals("the low noon of a northern winter is a morning's light", RoadMoment.MORNING, RoadWallpaper.moment(london, at(december, "11:50", 0)))
        assertEquals("and then an afternoon's", RoadMoment.AFTERNOON, RoadWallpaper.moment(london, at(december, "12:30", 0)))
        assertEquals(RoadMoment.MORNING, RoadWallpaper.moment(london, at(december, "09:50", 0)))
        assertEquals(RoadMoment.MORNING, RoadWallpaper.moment(london, at(june, "09:20", 1)))
        // The equinox there: 38 degrees at noon, the sun near its highest from 30 on.
        val march = LocalDate.of(2026, 3, 21)
        assertEquals(RoadMoment.MORNING, RoadWallpaper.moment(london, at(march, "09:20", 0)))
        assertEquals(RoadMoment.MIDDAY, RoadWallpaper.moment(london, at(march, "12:00", 0)))
        assertEquals(RoadMoment.MIDDAY, RoadWallpaper.moment(london, at(june, "13:00", 1)))
        // In Sao Paulo in summer the sun is 45 degrees up from a quarter to nine to a little before half past three.
        assertEquals(RoadMoment.MORNING, RoadWallpaper.moment(saoPaulo, at(december, "08:30", -3)))
        assertEquals(RoadMoment.MIDDAY, RoadWallpaper.moment(saoPaulo, at(december, "09:00", -3)))
        assertEquals(RoadMoment.MIDDAY, RoadWallpaper.moment(saoPaulo, at(december, "15:10", -3)))
        assertEquals(RoadMoment.AFTERNOON, RoadWallpaper.moment(saoPaulo, at(december, "15:40", -3)))
    }

    @Test
    fun `a common day has the eight parts in their order, and the pole's days have only the ones the sun gives`() {
        val whole = listOf(
            RoadMoment.SMALL_HOURS, RoadMoment.DAWN, RoadMoment.MORNING, RoadMoment.MIDDAY, RoadMoment.AFTERNOON, RoadMoment.SUNSET, RoadMoment.DUSK, RoadMoment.NIGHT,
        )
        // The sun's midnight is some minutes off the clock's, so the first or the last look may be of the night before.
        for (date in listOf(june, december)) assertEquals(whole, day(saoPaulo, date, -3).let { if (it.first() == RoadMoment.NIGHT) it.drop(1) else it }.let { if (it.last() == RoadMoment.SMALL_HOURS) it.dropLast(1) else it })
        assertTrue("the sun does not rise", day(tromso, december, 1).none { it in listOf(RoadMoment.MORNING, RoadMoment.MIDDAY, RoadMoment.AFTERNOON, RoadMoment.SUNSET) })
        assertTrue("the sun does not set", day(tromso, june, 2).none { it in listOf(RoadMoment.DUSK, RoadMoment.NIGHT, RoadMoment.SMALL_HOURS) })
    }

    @Test
    fun `each weather has its sky, and none that is known is a clear one`() {
        val skies = WeatherCondition.entries.associateWith { RoadWallpaper.sky(RoadAir(it)) }
        assertEquals(
            mapOf(
                WeatherCondition.CLEAR to RoadSky.CLEAR, WeatherCondition.PARTLY_CLOUDY to RoadSky.PARTLY, WeatherCondition.CLOUDY to RoadSky.CLOUDY, WeatherCondition.FOG to RoadSky.FOG,
                WeatherCondition.DRIZZLE to RoadSky.RAIN, WeatherCondition.RAIN to RoadSky.RAIN, WeatherCondition.SNOW to RoadSky.SNOW, WeatherCondition.THUNDERSTORM to RoadSky.STORM,
                WeatherCondition.UNKNOWN to RoadSky.CLEAR,
            ),
            skies,
        )
        assertEquals(RoadSky.CLEAR, RoadWallpaper.sky(RoadAir()))
    }

    @Test
    fun `every part of the day has a picture for every sky, each is in the app and none is left over`() {
        val named = RoadMoment.entries.flatMap { m -> RoadSky.entries.flatMap { s -> RoadWallpaper.versions(m, s).also { assertTrue("$m $s", it.isNotEmpty() && it.distinct() == it) } } }.toSet()
        assertEquals(170, named.size)
        val files = File("src/main/assets/road").list()!!.toSet()
        assertEquals(files, named.mapNotNull(RoadWallpaper::asset).map { it.removePrefix("road/") }.toSet())
        for (sky in RoadSky.entries) for (moment in RoadMoment.entries) for (name in RoadWallpaper.versions(moment, sky)) assertEquals(name, moment.key, name[0])
        for (file in File("src/main/assets/road").listFiles()!!) {
            val head = file.inputStream().use { it.readNBytes(12) }
            assertEquals(file.name, "RIFF" to "WEBP", String(head, 0, 4) to String(head, 8, 4))
        }
    }

    @Test
    fun `a scene that already has that sky is the clear picture, and the others are their own`() {
        assertEquals(listOf("1a-partly", "1c-clear", "1d-partly"), RoadWallpaper.versions(RoadMoment.DAWN, RoadSky.PARTLY))
        assertEquals(listOf("8a-fog", "8c-clear"), RoadWallpaper.versions(RoadMoment.SMALL_HOURS, RoadSky.FOG))
        assertEquals(listOf("5a-storm", "5b-storm", "5c-storm"), RoadWallpaper.versions(RoadMoment.SUNSET, RoadSky.STORM))
    }

    @Test
    fun `each picture of the dawn comes at its height of the sun`() {
        fun at(sunDeg: Double) = RoadWallpaper.versions(RoadMoment.DAWN, RoadSky.CLEAR, null, sunDeg = sunDeg)
        assertEquals("before the civil dawn", listOf("1d-clear"), at(-6.1))
        assertEquals("before the sun", listOf("1c-clear", "1d-clear"), at(-5.9))
        assertEquals("with the sun up", listOf("1a-clear", "1c-clear"), at(-0.7))
    }

    @Test
    fun `the original road is the resource, the others are assets`() {
        assertEquals("5a-clear", RoadWallpaper.ORIGINAL)
        assertNull(RoadWallpaper.asset(RoadWallpaper.ORIGINAL))
        assertEquals("road/7a-rain.webp", RoadWallpaper.asset("7a-rain"))
    }

    private fun picked(time: String, condition: WeatherCondition?, day: LocalDate = december, place: DayNight.Place? = saoPaulo) =
        RoadWallpaper.pick(place, RoadAir(condition), at(day, time, -3), -3 * 3_600_000L).picture

    @Test
    fun `with no place the road is the original at any hour and in any weather`() {
        for (hour in 0..23) for (condition in WeatherCondition.entries + null) {
            assertEquals(RoadWallpaper.ORIGINAL, picked("%02d:00".format(hour), condition, place = null))
        }
    }

    @Test
    fun `the picture is of the part of the day and of the sky`() {
        assertTrue(picked("12:00", WeatherCondition.RAIN) in listOf("3a-rain", "3c-rain", "3d-rain", "3e-rain"))
        assertEquals("7a-storm", picked("22:00", WeatherCondition.THUNDERSTORM))
        assertTrue(picked("08:00", null) in listOf("2a-clear", "2b-clear", "2c-clear"))
    }

    @Test
    fun `the picture follows the sun every ten minutes, as the weather does, so that a change does not tell the minute of the sunset`() {
        val changes = (0 until 24 * 60).map { at(december, "00:00", -3) + it * 60_000L }
            .zipWithNext().filter { (a, b) -> RoadWallpaper.pick(saoPaulo, RoadAir(), a, -3 * 3_600_000L) != RoadWallpaper.pick(saoPaulo, RoadAir(), b, -3 * 3_600_000L) }.map { it.second }
        assertTrue("$changes", changes.size > 24 && changes.all { it % (10 * 60_000L) == 0L } && changes.any { it % (30 * 60_000L) != 0L })
    }

    @Test
    fun `the versions take turns each hour of the phone's clock and stay within it`() {
        assertEquals("of a high sun, with no heat known", listOf("3a-clear", "3b-clear", "3d-clear", "3e-clear"), listOf("09:30", "10:30", "11:30", "12:30").map { picked(it, null) }.sorted())
        assertEquals(picked("10:00", null), picked("10:59", null))
        assertNotEquals(picked("10:59", null), picked("11:00", null))
        // The clock is the phone's: half an hour of offset moves the change with it.
        val half = at(december, "10:29", -3)
        fun turn(ms: Long) = RoadWallpaper.pick(saoPaulo, RoadAir(), ms, -3 * 3_600_000L + 1_800_000L)
        assertNotEquals(turn(half), turn(half + 60_000L))
    }

    @Test
    fun `a part of the day that is always the same hour does not always get the same version`() {
        assertEquals(setOf("5a-clear", "5b-clear", "5c-clear"), (0L..2L).map { picked("18:30", null, december.plusDays(it)) }.toSet())
    }
}
