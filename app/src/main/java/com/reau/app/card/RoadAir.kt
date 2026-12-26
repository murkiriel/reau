package com.reau.app.card

import com.reau.app.weather.AirQuality
import com.reau.app.weather.InfoRing
import com.reau.app.weather.PointForecast
import com.reau.app.weather.WeatherCondition
import com.reau.app.weather.WeatherKeeper
import com.reau.app.weather.WeatherNight
import java.time.LocalDateTime

/** How much is falling. */
enum class FallAmount { LIGHT, STEADY, HEAVY }

/** What the weather REau already has says of the air over the road, for the default wallpaper; null where the answer did not say, and then the road does not show it. */
data class RoadAir(
    val condition: WeatherCondition? = null,
    val temperatureC: Double? = null,
    val cloudPercent: Int? = null,
    val gustsKmh: Double? = null,
    /** What falls now, in mm of water an hour. */
    val fallMmPerHour: Double? = null,
    /** It rained in the hour before and does not any more. */
    val rainJustPassed: Boolean = false,
    val usAqi: Int? = null,
) {
    /** How much falls: by the millimetres when the answer has them, else by the condition's name. */
    val amount: FallAmount
        get() {
            val named = if (condition == WeatherCondition.DRIZZLE) FallAmount.LIGHT else FallAmount.STEADY
            val mm = fallMmPerHour?.takeIf { it >= InfoRing.WET_MM_PER_QUARTER * QUARTERS_PER_HOUR } ?: return named
            // Snow is counted as the water it melts to: less of it fills the air.
            val (steady, heavy) = if (condition == WeatherCondition.SNOW) STEADY_SNOW_FROM to HEAVY_SNOW_FROM else STEADY_FROM to InfoRing.HEAVY_MM_PER_HOUR
            return if (mm > heavy) FallAmount.HEAVY else if (mm >= steady) FallAmount.STEADY else FallAmount.LIGHT
        }

    /** The wind to see in what falls, 0 to 2, by the same gusts the dash warns of. */
    val wind: Int
        get() = gustsKmh.let { if (it == null || it < InfoRing.GUST_ATTENTION_KMH) 0 else if (it < InfoRing.GUST_ALERT_KMH) 1 else 2 }

    /** How dull the bad air makes the sky, 0 to 3, by the bands of the US index that are bad for one to breathe. */
    val haze: Int
        get() = usAqi.let { aqi -> if (aqi == null) 0 else HAZE_ABOVE.count { aqi > it } }

    val hot: Boolean get() = temperatureC != null && temperatureC >= HOT_FROM
    val freezing: Boolean get() = temperatureC != null && temperatureC <= FREEZING_UNTIL

    companion object {
        private const val QUARTERS_PER_HOUR = 4
        private const val STEADY_FROM = 2.5
        private const val STEADY_SNOW_FROM = 1.0
        private const val HEAVY_SNOW_FROM = 2.5
        private const val HOT_FROM = 30.0
        private const val FREEZING_UNTIL = 1.0
        private val HAZE_ABOVE = listOf(InfoRing.AQI_ABOVE, 150, 200)

        /** The hour before, as the hourly forecast has it: an entry is the rain of the hour that ends at its time. */
        private const val JUST_PASSED_MIN = 90L
        private const val PASSED_RAIN_MM = 0.3
        private val WET = setOf(WeatherCondition.DRIZZLE, WeatherCondition.RAIN, WeatherCondition.SNOW, WeatherCondition.THUNDERSTORM)

        /** The air by [snapshot] at [nowMs]; nothing is known with none, or with one too old to say the weather of now. */
        fun of(snapshot: WeatherKeeper.Snapshot?, nowMs: Long): RoadAir {
            val now = snapshot?.currentNow(nowMs) ?: return RoadAir()
            return RoadAir(
                condition = WeatherCondition.forCode(now.weatherCode),
                temperatureC = now.temperatureC.takeIf { it.isFinite() },
                cloudPercent = now.cloudCoverPercent,
                gustsKmh = now.windGustsKmh ?: now.windSpeedKmh,
                fallMmPerHour = now.precipitationMm?.times(QUARTERS_PER_HOUR),
                rainJustPassed = rainJustPassed(snapshot.forecast, WeatherNight.placeNow(snapshot.forecast.utcOffsetSeconds, nowMs)),
                usAqi = snapshot.air?.let(AirQuality::usAqi),
            )
        }

        private fun rainJustPassed(forecast: PointForecast, now: LocalDateTime): Boolean {
            val reading = forecast.current ?: return false
            if (WeatherCondition.forCode(reading.weatherCode) in WET || (reading.precipitationMm ?: 0.0) >= InfoRing.WET_MM_PER_QUARTER) return false
            return forecast.hourly.any { hour ->
                val end = InfoRing.parse(hour.timeIso)
                end != null && !end.isAfter(now) && end.isAfter(now.minusMinutes(JUST_PASSED_MIN)) && (hour.precipitationMm ?: 0.0) >= PASSED_RAIN_MM
            }
        }
    }
}
