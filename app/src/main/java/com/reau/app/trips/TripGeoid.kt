package com.reau.app.trips

import kotlin.math.floor
import kotlin.math.min

/**
 * How high the sea level of the Earth's model (the EGM96 geoid) is over the ellipsoid that the GPS counts from, so that an altitude is shown as a road sign says it: the phone's ([TripPoint.altitudeHalfM]) is over the
 * ellipsoid, some metres off in Brazil and up to a hundred in India. It is for what is shown and what goes out; what is recorded and the climb stay as the phone gave them.
 *
 * The table has the geoid every half degree, in whole metres (scripts/geoid_table.py says where it came from), and between four of its nodes it goes straight: no step, and no more than some 3 m from the full model.
 */
internal class TripGeoid private constructor(private val nodes: ByteArray?) {
    /** Without its table it takes nothing off: the altitudes stay over the ellipsoid. */
    val known: Boolean get() = nodes != null

    /** The metres of the sea level over the ellipsoid at [lat] and [lon], in degrees. */
    fun undulation(lat: Double, lon: Double): Float {
        val table = nodes ?: return 0f
        val down = ((NORTH - lat) * PER_DEGREE).coerceIn(0.0, ROWS - 1.0)
        val across = (lon + HALF_TURN).mod(HALF_TURN * 2) * PER_DEGREE
        val row = min(floor(down).toInt(), ROWS - 2)
        val column = floor(across).toInt() % COLUMNS
        val south = (down - row).toFloat()
        val east = (across - floor(across)).toFloat()
        fun along(r: Int): Float {
            val west = table[r * COLUMNS + column]
            return west + (table[r * COLUMNS + (column + 1) % COLUMNS] - west) * east
        }
        val north = along(row)
        return north + (along(row + 1) - north) * south
    }

    /** The altitude of [point] over the sea level, or null when the phone gave none. */
    fun seaLevel(point: TripPoint): Float? = point.altitudeHalfM?.let { it / 2f - undulation(point.lat, point.lon) }

    companion object {
        private const val PER_DEGREE = 2
        private const val NORTH = 90.0
        private const val HALF_TURN = 180.0
        private const val ROWS = 180 * PER_DEGREE + 1
        private const val COLUMNS = 360 * PER_DEGREE
        private const val FILE = "/geoid/egm96_half.bin"

        /** The one that takes nothing off. */
        val NONE = TripGeoid(null)

        /** The app's own, read at its first use, which is never on the main thread: the pages and the files of the trips are made off it. */
        val phone: TripGeoid by lazy { of(runCatching { TripGeoid::class.java.getResourceAsStream(FILE)?.use { it.readBytes() } }.getOrNull()) }

        /** The one of [table]; [NONE] when it is not there or not whole. */
        fun of(table: ByteArray?): TripGeoid = if (table?.size == ROWS * COLUMNS) TripGeoid(table) else NONE
    }
}
