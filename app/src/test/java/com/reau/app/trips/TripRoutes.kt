package com.reau.app.trips

import kotlin.math.cos
import kotlin.math.hypot

/** A made-up trip for what draws one: a second apart at 15 m/s in straight lines through [through], in metres to the east and to the north, with the altitude that [height] says. */
internal fun route(vararg through: Pair<Int, Int>, height: (Int) -> Double? = { null }): List<TripPoint> {
    val places = arrayListOf(through.first().let { it.first.toDouble() to it.second.toDouble() })
    for ((a, b) in through.toList().zipWithNext()) {
        val steps = maxOf(1, (hypot(b.first - a.first.toDouble(), b.second - a.second.toDouble()) / 15).toInt())
        for (i in 1..steps) places += a.first + (b.first - a.first) * i.toDouble() / steps to a.second + (b.second - a.second) * i.toDouble() / steps
    }
    return places.mapIndexed { i, (east, north) ->
        val lon = 20.0 + east / (TripGeo.DEGREE_M * cos(Math.toRadians(10.0)))
        TripPoint(
            TripKind.MOVE, i * 1_000, Math.round((10.0 + north / TripGeo.DEGREE_M) * 1e7).toInt(), Math.round(lon * 1e7).toInt(), 1_500,
            altitudeHalfM = height(i)?.let { (it * 2).toInt() },
        )
    }
}

/** The trip with these [points] as it goes out, with what is within [meters] of its ends hidden. */
internal fun sentOf(points: List<TripPoint>, meters: Int = 0): TripSent? {
    val reading = TripReading(FakeClock.NOON, 0, true).apply { this.points.addAll(points) }
    val trip = TripEntry(FakeClock.NOON, 0, 0, points.fold(TripSum()) { sum, point -> sum.apply { add(point) } }.totals)
    return TripSent.of(trip, reading, TripHiding(TripHiding.endsOf(points), meters))
}
