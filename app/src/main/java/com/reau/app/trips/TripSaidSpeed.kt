package com.reau.app.trips

/**
 * The speeds that the points of a GPX track say, held against the way between them. GPX has them in metres per second; a program that writes them in another unit, or a zero in each point, would have REau show as read
 * what the bike never did.
 */
internal class TripSaidSpeed {
    private var way = 0.0
    private var said = 0.0

    /** The way [from] one point [to] the next. */
    fun add(from: TripPoint, to: TripPoint) {
        val seconds = (to.tMs - from.tMs) / 1_000.0
        val cms = to.speedCms ?: return
        val meters = TripGeo.meters(from, to)
        // A jump of the GPS, or a stretch with none, is of no matter to the speeds.
        if (to.kind == TripKind.JUMP || seconds > LONGEST_S || meters > seconds * TripRules.MOST_MPS) return
        way += meters
        said += cms / CMS_PER_MPS * seconds
    }

    /** Whether they come to about the way that was made. */
    val holds: Boolean get() = said in way / MOST_APART..way * MOST_APART

    companion object {
        /** Written in knots they would be 1.9 times the way, in miles per hour 2.2 and in kilometres per hour 3.6. */
        private const val MOST_APART = 1.6
        private const val CMS_PER_MPS = 100.0
        private const val LONGEST_S = 60.0

        /** The [records] of a trip with no speed in them. */
        fun without(records: ByteArray): ByteArray {
            val left = records.copyOf()
            for (at in records.indices step TripFormat.RECORD_BYTES) {
                val point = TripFormat.record(records, at) as? TripPoint ?: continue
                if (point.speedCms != null) TripFormat.record(point.copy(speedCms = null)).copyInto(left, at)
            }
            return left
        }
    }
}
