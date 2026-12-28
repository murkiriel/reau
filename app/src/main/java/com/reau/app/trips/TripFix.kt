package com.reau.app.trips

import kotlin.math.roundToInt

/**
 * One reading of the phone's GPS, with no Android in it. [atMs] is the time of the reading itself on the clock that counts from the phone's start (never the time of day, which the network sets in the
 * middle of a ride). What the phone did not say is null.
 *
 * It never says where it is in a text (nor does [TripPoint]): an exception's message goes whole into the crash report, and from there into the zip the rider shares.
 */
internal data class TripFix(
    val atMs: Long,
    val lat: Double,
    val lon: Double,
    val errorM: Float?,
    val speedMps: Float? = null,
    val altitudeM: Double? = null,
    val altitudeErrorM: Float? = null,
) {
    override fun toString(): String = "TripFix"
}

/** What a [TripPoint] says of the bike. [code] is its byte in a trip's file: a code never changes and is never used for something else, and 0 is none (a stretch of zeros is no point). */
internal enum class TripKind(val code: Int) {
    /** It moves through here. */
    MOVE(1),

    /** It stopped here; until the next point it stands. */
    STOP(2),

    /** It moves here, at a place the GPS changed to all at once: how it came from the point before is not known. */
    JUMP(3),
    ;

    companion object {
        fun of(code: Int): TripKind? = entries.firstOrNull { it.code == code }
    }
}

/** What the readings said of the movement ([TripMotion]), before it belongs to a trip. */
internal data class TripMark(val kind: TripKind, val fix: TripFix)

/**
 * One point of a trip, as its file keeps it: whole numbers, so what is worked out while the trip is recorded is what the file gives later, to the last metre. [tMs] counts from the trip's start; the place is
 * in ten-millionths of a degree (a centimetre). The speed is in cm/s, the altitude in half metres and the errors in metres.
 */
internal data class TripPoint(
    val kind: TripKind,
    val tMs: Int,
    val latE7: Int,
    val lonE7: Int,
    val speedCms: Int? = null,
    val altitudeHalfM: Int? = null,
    val errorM: Int = 0,
    val altitudeErrorM: Int? = null,
) : TripRecord {
    val lat: Double get() = latE7 / E7
    val lon: Double get() = lonE7 / E7

    override fun toString(): String = "TripPoint $kind"

    companion object {
        private const val E7 = 1e7
        private const val CMS_PER_MPS = 100
        private const val HALF_METRES = 2.0
        private const val MOST_ERROR = 254

        /** [mark] as a point of the trip that started at [startMs] (the clock of [TripFix.atMs]); a speed or an altitude that says nothing is left out ([TripRules.speedOf], [TripRules.altitudeOf]). */
        fun of(mark: TripMark, startMs: Long): TripPoint = with(mark.fix) {
            TripPoint(
                kind = mark.kind,
                tMs = (atMs - startMs).toInt(),
                latE7 = (lat * E7).roundToInt(),
                lonE7 = (lon * E7).roundToInt(),
                speedCms = TripRules.speedOf(this)?.let { (it * CMS_PER_MPS).roundToInt() },
                altitudeHalfM = TripRules.altitudeOf(this)?.let { (it * HALF_METRES).roundToInt() },
                errorM = metres(errorM) ?: MOST_ERROR,
                altitudeErrorM = metres(altitudeErrorM),
            )
        }

        private fun metres(error: Float?): Int? = error?.takeIf { it.isFinite() && it >= 0f }?.let { minOf(it, MOST_ERROR.toFloat()).roundToInt() }
    }
}
