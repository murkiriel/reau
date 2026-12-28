package com.reau.app.ui

import com.reau.app.weather.WeatherUnits
import java.util.Locale
import kotlin.math.roundToInt

/** The numbers of the trips as the rider reads them: in miles and feet or in kilometres and metres, with the decimal mark of the screen's language. */
internal class TripNumbers(val miles: Boolean, private val locale: Locale) {
    /** "41,7 km"; with no decimals from a hundred on. */
    fun distance(meters: Long): String {
        val length = meters / if (miles) METRES_PER_MILE else METRES_PER_KM
        return String.format(locale, if (length < NO_DECIMALS) "%.1f" else "%,.0f", length) + if (miles) " mi" else " km"
    }

    /** A speed kept in cm/s, as "54 km/h" or "34 mph". */
    fun speed(cms: Int): String = WeatherUnits(miles = miles).speed(cms * KMH_PER_CMS)

    /** "320 m" or "1,050 ft". */
    fun height(meters: Int): String = String.format(locale, "%,d", if (miles) (meters * FEET_PER_METRE).roundToInt() else meters) + if (miles) " ft" else " m"

    /** "1,3 MB". */
    fun size(bytes: Long): String = String.format(locale, "%.1f MB", bytes / BYTES_PER_MB)

    companion object {
        private const val METRES_PER_KM = 1_000.0
        private const val METRES_PER_MILE = 1_609.344
        private const val FEET_PER_METRE = 3.28084
        private const val KMH_PER_CMS = 0.036
        private const val BYTES_PER_MB = 1024.0 * 1024.0

        /** From here on it would be written "100.0". */
        private const val NO_DECIMALS = 99.95
        private const val MINUTE_MS = 60_000L

        /** [ms] in whole minutes, to the nearest: 0 is less than half a minute. */
        fun minutesOf(ms: Long): Int = ((ms + MINUTE_MS / 2) / MINUTE_MS).toInt()
    }
}
