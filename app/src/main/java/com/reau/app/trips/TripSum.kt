package com.reau.app.trips

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** What the time between two points of a trip was, for the totals ([TripSum]) and for the drawing. */
internal enum class TripStretch {
    MOVING,
    STANDING,

    /** With no GPS (a tunnel, REau off for a moment) and the bike elsewhere afterwards: the way it took is not known. */
    LOST,
    ;

    companion object {
        fun between(from: TripPoint, to: TripPoint): TripStretch {
            val ms = to.tMs - from.tMs
            val stopped = from.kind == TripKind.STOP
            return when {
                to.kind == TripKind.JUMP -> if (stopped) STANDING else LOST
                !stopped && ms <= TripRules.LOST_MS -> MOVING
                isAround(TripGeo.meters(from, to), ms, stopped) -> STANDING
                else -> LOST
            }
        }

        /** Whether the way from [from] to [to] was seen. If not, no path may be drawn or written as ridden from the one to the other. */
        fun isKnown(from: TripPoint, to: TripPoint): Boolean = to.kind != TripKind.JUMP && between(from, to) != LOST

        /**
         * How much of the time between [from] and [to], which was a [stretch], the bike took from the one to the other. Found elsewhere after a stop, it stood until it left. With its panel gone for some minutes the GPS is off,
         * and it is back when the panel is, some seconds after the ignition: only the way made by then is time with no GPS.
         */
        fun wayMs(stretch: TripStretch, from: TripPoint, to: TripPoint): Int {
            val ms = to.tMs - from.tMs
            val leftUnseen = stretch == LOST && from.kind == TripKind.STOP
            return if (leftUnseen) min(ms.toDouble(), TripGeo.meters(from, to) / TripRules.UNSEEN_MPS * 1_000).toInt() else ms
        }

        /** Found where it was last seen, the bike stood there; when it was moving then, only if it did not get [meters] away at the pace of a ride. */
        private fun isAround(meters: Double, ms: Int, stopped: Boolean): Boolean =
            meters <= TripRules.AROUND_M && (stopped || meters <= ms / 1000.0 * TripRules.STOP_MPS)
    }
}

/**
 * The numbers of a trip. [totalMs] is always [movingMs] + [standingMs] + [lostMs]. [movingMeters] is the distance made in [movingMs], for the average while moving: [meters] also has the straight lines over
 * the short stretches with no GPS. [topCms] is 0 when no speed was seen twice, and [climbM] is null when the phone gave no altitude for most of the way.
 */
internal data class TripTotals(
    val meters: Int = 0,
    val movingMeters: Int = 0,
    val movingMs: Int = 0,
    val standingMs: Int = 0,
    val lostMs: Int = 0,
    val topCms: Int = 0,
    val climbM: Int? = null,
) {
    val totalMs: Int get() = movingMs + standingMs + lostMs

    /** The average while the bike moved, in cm/s; null when it never did. */
    val movingAverageCms: Int? get() = averageOver(movingMs)

    /** The average with the stops in it, in cm/s; null when the bike never moved. The time with no GPS is in neither of the two: how far the bike went in it is not known. */
    val averageCms: Int? get() = averageOver(movingMs + standingMs)

    private fun averageOver(ms: Int): Int? = if (movingMs == 0) null else (movingMeters * CM_AND_MS / ms).toInt()

    private companion object {
        /** From metres in a millisecond to centimetres in a second. */
        const val CM_AND_MS = 100_000L
    }
}

/** What some parts of a trip come to together, each added up on its own: the sum of them, the highest of their top speeds, and the climb of the ones that say it. */
internal fun together(parts: List<TripTotals>): TripTotals = TripTotals(
    parts.sumOf { it.meters }, parts.sumOf { it.movingMeters }, parts.sumOf { it.movingMs }, parts.sumOf { it.standingMs }, parts.sumOf { it.lostMs },
    parts.maxOfOrNull { it.topCms } ?: 0, parts.mapNotNull { it.climbM }.takeIf { it.isNotEmpty() }?.sum(),
)

/** Adds up a trip point by point, the same way while it is recorded and when its file is read again; with [begun], a part of one that had begun before it, whose first point may be a stop. */
internal class TripSum(private val begun: Boolean = false) {
    /** The last point added, or null while there is none. */
    var last: TripPoint? = null
        private set

    /** The point the next step of the distance counts from ([TripRules.STEP_M]). */
    private var step: TripPoint? = null
    private var meters = 0.0
    private var movingMeters = 0.0
    private var movingMs = 0
    private var standingMs = 0
    private var lostMs = 0
    private var topCms = 0
    private val climb = TripClimb()

    /** False for a point that counts for nothing, as only a damaged file has. */
    fun add(point: TripPoint): Boolean {
        val from = last
        if (!follows(from, point)) return false
        if (from == null) step = point else between(from, point)
        climb.add(point)
        last = point
        return true
    }

    /** A trip begins with a movement, its time does not go back, and after a stop there is no other. */
    private fun follows(from: TripPoint?, to: TripPoint): Boolean = when (from) {
        null -> begun || to.kind != TripKind.STOP
        else -> to.tMs >= from.tMs && !(to.kind == TripKind.STOP && from.kind == TripKind.STOP)
    }

    /** The metres climbed by now, whether or not the altitudes so far are enough for [totals] to say it; it never gets less. */
    val climbedM: Int get() = climb.climbed

    val totals: TripTotals
        get() = TripTotals(meters.roundToInt(), movingMeters.roundToInt(), movingMs, standingMs, lostMs, topCms, climb.meters)

    private fun between(from: TripPoint, to: TripPoint) {
        val ms = to.tMs - from.tMs
        val stretch = TripStretch.between(from, to)
        val wayMs = TripStretch.wayMs(stretch, from, to)
        when (stretch) {
            TripStretch.MOVING -> movingMs += ms
            TripStretch.STANDING -> standingMs += ms
            TripStretch.LOST -> lostMs += wayMs
        }
        standingMs += ms - wayMs
        if (stretch == TripStretch.MOVING && ms <= TripRules.PAIR_MS) topCms = max(topCms, min(from.speedCms ?: 0, to.speedCms ?: 0))
        if (stretch != TripStretch.MOVING) climb.pause(placeKnown = to.kind != TripKind.JUMP)
        distance(to, wayMs, stretch)
    }

    private fun distance(to: TripPoint, ms: Int, stretch: TripStretch) {
        val moved = step?.let { TripGeo.meters(it, to) } ?: 0.0
        val far = moved >= TripRules.STEP_M
        val counts = to.kind != TripKind.JUMP && far && (stretch == TripStretch.MOVING || ms <= TripRules.COUNTED_GAP_MS)
        if (counts) meters += moved
        if (counts && stretch == TripStretch.MOVING) movingMeters += moved
        // A step too short waits for the next point; after anything but a movement the count starts again from here.
        if (far || stretch != TripStretch.MOVING) step = to
    }
}

/**
 * The metres climbed. The phone's altitude wavers by some metres all the time, so it is smoothed, and a climb counts, whole from its valley to its peak, only once it is [LEAST_M] high; it ends when the road is as much
 * below the peak. On a flat road this adds from 0 to about 30 m in an hour (made-up noise), so the page calls the number approximate. Only differences are used: the altitude itself is over a
 * model of the Earth, not over the sea, and may be tens of metres off.
 */
private class TripClimb {
    private var points = 0
    private var known = 0
    private var smooth = 0.0

    /** How many altitudes [smooth] has; it says nothing until there are [SMOOTH] of them, since the first ones after a silence are the worst. */
    private var taken = 0
    private var done = 0.0
    private var valley: Double? = null
    private var peak = 0.0
    private var climbing = false

    val meters: Int? get() = if (known * 2 < points || known == 0) null else climbed
    val climbed: Int get() = (done + current()).roundToInt()

    fun add(point: TripPoint) {
        points++
        val altitude = (point.altitudeHalfM ?: return) / 2.0
        known++
        taken++
        smooth += (altitude - smooth) * max(1.0 / taken, 1.0 / SMOOTH)
        if (taken < SMOOTH) return
        val low = valley
        when {
            low == null -> valley = smooth
            climbing && smooth > peak -> peak = smooth
            climbing && peak - smooth >= LEAST_M -> endClimb(from = smooth)
            !climbing && smooth < low -> valley = smooth
            !climbing && smooth - low >= LEAST_M -> {
                climbing = true
                peak = smooth
            }
        }
    }

    /** The readings were not in a row: the smoothing starts again, and with the place not known so does the climb. */
    fun pause(placeKnown: Boolean) {
        taken = 0
        smooth = 0.0
        if (!placeKnown) endClimb(from = null)
    }

    private fun endClimb(from: Double?) {
        done += current()
        climbing = false
        valley = from
    }

    private fun current(): Double = if (climbing) peak - (valley ?: peak) else 0.0

    private companion object {
        const val LEAST_M = 15.0
        const val SMOOTH = 10
    }
}
