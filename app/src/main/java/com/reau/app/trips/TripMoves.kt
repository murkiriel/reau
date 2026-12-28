package com.reau.app.trips

/** Whether the bike rode on at some moment of the trip that began at [startMs], by the trip's own points ([reading]): what tells a dash that was lost from one that was switched off with the bike. */
internal class TripMoves(private val startMs: Long, private val reading: TripReading) {
    /** From [atMs] on, the bike made [FAR_M] within [SOON_MS]. False too when the GPS did not see it then. */
    fun rodeOn(atMs: Long): Boolean {
        val at = atMs - startMs
        val here = reading.indexAt(at)
        val from = reading.points.getOrNull(here)?.takeIf { it.kind != TripKind.STOP && at - it.tMs <= TripRules.LOST_MS } ?: return false
        return reading.points.subList(here, reading.points.size).asSequence().takeWhile { it.tMs - at <= SOON_MS }.any { TripGeo.meters(from, it) >= FAR_M }
    }

    private companion object {
        /** 200 m in a minute are 12 km/h: more than a bike rolls once it is switched off. */
        const val FAR_M = 200.0
        const val SOON_MS = 60_000L
    }
}
