package com.reau.app.weather

import com.reau.app.service.DayNight
import com.reau.app.settings.MapTheme
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset

/**
 * Whether a line of the weather screen (the "now", an hour) is at night in the saved place, so its icon is the moon instead of the sun. The dash
 * has no moon (its icons are sun, cloud, rain, snow and storm), so this is only for the screen of the app; the days always show the day icon.
 *
 * The answer is the place's own sunrise and sunset of that date when the forecast has them (both are in the place's zone, like the line's time), and
 * otherwise the sun's elevation at the saved place ([DayNight], the same one that picks the map's theme); with neither it is day.
 */
object WeatherNight {
    /** True when [at] (the place's own local time) is before that day's sunrise or from its sunset on. */
    fun isNight(at: LocalDateTime, daily: List<DailyWeather>, place: DayNight.Place?, utcOffsetSeconds: Int?): Boolean {
        val day = daily.firstOrNull { it.dateIso == at.toLocalDate().toString() }
        val rise = day?.sunriseIso?.let(::parse)
        val set = day?.sunsetIso?.let(::parse)
        return when {
            rise != null && set != null -> at.isBefore(rise) || !at.isBefore(set)
            place != null && utcOffsetSeconds != null -> {
                val epochMs = at.toEpochSecond(ZoneOffset.ofTotalSeconds(utcOffsetSeconds)) * MS_PER_SECOND
                DayNight.isNight(MapTheme.AUTO, epochMs, place, utcOffsetSeconds * MS_PER_SECOND, wasNight = false)
            }
            else -> false
        }
    }

    /** [isNight] for the hour written as [timeIso] (Open-Meteo's `"2026-09-27T21:00"`); day when it does not parse. */
    fun isNight(timeIso: String, daily: List<DailyWeather>, place: DayNight.Place?, utcOffsetSeconds: Int?): Boolean =
        parse(timeIso)?.let { isNight(it, daily, place, utcOffsetSeconds) } ?: false

    /** The place's local time at this moment: the phone's clock at the forecast's offset, or the phone's own zone when the answer gave none. */
    fun placeNow(utcOffsetSeconds: Int?, nowMs: Long = System.currentTimeMillis()): LocalDateTime {
        val zone: ZoneId = utcOffsetSeconds?.let(ZoneOffset::ofTotalSeconds) ?: ZoneId.systemDefault()
        return LocalDateTime.ofInstant(Instant.ofEpochMilli(nowMs), zone)
    }

    private fun parse(iso: String): LocalDateTime? = runCatching { LocalDateTime.parse(iso) }.getOrNull()

    private const val MS_PER_SECOND = 1000L
}
