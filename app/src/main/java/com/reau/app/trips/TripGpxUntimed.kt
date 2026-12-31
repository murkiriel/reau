@file:Suppress("MatchingDeclarationName")

package com.reau.app.trips

import java.io.ByteArrayOutputStream
import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * The places of a track or a route with no times, as they come, and the records of a trip made of them: the time of each is the distance to it at [PACE_MPS], so that the replay goes along the path at a steady pace
 * and the rules that ask how long it was between two points take them for a way ridden. That time is of nothing and is never shown. No more than [most] places are kept, and [spend] is told of each record as it is made.
 */
internal class TripBarePath(private val most: Int, private val spend: () -> Unit) {
    /** [records] are null when there is no way among the places; [lacking] when some of them did not fit. */
    class Made(val records: ByteArray?, val lacking: Boolean)

    private class Bare(val lat: Double, val lon: Double, val height: Double?, val jump: Boolean)

    private val places = ArrayList<Bare>()
    private var gap = false

    fun broke() {
        gap = places.isNotEmpty()
    }

    /** False when it did not fit. [height] is over the ellipsoid, as trips keep it. */
    fun add(lat: Double, lon: Double, height: Double?): Boolean {
        if (places.size >= most) return false
        places += Bare(lat, lon, height, gap)
        gap = false
        return true
    }

    fun records(): Made {
        if (places.size < 2) return Made(null, lacking = false)
        val out = Out(most, spend)
        var before = places.first()
        out.write(TripKind.MOVE, before)
        for (at in places.drop(1)) {
            out.way(before, at)
            before = at
        }
        return Made(out.bytes.toByteArray(), out.lacking)
    }

    /** The way from the place [before] to [at]. */
    private fun Out.way(before: Bare, at: Bare) {
        if (at.jump) {
            later(JUMP_MS)
            write(TripKind.JUMP, at)
            return
        }
        // Far places get others on the straight line between them, or the way from one to the other would be one with no GPS.
        val meters = TripGeo.meters(before.lat, before.lon, at.lat, at.lon)
        val steps = ceil(meters / STEP_M).toInt().coerceAtLeast(1)
        for (i in 1..steps) {
            if (lacking) break
            later((meters / steps / PACE_MPS * 1_000).roundToInt())
            write(TripKind.MOVE, if (i == steps) at else between(before, at, i.toDouble() / steps))
        }
    }

    private fun between(a: Bare, b: Bare, part: Double): Bare {
        var turn = b.lon - a.lon
        // Across the meridian of 180 degrees it goes the short way.
        if (turn > HALF_TURN) turn -= TURN else if (turn < -HALF_TURN) turn += TURN
        var lon = a.lon + turn * part
        if (lon > HALF_TURN) lon -= TURN else if (lon < -HALF_TURN) lon += TURN
        val height = a.height?.let { from -> b.height?.let { to -> from + (to - from) * part } }
        return Bare(a.lat + (b.lat - a.lat) * part, lon, height, jump = false)
    }

    private class Out(private val most: Int, private val spend: () -> Unit) {
        val bytes = ByteArrayOutputStream()
        var lacking = false
        private var count = 0
        private var tMs = 0L

        fun later(ms: Int) {
            tMs += ms
        }

        fun write(kind: TripKind, at: Bare) {
            if (count >= most || tMs > TripRules.LONGEST_MS) {
                lacking = true
                return
            }
            spend()
            count++
            val half = at.height?.let { (it * 2).roundToInt() }
            bytes.write(TripFormat.record(TripPoint(kind, tMs.toInt(), (at.lat * E7).roundToInt(), (at.lon * E7).roundToInt(), altitudeHalfM = half)))
        }
    }

    companion object {
        /** The pace that the times are made of, and the longest step: at it, a step takes no more than [TripRules.LOST_MS]. */
        const val PACE_MPS = 30.0
        const val STEP_M = 300.0
        private const val JUMP_MS = 1_000
        private const val E7 = 1e7
        private const val HALF_TURN = 180.0
        private const val TURN = 360.0
    }
}
