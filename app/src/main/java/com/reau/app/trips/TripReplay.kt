package com.reau.app.trips

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** How a trip was [tMs] after its start. */
internal class TripScene(
    val tMs: Int,
    val stretch: TripStretch,
    /** Where on the drawing. With no GPS, where the bike was last seen: how it went from there is not known. */
    val place: TripPlace,
    /** In cm/s; null when nothing said it. */
    val speedCms: Int?,
    /** The distance made by then. */
    val meters: Int,
    /** How long the stop, or the stretch with no GPS, was from end to end; 0 while the bike moves. */
    val idleMs: Int = 0,
) {
    override fun toString(): String = "TripScene $stretch"
}

/**
 * The trip from one of its points to the next: [time] is when it was at the one and at the other, since its start, and [meters] the distance it had made by then. The speed is that of the point it leaves, until the next
 * one says another.
 */
internal class TripLeg(val time: IntRange, val stretch: TripStretch, val here: TripPlace, val there: TripPlace, val speedCms: Int?, val meters: IntRange) {
    val from: Int get() = time.first
    val to: Int get() = time.last
    val ms: Int get() = to - from

    /** About how fast it went, where the [speedCms] is not known ([TripGuess]); none with no GPS, nor in a stop. */
    var aboutCms: Int? = null
}

/**
 * A trip to be seen again as it went, from [startMs] to [endMs]: how it was at any moment, by the rules of its numbers ([TripSum]), so that what is said on the way ends in what the page says. For what the GPS did not see
 * nothing is made up: no place, no speed and no distance.
 */
internal class TripReplay private constructor(val legs: List<TripLeg>, private val last: TripScene) {
    /** Some of its speeds are not readings but worked out from the distance and the time: who shows them says so. */
    var guessed = false
        private set

    val startMs: Int get() = legs.first().from
    val endMs: Int get() = legs.last().to

    /** How the trip was [tMs] after its start. */
    fun at(tMs: Int): TripScene {
        if (tMs >= endMs) return last
        val leg = legs[indexAt(tMs)]
        return when (leg.stretch) {
            TripStretch.STANDING -> TripScene(tMs, leg.stretch, leg.here, 0, leg.meters.first, leg.ms)
            TripStretch.LOST -> TripScene(tMs, leg.stretch, leg.here, null, leg.meters.first, leg.ms)
            TripStretch.MOVING -> {
                val part = max(0, tMs - leg.from).toDouble() / leg.ms
                val place = TripPlace(leg.here.east + (leg.there.east - leg.here.east) * part, leg.here.north + (leg.there.north - leg.here.north) * part)
                TripScene(tMs, leg.stretch, place, leg.speedCms, leg.meters.first + ((leg.meters.last - leg.meters.first) * part).roundToInt())
            }
        }
    }

    /**
     * Where the replay is, [shownMs] of the screen's time after it was at [tMs], with the trip going [times] as fast as it did. A stop or a stretch with no GPS is over in [IDLE_MS] of the screen's time, however long it was:
     * nothing is to be seen in it but its name and its length.
     */
    fun after(tMs: Int, shownMs: Long, times: Int): Int {
        var at = max(tMs, startMs).toDouble()
        var left = shownMs.toDouble()
        for (i in indexAt(tMs) until legs.size) {
            val leg = legs[i]
            val pace = if (leg.stretch == TripStretch.MOVING) times.toDouble() else max(times.toDouble(), leg.ms / IDLE_MS)
            val needs = (leg.to - at) / pace
            if (needs > left) return (at + left * pace).roundToInt()
            left -= needs
            at = leg.to.toDouble()
        }
        return endMs
    }

    private fun indexAt(tMs: Int): Int = legs.binarySearchBy(tMs) { it.from }.let { if (it < 0) max(0, -it - 2) else it }

    /** The speeds to show of a trip whose page says [top] as the highest; [ofFile]: it came from a GPX file with times. */
    private class Speeds(private val top: Int, private val ofFile: Boolean) {
        var guessed = false
            private set

        /** The one [said], or else about how fast it went on the [leg]. */
        fun of(said: Int?, leg: TripLeg): Int? = sure(said) ?: leg.aboutCms?.also { guessed = true }

        /**
         * A speed over the highest of the page's numbers was in one reading alone, and may be an error; with no highest, so may they all. Not those of a file with a point every some seconds, which has no two in a row:
         * each was held against the way around it as the file was read, as far as points so apart tell ([TripSaidSpeed]).
         */
        private fun sure(said: Int?): Int? = if (top == 0 && ofFile) said else said?.takeIf { top > 0 }?.let { min(it, top) }
    }

    companion object {
        const val IDLE_MS = 1_000.0

        /**
         * The replay of [points] over the drawing [shape] of them; null when no time went by between them. With [begun] they are part of a trip that had begun before them, whose first point may be a stop, as
         * [TripSum] takes them. Where nothing said the speed it is what the [guess] says, when there is one.
         */
        fun of(points: List<TripPoint>, shape: TripShape, begun: Boolean = false, guess: TripGuess? = null): TripReplay? {
            val sum = TripSum(begun)
            val legs = ArrayList<TripLeg>()
            for ((i, point) in points.withIndex()) {
                val before = sum.last
                val meters = sum.totals.meters
                // One that the numbers left out is not in the replay either.
                if (sum.add(point) && before != null && point.tMs > before.tMs) {
                    legs += between(before, point, shape, meters..sum.totals.meters).onEach { it.aboutCms = guess?.to(i) }
                }
            }
            val end = sum.last
            if (end == null || legs.isEmpty()) return null
            val speeds = Speeds(sum.totals.topCms, ofFile = guess != null)
            val sureLegs = legs.map { TripLeg(it.time, it.stretch, it.here, it.there, speeds.of(it.speedCms, it), it.meters) }
            val how = if (end.kind == TripKind.STOP) TripStretch.STANDING to 0 else TripStretch.MOVING to speeds.of(end.speedCms, legs.last())
            return TripReplay(sureLegs, TripScene(end.tMs, how.first, shape.placeOf(end), how.second, sum.totals.meters)).also { it.guessed = speeds.guessed }
        }

        private fun between(a: TripPoint, b: TripPoint, shape: TripShape, meters: IntRange): List<TripLeg> {
            val stretch = TripStretch.between(a, b)
            // It stood until it left with nobody seeing.
            val leftMs = b.tMs - TripStretch.wayMs(stretch, a, b)
            fun leg(from: Int, to: Int, what: TripStretch) = TripLeg(from..to, what, shape.placeOf(a), shape.placeOf(b), a.speedCms, meters)
            return listOf(leg(a.tMs, leftMs, TripStretch.STANDING), leg(leftMs, b.tMs, stretch)).filter { it.ms > 0 }
        }
    }
}
