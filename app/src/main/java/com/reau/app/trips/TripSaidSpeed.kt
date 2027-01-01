package com.reau.app.trips

import java.util.BitSet
import kotlin.math.max
import kotlin.math.sqrt

/**
 * The speeds that the points of a GPX track say, held against the way between them. GPX has them in metres per second; a program that writes them in another unit, or a zero in each point, would have REau show as read
 * what the bike never did: then none is taken. Of the others, one that the way around it has no room for is left out ([Room]). With points so far apart that a bike could have got to it and back between two of them,
 * nothing tells a wrong one.
 */
internal class TripSaidSpeed {
    private var way = 0.0
    private var said = 0.0
    private var heldS = 0.0
    private var heldM = 0.0
    private var held = 0.0
    private var any = false

    /** Which of the records are of no point of the file, but on the straight line between two ([TripGpxReader]). */
    private val made = BitSet()

    fun made(record: Int) = made.set(record)

    /** The way [from] one point [to] the next. */
    fun add(from: TripPoint, to: TripPoint) {
        any = any || from.speedCms != null || to.speedCms != null
        val seconds = (to.tMs - from.tMs) / 1_000.0
        val cms = to.speedCms ?: return
        heldM += TripGeo.meters(from, to)
        heldS += seconds
        held += cms / CMS_PER_MPS * seconds
        // The same place again may be one that comes late: the way of these seconds is then in the next, as is that of two places of the same moment.
        if (seconds == 0.0 || heldM == 0.0 && heldS * 1_000 <= LATE_MS) return
        // A jump of the GPS, or a stretch with none, is of no matter to the speeds.
        if (to.kind != TripKind.JUMP && seconds <= LONGEST_S && heldM <= heldS * TripRules.MOST_MPS) {
            way += heldM
            said += held
        }
        heldS = 0.0
        heldM = 0.0
        held = 0.0
    }

    /** Whether they come to about the way that was made. */
    private val holds: Boolean get() = said in way / MOST_APART..way * MOST_APART

    /** The [records] of the track with the speeds that may be taken; a record made between two points that have theirs gets one between them. */
    fun settled(records: ByteArray): ByteArray {
        if (!any) return records
        if (!holds) return without(records)
        val room = Room(records.size / TripFormat.RECORD_BYTES)
        eachOfFile(records) { _, point -> room.add(point) }
        room.close()
        val left = records.copyOf()
        var before: TripPoint? = null
        var beforeAt = 0
        eachOfFile(records) { i, point ->
            val kept = if (room.has(point)) point else point.copy(speedCms = null).also { it.into(left, i) }
            before?.let { from -> for (k in beforeAt + 1 until i) pointAt(records, k)?.between(from, kept)?.into(left, k) }
            before = kept
            beforeAt = i
        }
        return left
    }

    private fun eachOfFile(records: ByteArray, what: (Int, TripPoint) -> Unit) {
        for (i in 0 until records.size / TripFormat.RECORD_BYTES) if (!made[i]) pointAt(records, i)?.let { what(i, it) }
    }

    private fun TripPoint.between(from: TripPoint, to: TripPoint): TripPoint? {
        val a = from.speedCms ?: return null
        val b = to.speedCms ?: return null
        return copy(speedCms = a + ((b - a).toLong() * (tMs - from.tMs) / (to.tMs - from.tMs)).toInt())
    }

    /**
     * How fast a bike may have gone at each moment of the way: for each piece of it, the speed that it could get to by gaining [GAINS_MPS2] to the end of the piece and make no more than its distance. What counts is the
     * piece around a moment, within [NEAR_MS], that has the most room, since the places may come late, or the same one again, and [LOOSE] and [SPARE_MPS] are for the errors of both.
     */
    private class Room(most: Int) {
        private val fromMs = IntArray(most)
        private val toMs = IntArray(most)
        private val cms = IntArray(most)
        private var size = 0
        private var low = 0
        private var last: TripPoint? = null
        private var startMs = 0
        private var meters = 0.0

        fun add(point: TripPoint) {
            val from = last
            val ms = point.tMs - (from?.tMs ?: point.tMs)
            val apart = from == null || point.kind == TripKind.JUMP || ms > LONGEST_S * 1_000
            // Two places of the same moment, as where the times have whole seconds, are of the piece that ends there, and the same place again is of the one that gets to the next.
            val least = if (meters == 0.0) LATE_MS else APART_MS
            if (apart || ms > 0 && from.tMs - startMs >= least) {
                close()
                startMs = if (apart) point.tMs else from.tMs
            }
            if (!apart) meters += TripGeo.meters(from, point)
            last = point
        }

        fun close() {
            val endMs = last?.tMs ?: startMs
            val seconds = (endMs - startMs) / 1_000.0
            val mean = meters / seconds
            // A jump of the GPS has no speed in it.
            if (seconds > 0 && mean <= TripRules.MOST_MPS) {
                val most = if (mean * 2 >= GAINS_MPS2 * seconds) mean + GAINS_MPS2 * seconds / 2 else sqrt(2 * GAINS_MPS2 * meters)
                fromMs[size] = startMs
                toMs[size] = endMs
                cms[size++] = ((most * LOOSE + SPARE_MPS) * CMS_PER_MPS).toInt()
            }
            meters = 0.0
        }

        /** Whether [point], none before the one asked of last, may have gone as fast as it says; with no way around it nothing says that it did not. */
        fun has(point: TripPoint): Boolean {
            val said = point.speedCms ?: return true
            while (low < size && toMs[low] < point.tMs - NEAR_MS) low++
            var most = -1
            var k = low
            while (k < size && fromMs[k] <= point.tMs + NEAR_MS) most = max(most, cms[k++])
            return most < 0 || said <= most
        }
    }

    companion object {
        /** Written in knots they would be 1.9 times the way, in miles per hour 2.2 and in kilometres per hour 3.6. */
        private const val MOST_APART = 1.6
        private const val CMS_PER_MPS = 100.0
        private const val LONGEST_S = 60.0

        /** For this long the same place again may be one that comes late, as from a phone that has a new one each few seconds, and no stop. */
        private const val LATE_MS = 10_000

        /** What a fast motorcycle gains in a second. */
        private const val GAINS_MPS2 = 5.0
        private const val LOOSE = 1.15
        private const val SPARE_MPS = 3.0
        private const val NEAR_MS = 10_000

        /** Between places closer in time than this, their errors are more than the way. */
        private const val APART_MS = 800

        /** The [records] of a trip with no speed in them. */
        private fun without(records: ByteArray): ByteArray {
            val left = records.copyOf()
            for (i in 0 until records.size / TripFormat.RECORD_BYTES) pointAt(records, i)?.takeIf { it.speedCms != null }?.copy(speedCms = null)?.into(left, i)
            return left
        }

        private fun pointAt(records: ByteArray, i: Int): TripPoint? = TripFormat.record(records, i * TripFormat.RECORD_BYTES) as? TripPoint

        private fun TripPoint.into(records: ByteArray, i: Int) {
            TripFormat.record(this).copyInto(records, i * TripFormat.RECORD_BYTES)
        }
    }
}
