package com.reau.app.trips

import com.reau.app.fuzz.Seeded
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The bytes of a trip's file: what goes in comes out, and nothing damaged comes out as a point. */
class TripFormatTest {
    private val point = TripPoint(TripKind.MOVE, 65_432, -101_250_000, 202_500_000, speedCms = 1_234, altitudeHalfM = -61, errorM = 8, altitudeErrorM = 12)
    private val totals = TripTotals(41_700, 41_000, 2_760_000, 360_000, 60_000, 2_694, 320)
    private val header = TripHeader(-180, -120, totals, covered = 65_020)

    private fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it) }

    @Test
    fun `the files of today are read for ever`() {
        // The very bytes: a change here is a change of the format, which then needs another version and a reader for both.
        assertEquals("0000ff98f9f70c300c11e7a004d2ffc3080c0185", hex(TripFormat.record(point)))
        assertEquals("0000ff98ffffff88000000000000000000000435", hex(TripFormat.record(TripOffset(65_432, -120))))
        assertEquals("525452500101ff4cff880000fdfc0000a2e40000a028002a1d4000057e400000ea6000000a8600000140000000000000000000000000000000000000df8b0c99", hex(TripFormat.header(header)))
    }

    @Test
    fun `what goes in comes out`() {
        val random = Seeded.random(1)
        fun some(range: IntRange) = range.first + random.nextInt(range.last - range.first + 1)
        fun maybe(range: IntRange) = some(range).takeIf { random.nextInt(4) > 0 }
        repeat(Seeded.ROUNDS) {
            val record: TripRecord = if (it % 10 == 0) TripOffset(some(0..600_000_000), some(-900..900)) else TripPoint(
                TripKind.entries[random.nextInt(3)], some(0..604_800_000), some(-900_000_000..900_000_000), some(-999_999_999..999_999_999),
                maybe(0..7_000), maybe(-2_000..20_000), some(0..254), maybe(0..254),
            )
            val bytes = TripFormat.record(record)
            assertEquals(TripFormat.RECORD_BYTES, bytes.size)
            assertEquals(record, TripFormat.record(ByteArray(7) + bytes, 7))
        }
        for (wanted in listOf(header, TripHeader(0), TripHeader(840, -720, TripTotals(climbM = 0), 0, rules = 200))) {
            val bytes = TripFormat.header(wanted)
            assertEquals(TripFormat.HEADER_BYTES, bytes.size)
            assertEquals(wanted, TripFormat.header(bytes))
        }
    }

    @Test
    fun `any byte changed is seen, in a record and in the header`() {
        val record = TripFormat.record(point)
        for (at in record.indices) for (change in 1..255) {
            val bad = record.copyOf().also { it[at] = (it[at].toInt() xor change).toByte() }
            assertNull("byte $at", TripFormat.record(bad, 0))
        }
        val top = TripFormat.header(header)
        for (at in top.indices) for (change in listOf(1, 0x80, 0xFF)) {
            val bad = top.copyOf().also { it[at] = (it[at].toInt() xor change).toByte() }
            assertNull("byte $at", TripFormat.header(bad))
            assertFalse("byte $at", TripFormat.isNewer(bad))
        }
    }

    @Test
    fun `what a power cut leaves is no point`() {
        assertNull(TripFormat.record(ByteArray(20), 0))
        assertNull(TripFormat.record(ByteArray(20) { -1 }, 0))
        assertNull(TripFormat.header(ByteArray(64)))
        assertNull("too short", TripFormat.header(TripFormat.header(header).copyOf(63)))
        assertNull(TripFormat.header(ByteArray(0)))
    }

    @Test
    fun `a whole record that says nonsense is no point`() {
        for (odd in listOf(point.copy(tMs = -1), point.copy(latE7 = 900_000_001), point.copy(latE7 = -900_000_001), point.copy(lonE7 = 1_800_000_001), point.copy(lonE7 = -1_800_000_001))) {
            assertNull(TripFormat.record(TripFormat.record(odd), 0))
        }
        assertNotNull(TripFormat.record(TripFormat.record(point.copy(latE7 = -900_000_000, lonE7 = 1_800_000_000)), 0))
    }

    @Test
    fun `a file of a later version says so, and gives no header`() {
        val later = TripFormat.header(header).also { it[4] = 2 }
        java.nio.ByteBuffer.wrap(later).putInt(60, java.util.zip.CRC32().apply { update(later, 0, 60) }.value.toInt())
        assertTrue(TripFormat.isNewer(later))
        assertNull(TripFormat.header(later))
        assertFalse(TripFormat.isNewer(TripFormat.header(header)))
    }

    @Test
    fun `any bytes give a point, or nothing, and never an error`() {
        val random = Seeded.random(2)
        repeat(Seeded.ROUNDS) {
            val bytes = ByteArray(64).also(random::nextBytes)
            TripFormat.header(bytes)
            TripFormat.isNewer(bytes)
            for (at in 0..44) (TripFormat.record(bytes, at) as? TripPoint)?.let { found ->
                assertTrue(found.lat in -90.0..90.0 && found.lon in -180.0..180.0 && found.tMs >= 0)
            }
        }
    }
}
