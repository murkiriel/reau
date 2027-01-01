package com.reau.app.trips

import java.nio.ByteBuffer
import java.util.zip.CRC32

/** What one record of a trip's file says. */
internal sealed interface TripRecord

/** From [tMs] on, the phone's clock was [minutes] ahead of UTC: a trip may cross a border, or the night the clock changes. */
internal data class TripOffset(val tMs: Int, val minutes: Int) : TripRecord

/**
 * The first bytes of a trip's file: what the list shows, so that it opens no more than these. [totals] are those of the first [covered] bytes of records, by the rules of version [rules]; if the file has another
 * length (it was still being written when the app ended: [WRITING]) or the rules changed, they are worked out again from the points.
 */
internal data class TripHeader(
    val startOffsetMin: Int,
    val endOffsetMin: Int = startOffsetMin,
    val totals: TripTotals = TripTotals(),
    val covered: Int = WRITING,
    val rules: Int = TripRules.VERSION,
) {
    companion object {
        const val WRITING = -1
    }
}

/**
 * The bytes of a trip's file: a header of [HEADER_BYTES] and after it records of [RECORD_BYTES], only added at the end while it is recorded. One second of ride is one record, 72 kB an hour. Each record says by itself whether it
 * is whole, so an app ended in the middle of a write loses the last ones and nothing else, and no number is ever read from a text (a parser's error has the text in its message). The header may be written over in place;
 * if it is damaged, the records have all it had. In every version to come the first bytes keep the mark, the version and, at the end of them, their sum.
 */
internal object TripFormat {
    const val VERSION = 1
    const val HEADER_BYTES = 64
    const val RECORD_BYTES = 20

    /** "RTRP". */
    private const val MARK = 0x52545250
    private const val SUM_AT = HEADER_BYTES - Int.SIZE_BYTES
    private const val NO_CLIMB = -1

    /** After the codes of [TripKind], for [TripOffset]. */
    private const val OFFSET_CODE = 4
    private const val SPEED_AT = 3 * Int.SIZE_BYTES
    private const val KIND_AT = RECORD_BYTES - 2
    private const val CHECK_AT = RECORD_BYTES - 1
    private const val NO_SPEED = 0xFFFF
    private const val NO_ALTITUDE = Short.MIN_VALUE.toInt()
    private const val NO_ERROR = 0xFF
    private const val MOST_LAT_E7 = 900_000_000
    private const val MOST_LON_E7 = 1_800_000_000

    fun header(header: TripHeader): ByteArray {
        val bytes = ByteBuffer.allocate(HEADER_BYTES).putInt(MARK).put(VERSION.toByte()).put(header.rules.toByte())
        bytes.putShort(header.startOffsetMin.toShort()).putShort(header.endOffsetMin.toShort()).putInt(header.covered)
        with(header.totals) {
            bytes.putInt(meters).putInt(movingMeters).putInt(movingMs).putInt(standingMs).putInt(lostMs).putInt(topCms).putInt(climbM ?: NO_CLIMB)
        }
        return bytes.putInt(SUM_AT, sumOf(bytes.array())).array()
    }

    /** The header in the first bytes of a file, or null when they are damaged or of a newer version ([isNewer]). */
    fun header(bytes: ByteArray): TripHeader? {
        if (!isWhole(bytes) || isNewer(bytes)) return null
        val at = ByteBuffer.wrap(bytes, Int.SIZE_BYTES + 1, HEADER_BYTES - Int.SIZE_BYTES - 1)
        val rules = at.get().toInt() and 0xFF
        val start = at.short.toInt()
        val end = at.short.toInt()
        val covered = at.int
        val totals = TripTotals(at.int, at.int, at.int, at.int, at.int, at.int, at.int.takeIf { it != NO_CLIMB })
        return TripHeader(start, end, totals, covered, rules)
    }

    /** Whether a later version of REau wrote this file (the rider went back to an older one): it is not read, and not touched. */
    fun isNewer(bytes: ByteArray): Boolean = isWhole(bytes) && bytes[Int.SIZE_BYTES] > VERSION

    private fun isWhole(bytes: ByteArray): Boolean =
        bytes.size >= HEADER_BYTES && ByteBuffer.wrap(bytes).run { getInt(0) == MARK && getInt(SUM_AT) == sumOf(bytes) }

    private fun sumOf(bytes: ByteArray): Int = CRC32().apply { update(bytes, 0, SUM_AT) }.value.toInt()

    fun record(record: TripRecord): ByteArray {
        val bytes = ByteBuffer.allocate(RECORD_BYTES)
        when (record) {
            is TripPoint -> with(record) {
                bytes.putInt(tMs).putInt(latE7).putInt(lonE7).putShort((speedCms ?: NO_SPEED).toShort()).putShort((altitudeHalfM ?: NO_ALTITUDE).toShort())
                bytes.put(errorM.toByte()).put((altitudeErrorM ?: NO_ERROR).toByte()).put(kind.code.toByte())
            }
            is TripOffset -> bytes.putInt(record.tMs).putInt(record.minutes).put(KIND_AT, OFFSET_CODE.toByte())
        }
        return bytes.put(CHECK_AT, checkOf(bytes.array(), 0)).array()
    }

    /** Whether the byte [at] of some records is of a speed, or of the check of its record, which changes with it. */
    fun isSpeed(at: Int): Boolean = (at % RECORD_BYTES).let { it == SPEED_AT || it == SPEED_AT + 1 || it == CHECK_AT }

    /** The record at [at] of [bytes], or null when it is not a whole one. */
    fun record(bytes: ByteArray, at: Int): TripRecord? {
        if (checkOf(bytes, at) != bytes[at + CHECK_AT]) return null
        val from = ByteBuffer.wrap(bytes, at, RECORD_BYTES)
        val tMs = from.int
        val code = bytes[at + KIND_AT].toInt()
        return when {
            tMs < 0 -> null
            code == OFFSET_CODE -> TripOffset(tMs, from.int)
            else -> TripKind.of(code)?.let { point(it, tMs, from) }
        }
    }

    private fun point(kind: TripKind, tMs: Int, from: ByteBuffer): TripPoint? {
        val lat = from.int
        val lon = from.int
        if (lat !in -MOST_LAT_E7..MOST_LAT_E7 || lon !in -MOST_LON_E7..MOST_LON_E7) return null
        return TripPoint(
            kind, tMs, lat, lon,
            speedCms = (from.short.toInt() and 0xFFFF).takeIf { it != NO_SPEED },
            altitudeHalfM = from.short.toInt().takeIf { it != NO_ALTITUDE },
            errorM = from.get().toInt() and 0xFF,
            altitudeErrorM = (from.get().toInt() and 0xFF).takeIf { it != NO_ERROR },
        )
    }

    /** The CRC-8 (polynomial 0x2F, never 0 for a record of zeros) of the record at [at], its own byte aside. */
    private fun checkOf(bytes: ByteArray, at: Int): Byte {
        var sum = 0xFF
        for (i in at until at + CHECK_AT) {
            sum = sum xor (bytes[i].toInt() and 0xFF)
            repeat(Byte.SIZE_BITS) { sum = if (sum and 0x80 != 0) (sum shl 1 xor 0x2F) and 0xFF else sum shl 1 }
        }
        return sum.toByte()
    }
}
