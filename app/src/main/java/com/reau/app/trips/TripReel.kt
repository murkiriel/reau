package com.reau.app.trips

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Where the bike is in one frame of the video: [tMs] after the start of the trip, the distance and the time of what is seen of the ride by then, and [done] once it is over. */
internal class TripReelMoment(val tMs: Int, val place: TripPlace, val known: Boolean, val meters: Int, val elapsedMs: Int, val done: Boolean) {
    /** The speed then, in cm/s: 0 while the bike stands, null with no GPS and when the phone did not say it. Once the ride is over, the one at its last point. */
    var speedCms: Int? = null
}

/**
 * The ride of a video: what is seen of a trip ([TripSeen]) in [RIDE_FRAMES] frames, however long it was, and then [HOLD_FRAMES] with the whole of it standing still. Each part is ridden by its own [TripReplay], so that the
 * bike jumps from the end of one to the start of the next and never goes over what is between them, which the rider keeps to themselves. A stop or a stretch with no GPS takes little of the video, and all of them
 * together a quarter of it at most.
 */
internal class TripReel private constructor(private val legs: List<ReelLeg>, private val totals: TripTotals, private val lastSpeedCms: Int?) {
    private val whole = legs.last().let { it.start + it.weight }

    /** The frame [frame], from 0 to [FRAMES] - 1. */
    fun at(frame: Int): TripReelMoment {
        if (frame >= RIDE_FRAMES) {
            val last = legs.last().leg
            return TripReelMoment(last.to, last.there, known = true, totals.meters, totals.totalMs, done = true).also { it.speedCms = lastSpeedCms }
        }
        // The last frame of the ride is at the very end of it, so that no number jumps when the whole is shown.
        val x = whole * max(0, frame) / (RIDE_FRAMES - 1)
        val found = legs.binarySearchBy(x) { it.start }
        val cut = legs[if (found < 0) max(0, -found - 2) else found]
        val leg = cut.leg
        val part = ((x - cut.start) / cut.weight).coerceIn(0.0, 1.0)
        val tMs = leg.from + (leg.ms * part).roundToInt()
        val moving = leg.stretch == TripStretch.MOVING
        fun between(from: Double, to: Double) = from + (to - from) * part
        val place = if (moving) TripPlace(between(leg.here.east, leg.there.east), between(leg.here.north, leg.there.north)) else leg.here
        val meters = cut.metersBefore + if (moving) between(leg.meters.first.toDouble(), leg.meters.last.toDouble()).roundToInt() else leg.meters.first
        val elapsed = cut.msBefore + (tMs - leg.from)
        val speed = when (leg.stretch) {
            TripStretch.MOVING -> leg.speedCms
            TripStretch.STANDING -> 0
            TripStretch.LOST -> null
        }
        val gone = min(elapsed, totals.totalMs)
        return TripReelMoment(tMs, place, leg.stretch != TripStretch.LOST, min(meters, totals.meters), gone, done = false).also { it.speedCms = speed }
    }

    /** One leg of a part: where it is in the video, in shares of [weight], and what the parts and the legs before it add up to. */
    private class ReelLeg(val leg: TripLeg, val metersBefore: Int, val msBefore: Int) {
        var start = 0.0
        var weight = 0.0
    }

    companion object {
        const val FPS = 30
        const val RIDE_FRAMES = 21 * FPS
        const val HOLD_FRAMES = 3 * FPS
        const val FRAMES = RIDE_FRAMES + HOLD_FRAMES

        /** One stop takes at most this part of the time that the bike moves, and all of them at most this other. */
        private const val ONE_IDLE = 60.0
        private const val ALL_IDLE = 4.0

        /** The ride of what is [seen], on the drawing [shape] of it; null when no time went by in any of its parts. */
        fun of(seen: TripSeen, shape: TripShape): TripReel? {
            val legs = ArrayList<ReelLeg>()
            var meters = 0
            var ms = 0
            var last: Int? = null
            for (part in seen.parts) {
                val replay = TripReplay.of(part, shape, begun = true) ?: continue
                for (leg in replay.legs) legs += ReelLeg(leg, meters, ms + leg.from - replay.startMs)
                meters += replay.legs.last().meters.last
                ms += replay.endMs - replay.startMs
                last = replay.at(replay.endMs).speedCms
            }
            if (legs.isEmpty()) return null
            weigh(legs)
            return TripReel(legs, seen.totals, last)
        }

        private fun weigh(legs: List<ReelLeg>) {
            val moving = legs.filter { it.leg.stretch == TripStretch.MOVING }.sumOf { it.leg.ms.toDouble() }
            for (cut in legs) {
                val ms = cut.leg.ms.toDouble()
                cut.weight = if (cut.leg.stretch == TripStretch.MOVING || moving == 0.0) ms else min(ms, moving / ONE_IDLE)
            }
            val idle = legs.filter { it.leg.stretch != TripStretch.MOVING }.sumOf { it.weight }
            val less = if (moving > 0 && idle > moving / ALL_IDLE) moving / ALL_IDLE / idle else 1.0
            var start = 0.0
            for (cut in legs) {
                if (cut.leg.stretch != TripStretch.MOVING) cut.weight *= less
                cut.start = start
                start += cut.weight
            }
        }
    }
}
