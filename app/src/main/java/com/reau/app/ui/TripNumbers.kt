package com.reau.app.ui

import com.reau.app.weather.WeatherUnits
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToInt

/** A length for the scale of a drawing, and how it is written. */
internal data class TripBar(val meters: Double, val text: String)

/** The top line of a chart of speeds: [top] in the rider's unit, which is [cms] in cm/s. */
internal data class TripAxis(val top: Int, val cms: Double)

/** The numbers of the trips as the rider reads them: in miles and feet or in kilometres and metres, with the decimal mark of the screen's language. */
internal class TripNumbers(val miles: Boolean, private val locale: Locale) {
    /** "41,7 km"; with no decimals from a hundred on. */
    fun distance(meters: Long): String {
        val length = meters / if (miles) METRES_PER_MILE else METRES_PER_KM
        return String.format(locale, if (length < NO_DECIMALS) "%.1f" else "%,.0f", length) + if (miles) " mi" else " km"
    }

    /** No distance at all, as the start of the way says it. */
    val none: String get() = if (miles) "0 mi" else "0 km"

    /** A speed kept in cm/s, as "54 km/h" or "34 mph". */
    fun speed(cms: Int): String = WeatherUnits(miles = miles).speed(cms * KMH_PER_CMS)

    /** The unit of [speed], for the numbers of a chart, which have none. */
    val speedUnit: String get() = if (miles) "mph" else "km/h"

    /** The lowest round line that is over all of a chart whose highest speed is [most], in cm/s. */
    fun axis(most: Int): TripAxis {
        val perCms = if (miles) KMH_PER_CMS / (METRES_PER_MILE / METRES_PER_KM) else KMH_PER_CMS
        val top = ceil(most * perCms / AXIS_STEP).toInt().coerceAtLeast(1) * AXIS_STEP
        return TripAxis(top, top / perCms)
    }

    /** "320 m" or "1,050 ft". */
    fun height(meters: Int): String = heightOf(if (miles) (meters * FEET_PER_METRE).roundToInt() else meters)

    /** The same for a [number] that is in the rider's unit already. */
    fun heightOf(number: Int): String = String.format(locale, "%,d", number) + if (miles) " ft" else " m"

    /** The longest round length of up to [most] metres: "200 m", "5 km", "500 ft" or "2 mi". */
    fun bar(most: Double): TripBar {
        val large = if (miles) METRES_PER_MILE else METRES_PER_KM
        val (unit, mark) = when {
            most >= large -> large to if (miles) " mi" else " km"
            miles -> 1 / FEET_PER_METRE to " ft"
            else -> 1.0 to " m"
        }
        val length = (most / unit).coerceAtLeast(1.0)
        val ten = 10.0.pow(floor(log10(length)))
        val round = ROUND.last { it * ten <= length } * ten
        return TripBar(round * unit, String.format(locale, "%,.0f", round) + mark)
    }

    /** What can be picked as near a place: each in metres and as it is written, the shortest first. */
    val nearby: List<Pair<Int, String>>
        get() = if (miles) {
            NEAR_MILES.map { (it * METRES_PER_MILE).roundToInt() to String.format(locale, if (it < 1) "%.1f mi" else "%.0f mi", it) }
        } else {
            NEAR_METRES.map { it to if (it < METRES_PER_KM) "$it m" else "${it / METRES_PER_KM.toInt()} km" }
        }

    /** "1,3 MB", and "12 KB" below one: the first trips are far less than a tenth of one. Anything at all is 1 KB at least. */
    fun size(bytes: Long): String =
        if (bytes < BYTES_PER_MB) "${(bytes + BYTES_PER_KB - 1) / BYTES_PER_KB} KB" else String.format(locale, "%.1f MB", bytes / BYTES_PER_MB)

    companion object {
        private const val METRES_PER_KM = 1_000.0
        private const val METRES_PER_MILE = 1_609.344
        private const val FEET_PER_METRE = 3.28084
        private const val KMH_PER_CMS = 0.036

        /** So that half of the top line is a round number too. */
        private const val AXIS_STEP = 20
        private const val BYTES_PER_KB = 1024L
        private const val BYTES_PER_MB = 1024.0 * 1024.0

        /** From here on it would be written "100.0". */
        private const val NO_DECIMALS = 99.95
        private const val MINUTE_MS = 60_000L

        /** The lengths a scale is read by at a glance, times ten, a hundred and so on. */
        private val ROUND = listOf(1, 2, 5)

        private val NEAR_METRES = listOf(200, 500, 1_000, 2_000)
        private val NEAR_MILES = listOf(0.1, 0.3, 0.5, 1.0)

        /** [ms] in whole minutes, to the nearest: 0 is less than half a minute. */
        fun minutesOf(ms: Long): Int = ((ms + MINUTE_MS / 2) / MINUTE_MS).toInt()
    }
}
