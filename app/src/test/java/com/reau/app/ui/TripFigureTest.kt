package com.reau.app.ui

import com.reau.app.R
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
    fun `only the overall average has something to explain, and only when it leaves some time out`() {
        fun subs(totals: TripTotals) = tripFigures(totals, km).filter { it.sub != null }.map { it.tag to it.sub }
        assertEquals(listOf("trip_average" to R.string.trip_average_sub), subs(ride))
        assertEquals(emptyList<Any>(), subs(ride.copy(lostMs = 0)))
    }
}
