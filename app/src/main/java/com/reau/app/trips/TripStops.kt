package com.reau.app.trips

import kotlin.math.abs

/**
 * One place on the way of a trip: a place that the rider marked ([mark]) or a waypoint that came with it ([pin]). [onPath] is where the drawings show it, null when there is no path or it is too far from it.
 * [meters] is how far the trip had gone there, and [atMs] when that was, with the offset from UTC then; each null when it is not known. It never says where, when or what in a text.
 */
internal data class TripStop(
    val mark: TripPlaceMark?, val pin: TripPin?, val onPath: TripPoint?, val meters: Int?, val atMs: Long?, val offsetMin: Int,
) {
    val name: String get() = mark?.name ?: pin?.name.orEmpty()

    /** Which place of its trip this is, whatever its number becomes: a mark by its moment, a waypoint by its line. Never in a text. */
    val key: String get() = mark?.let { "m${it.atMs}" } ?: "p${pin?.line()}"

    override fun toString(): String = "TripStop"
}

/**
 * The places of a trip as its page lists them: those [onWay], in the order the way passes them, numbered from 1 as on the drawing, and those [off] it, waypoints too far from the path to be drawn, which have no
 * number there. [keepsTrip]: a short trip is in the list for its one mark alone ([isKept]), which is then not taken away from it.
 */
internal data class TripStops(val onWay: List<TripStop> = emptyList(), val off: List<TripStop> = emptyList(), val keepsTrip: Boolean = false) {
    val size: Int get() = onWay.size + off.size

    /** What the drawings number, in the order of the numbers. */
    val flags: List<TripPoint> get() = onWay.mapNotNull { it.onPath }

    override fun toString(): String = "TripStops"
}

/** What a waypoint's time may be before the start of its trip: one opened from a file starts a millisecond after it. */
private const val BEFORE_MS = 1_000L

/** How close to a waypoint the path has to be at the waypoint's own time for that to be when it was passed. */
private const val TIMED_NEAR_M = 150.0

/** The places of [trip], whose path is [points]: the [marks] made on it and the [pins] it came with. [offsetAt] is the phone's offset at a moment after the start, when the file says. */
internal fun tripStops(
    trip: TripEntry, points: List<TripPoint>, marks: List<TripPlaceMark>, pins: List<TripPin>, offsetAt: (Int) -> Int? = { null },
): TripStops {
    // Only a time that is of this ride is said: a waypoint may have been made on another day, and a trip with no times has none.
    fun timeOf(pin: TripPin) = pin.atMs?.takeIf { !trip.untimed && it in trip.id - BEFORE_MS..trip.endMs + TripRules.PAUSE_MS }
    // A way that goes by twice: the pass of the waypoint's time, when it was there then, and else the nearest one.
    val moments = pins.zip(pinMoments(points, pins)) { pin, nearest ->
        nearest?.let { timeOf(pin)?.let { at -> points.passing(pin, (at - trip.id).toInt()) } ?: nearest }
    }
    val marked = marks.map { (it.atMs - trip.id).toInt() }
    val far = metersAt(points, marked + moments.filterNotNull())
    val ofMarks = marks.zip(marked).map { (mark, tMs) ->
        tMs to TripStop(mark, null, mark.point(tMs), far[tMs], mark.atMs, mark.offsetMin)
    }
    fun stop(pin: TripPin, tMs: Int?): TripStop {
        val atMs = timeOf(pin)
        val offset = atMs?.let { offsetAt((it - trip.id).toInt()) } ?: trip.startOffsetMin
        return TripStop(null, pin, tMs?.let(pin::point), tMs?.let(far::get), atMs, offset)
    }
    val (off, near) = pins.zip(moments).partition { (_, tMs) -> tMs == null && points.isNotEmpty() }
    val ofPins = near.map { (pin, tMs) -> (tMs ?: 0) to stop(pin, tMs) }
    val keeps = trip.readable && trip.totals.meters < TripRules.LEAST_TRIP_M && marks.size == 1
    return TripStops((ofMarks + ofPins).sortedBy { it.first }.map { it.second }, off.map { (pin, _) -> stop(pin, null) }, keeps)
}

/** The moment of the point of this path at [tMs], when it is where [pin] is; null when it is elsewhere. */
private fun List<TripPoint>.passing(pin: TripPin, tMs: Int): Int? {
    val found = binarySearchBy(tMs) { it.tMs }
    val after = if (found < 0) -found - 1 else found
    val then = listOfNotNull(getOrNull(after - 1), getOrNull(after)).minByOrNull { abs(it.tMs - tMs) }
    return then?.takeIf { TripGeo.meters(it, pin.point()) <= TIMED_NEAR_M }?.tMs
}

/** How far the trip of [points] had gone at each of [moments], by the rules of its totals; none with no path. */
private fun metersAt(points: List<TripPoint>, moments: List<Int>): Map<Int, Int> {
    if (points.isEmpty()) return emptyMap()
    val asked = moments.distinct().sorted()
    val far = HashMap<Int, Int>(asked.size)
    val sum = TripSum()
    var next = 0
    for (point in points) {
        while (next < asked.size && asked[next] < point.tMs) far[asked[next++]] = sum.totals.meters
        sum.add(point)
    }
    while (next < asked.size) far[asked[next++]] = sum.totals.meters
    return far
}

/** Calls [stop] of the trip [id] [typed]; an empty name takes away the one it had. False when it could not be done. */
internal fun TripStore.nameStop(id: Long, stop: TripStop, typed: String): Boolean = synchronized(this) {
    val mark = stop.mark
    val pin = stop.pin
    when {
        mark != null -> marks.rename(mark.atMs, TripNote.cut(TripNote.of(typed, "").name, TripNote.NAME_MOST).trim())
        pin != null -> pins.change(id, pin, pin.copy(name = TripPin.clean(typed)))
        else -> false
    }
}

/** Takes [stop] away from the trip [id]. The trip itself stays. False when it could not be done. */
internal fun TripStore.dropStop(id: Long, stop: TripStop): Boolean = synchronized(this) {
    val mark = stop.mark
    val pin = stop.pin
    when {
        mark != null -> marks.remove(listOf(mark.atMs))
        pin != null -> pins.change(id, pin, null)
        else -> false
    }
}

/**
 * Puts back [stop], taken away from the trip [id] ([dropStop]), a waypoint at its line [at] of the file; false when it could not be, or the trip is gone. A mark is kept by its moment, so it goes back to whichever trip
 * of this phone has that moment now: the one it was of may have been joined into another meanwhile.
 */
internal fun TripStore.restoreStop(id: Long, stop: TripStop, at: Int = -1): Boolean = synchronized(this) {
    val mark = stop.mark
    val pin = stop.pin
    when {
        mark != null -> ownIds().any { marksOf(it, listOf(mark)).isNotEmpty() } && marks.add(listOf(mark))
        pin != null && fileOf(id).isFile -> pins.change(id, null, pin, at)
        else -> false
    }
}

/** What was asked of a place: [step] does it, and [back] undoes what took it away; a name given has nothing to undo. */
internal class TripStopStep(val step: (TripStore) -> Boolean, val back: ((TripStore) -> Boolean)? = null)

/** The pencil of [stop] of the trip [id] answered: a [name] for it, or, with none (null), take it away. */
internal fun stopStep(id: Long, stop: TripStop, name: String?): TripStopStep {
    if (name != null) return TripStopStep({ it.nameStop(id, stop, name) })
    var at = -1
    val drop = { store: TripStore ->
        at = stop.pin?.let { store.pins.lineOf(id, it) } ?: -1
        store.dropStop(id, stop)
    }
    return TripStopStep(drop) { it.restoreStop(id, stop, at) }
}
