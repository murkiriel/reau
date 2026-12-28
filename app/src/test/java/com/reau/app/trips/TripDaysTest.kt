package com.reau.app.trips

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Test

/** The list of the page: the trips day by day, by the clock of where each one was, and added up. */
class TripDaysTest {
    private fun trip(startMs: Long, offsetMin: Int, meters: Int = 1_000, movingMs: Int = 60_000, standingMs: Int = 0) =
        TripEntry(startMs, offsetMin, offsetMin, TripTotals(meters = meters, movingMeters = meters, movingMs = movingMs, standingMs = standingMs))

    private val hour = 3_600_000L

    /** 21/03/2026 at 00:00 UTC. */
    private val midnight = FakeClock.NOON - 15 * hour

    @Test
    fun `a trip is on the day of the clock where it began`() {
        val day = LocalDate.of(2026, 3, 21).toEpochDay()
        assertEquals(day, TripDays.dayOf(midnight, 0))
        assertEquals(day - 1, TripDays.dayOf(midnight - 1, 0))
        assertEquals("one in the morning in UTC is still the evening before at three hours less", day - 1, TripDays.dayOf(midnight + hour, -180))
        assertEquals(day, TripDays.dayOf(midnight + 3 * hour, -180))
        assertEquals("and eleven at night is already the next day at nine hours more", day + 1, TripDays.dayOf(midnight + 23 * hour, 540))
        assertEquals("half hours too", day, TripDays.dayOf(midnight - 5 * hour - 30 * 60_000, 330))
        assertEquals("before 1970 no day is skipped", -1, TripDays.dayOf(-1, 0))
    }

    @Test
    fun `the days and the trips of each keep the order, the newest first`() {
        val trips = listOf(trip(midnight + 40 * hour, -180), trip(midnight + 20 * hour, -180), trip(midnight + 10 * hour, -180), trip(midnight + 2 * hour, -180))
        val days = TripDays.of(trips)
        assertEquals(listOf(1, 2, 1), days.map { it.trips.size })
        assertEquals(trips, days.flatMap { it.trips })
        assertEquals(days.map { it.epochDay }.sortedDescending(), days.map { it.epochDay })
        assertEquals("a trip over midnight is on the day it began", LocalDate.of(2026, 3, 20).toEpochDay(), days.last().epochDay)
        assertEquals(emptyList<TripDay>(), TripDays.of(emptyList()))
    }

    @Test
    fun `the sum has each trip's distance and whole time, and no ceiling`() {
        assertEquals(TripsSum(2, 3_500, 150_000), TripDays.sumOf(listOf(trip(1, 0, 1_500), trip(2, 0, 2_000, 60_000, 30_000))))
        assertEquals(TripsSum(0, 0, 0), TripDays.sumOf(emptyList()))
        val years = List(3_000) { trip(it + 1L, 0, meters = 1_000_000, movingMs = 8 * hour.toInt()) }
        assertEquals("three billion metres and nine hundred days", TripsSum(3_000, 3_000_000_000, 24_000 * hour), TripDays.sumOf(years))
    }

    @Test
    fun `its text has no date`() = assertEquals("TripDay", TripDays.of(listOf(trip(midnight, 0))).single().toString())
}
