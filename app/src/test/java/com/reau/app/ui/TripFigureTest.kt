package com.reau.app.ui

import com.reau.app.R
import com.reau.app.ui.components.kpiParts
import com.reau.app.trips.TripTotals
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test

/** The lines of the page of a trip: each number under its own name, and none for what there is nothing to say of. */
class TripFigureTest {
    private val km = TripNumbers(miles = false, Locale.forLanguageTag("pt-BR"))
    private val ride = TripTotals(meters = 41_720, movingMeters = 41_400, movingMs = 2_760_000, standingMs = 360_000, lostMs = 60_000, topCms = 2_694, climbM = 320)

    private fun shown(totals: TripTotals, numbers: TripNumbers = km) = tripFigures(totals, numbers).map { it.tag to (it.text ?: it.ms) }

    @Test
    fun `no time at all is said as 0 min, and less than a minute as such`() {
        val words = java.io.File("src/main/java/com/reau/app/ui/TripKpi.kt").readText().substringAfter("fun Resources.tripTime(").substringBefore("\n}\n")
        assertEquals(1, Regex.fromLiteral("minutes == 0 && ms > 0 -> getString(R.string.trip_time_none)").findAll(words).count())
    }

    @Test
    fun `a ride with everything in it has them all, in order`() {
        assertEquals(
            listOf(
                "trip_distance" to "41,7 km", "trip_total_time" to 3_180_000, "trip_moving" to 2_760_000, "trip_standing" to 360_000, "trip_lost" to 60_000,
                "trip_average_moving" to "54 km/h", "trip_average" to "48 km/h", "trip_top" to "97 km/h", "trip_climb" to "320 m",
            ),
            shown(ride),
        )
        assertEquals(
            listOf(
                R.string.trip_distance, R.string.trip_total_time, R.string.trip_moving, R.string.trip_standing, R.string.trip_lost, R.string.trip_average_moving, R.string.trip_average,
                R.string.trip_top, R.string.trip_climb,
            ),
            tripFigures(ride, km).map { it.label },
        )
    }

    @Test
    fun `and in miles`() {
        val miles = shown(ride, TripNumbers(miles = true, Locale.US)).map { it.second }
        assertEquals(listOf("25.9 mi", 3_180_000, 2_760_000, 360_000, 60_000, "34 mph", "30 mph", "60 mph", "1,050 ft"), miles)
    }

    @Test
    fun `what there was none of and what the phone did not say have no line`() {
        assertEquals(
            listOf("trip_distance", "trip_total_time", "trip_moving", "trip_average_moving", "trip_average"),
            shown(TripTotals(meters = 900, movingMeters = 900, movingMs = 60_000)).map { it.first },
        )
        assertEquals("never seen moving", listOf("trip_distance", "trip_total_time", "trip_moving", "trip_lost"), shown(TripTotals(meters = 900, lostMs = 60_000)).map { it.first })
        assertEquals("a flat road was measured", "trip_climb" to "0 m", shown(ride.copy(climbM = 0)).last())
    }

    @Test
    fun `each has its icon, the average while moving and the overall one not the same`() {
        assertEquals(
            listOf(
                R.drawable.ic_kpi_road, R.drawable.ic_kpi_stopwatch, R.drawable.ic_kpi_moving, R.drawable.ic_kpi_stopped, R.drawable.ic_kpi_no_gps, R.drawable.ic_kpi_gauge_whole,
                R.drawable.ic_kpi_gauge_dashed, R.drawable.ic_kpi_gauge_most, R.drawable.ic_kpi_climb,
            ),
            tripFigures(ride, km).map { it.icon },
        )
    }

    /** The minutes of the total, the time moving, the time standing and the one with no GPS, as they are shown; null for what has no tile. */
    private fun minutes(movingMs: Int, standingMs: Int, lostMs: Int = 0): List<Int?> {
        val shown = tripFigures(TripTotals(meters = 900, movingMeters = 900, movingMs = movingMs, standingMs = standingMs, lostMs = lostMs), km).associateBy { it.tag }
        return listOf("trip_total_time", "trip_moving", "trip_standing", "trip_lost").map { tag -> shown[tag]?.ms?.let { TripNumbers.minutesOf(it.toLong()) } }
    }

    @Test
    fun `the times shown add up to the total shown`() {
        assertEquals("7,2 and 1,4 are 9, not 7 and 1", listOf(9, 7, 2, null), minutes(432_000, 84_000))
        assertEquals("and 7,6 and 1,4 are still 9", listOf(9, 8, 1, null), minutes(456_000, 84_000))
        assertEquals(listOf(8, 8, 0, null), minutes(453_000, 6_000))
        assertEquals("the spare minute to the larger remainder", listOf(10, 7, 1, 2), minutes(420_000, 80_000, 100_000))
        assertEquals(listOf(10, 7, 2, 1), minutes(420_000, 100_000, 80_000))
        assertEquals("none for the one with nothing left over", listOf(9, 7, 1, 1), minutes(420_000, 60_000, 50_000))
        for (moving in 0..200_000 step 7_000) {
            for (standing in 0..200_000 step 9_000) {
                for (lost in listOf(0, 20_000, 30_000, 89_000)) {
                    val (total, move, stand, gone) = minutes(moving, standing, lost)
                    assertEquals("$moving $standing $lost", total, move!! + (stand ?: 0) + (gone ?: 0))
                    assertEquals("moving as in the picture", TripNumbers.minutesOf(moving.toLong()), move)
                }
            }
        }
    }

    @Test
    fun `the figures of a value are told from its units, the separators of a number with them`() {
        assertEquals(listOf("41,7", " km"), kpiParts("41,7 km"))
        assertEquals(listOf("2", " h ", "05", " min"), kpiParts("2 h 05 min"))
        assertEquals("an hour is one figure, its colons with it", listOf("23:16:56"), kpiParts("23:16:56"))
        assertEquals(listOf("1,050", " ft"), kpiParts("1,050 ft"))
        assertEquals(listOf("1.234,5", " km"), kpiParts("1.234,5 km"))
        assertEquals(listOf("1\u00A0234", " m"), kpiParts("1\u00A0234 m"))
        assertEquals(listOf("1\u202F234", "\u00A0m"), kpiParts("1\u202F234\u00A0m"))
        assertEquals(listOf("menos de ", "1", " min"), kpiParts("menos de 1 min"))
        assertEquals(listOf("–"), kpiParts("–"))
        assertEquals(emptyList<String>(), kpiParts(""))
    }

    @Test
    fun `two tiles to a row, and one on a narrow screen or with large letters`() {
        assertEquals("a phone", 2, tripColumns(328f, 1f))
        assertEquals("the narrowest that takes two", 2, tripColumns(280f, 1f))
        assertEquals(1, tripColumns(279f, 1f))
        assertEquals("large letters", 1, tripColumns(328f, 1.3f))
        assertEquals("a wide screen", 2, tripColumns(520f, 1.6f))
    }

    @Test
    fun `only the overall average has something to explain, and only when it leaves some time out`() {
        fun subs(totals: TripTotals) = tripFigures(totals, km).filter { it.sub != null }.map { it.tag to it.sub }
        assertEquals(listOf("trip_average" to R.string.trip_average_sub), subs(ride))
        assertEquals(emptyList<Any>(), subs(ride.copy(lostMs = 0)))
    }
}
