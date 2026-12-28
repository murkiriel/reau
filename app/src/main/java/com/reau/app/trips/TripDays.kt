package com.reau.app.trips

/** The trips that began on one day, the newest first. [epochDay] counts the days since 1970 by the clock of where each trip began, so a trip keeps its day wherever it is looked at. */
internal data class TripDay(val epochDay: Long, val trips: List<TripEntry>) {
    override fun toString(): String = "TripDay"
}

/** Some trips added up. */
internal data class TripsSum(val count: Int, val meters: Long, val ms: Long)

internal object TripDays {
    private const val MINUTE_MS = 60_000L
    const val DAY_MS = 86_400_000L

    /** [trips], the newest first, day by day. */
    fun of(trips: List<TripEntry>): List<TripDay> = trips.groupBy { dayOf(it.id, it.startOffsetMin) }.map { (day, its) -> TripDay(day, its) }

    fun dayOf(wallMs: Long, offsetMin: Int): Long = Math.floorDiv(wallMs + offsetMin * MINUTE_MS, DAY_MS)

    fun sumOf(trips: List<TripEntry>): TripsSum = TripsSum(trips.size, trips.sumOf { it.totals.meters.toLong() }, trips.sumOf { it.totals.totalMs.toLong() })
}
