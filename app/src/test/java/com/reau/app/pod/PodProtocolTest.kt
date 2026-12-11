package com.reau.app.pod

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** The pod's frames byte by byte: the CRC, the fixed frames, the PIN, the clock, the call and the replies. The vectors are pod frames that were seen. */
class PodProtocolTest {
    /** A frame from hex text, padded with zeros up to 18 bytes when [pad], with its CRC appended when the text has 18 bytes or fewer and [pad]. */
    private fun hex(text: String): ByteArray = text.trim().split(Regex("\\s+")).map { it.toInt(16).toByte() }.toByteArray()

    private fun padded(text: String): ByteArray = hex(text).let { it + ByteArray(18 - it.size) }

    private fun assertFrame(expected: String, actual: ByteArray) {
        assertEquals(expected, actual.joinToString(" ") { "%02X".format(it) })
    }

    // ---- The CRC ----

    @Test
    fun `the CRC is CCITT-FALSE and the check value of 123456789 is 29B1`() {
        assertEquals(0x29B1, PodProtocol.crc16("123456789".toByteArray()))
    }

    @Test
    fun `the CRC of nothing is the initial value`() {
        assertEquals(0xFFFF, PodProtocol.crc16(ByteArray(0)))
    }

    @Test
    fun `the CRC reads only the range it is given`() {
        val data = byteArrayOf(9, 9, '1'.code.toByte(), '2'.code.toByte(), '3'.code.toByte(), 9)
        assertEquals(PodProtocol.crc16("123".toByteArray()), PodProtocol.crc16(data, 2, 5))
    }

    @Test
    fun `the CRC of a single byte matches a bitwise reference for every byte value`() {
        for (b in 0..255) {
            assertEquals("byte $b", reference(byteArrayOf(b.toByte())), PodProtocol.crc16(byteArrayOf(b.toByte())))
        }
    }

    /** A second, slower implementation, bit by bit, for the property tests. */
    private fun reference(data: ByteArray): Int {
        var crc = 0xFFFF
        for (byte in data) {
            for (bit in 7 downTo 0) {
                val input = (byte.toInt() shr bit) and 1
                val top = (crc shr 15) and 1
                crc = (crc shl 1) and 0xFFFF
                if (input != top) crc = crc xor 0x1021
            }
        }
        return crc
    }

    @Test
    fun `the CRC matches the reference on a few hundred frames`() {
        val random = java.util.Random(20261211)
        repeat(400) {
            val data = ByteArray(random.nextInt(40)).also(random::nextBytes)
            assertEquals(reference(data), PodProtocol.crc16(data))
        }
    }

    @Test
    fun `a sealed frame is 20 bytes and valid, and any single changed byte or bit makes it invalid`() {
        val frame = PodProtocol.seal(padded("10 11 14 00 A7 01 01"))
        assertEquals(20, frame.size)
        assertTrue(PodProtocol.isValid(frame))
        for (i in 0 until 20) {
            for (bit in 0 until 8) {
                val bad = frame.copyOf().also { it[i] = (it[i].toInt() xor (1 shl bit)).toByte() }
                assertFalse("byte $i bit $bit", PodProtocol.isValid(bad))
            }
        }
    }

    @Test
    fun `a frame that is not 20 bytes is not valid`() {
        assertFalse(PodProtocol.isValid(ByteArray(0)))
        assertFalse(PodProtocol.isValid(ByteArray(19)))
        assertFalse(PodProtocol.isValid(ByteArray(21)))
        assertFalse("a good frame with a byte more", PodProtocol.isValid(PodProtocol.pingVersion() + byteArrayOf(0)))
        assertFalse("a good frame with a byte less", PodProtocol.isValid(PodProtocol.pingVersion().copyOf(19)))
    }

    @Test
    fun `the CRC is stored big-endian`() {
        val frame = PodProtocol.seal(byteArrayOf(0x21, 0x01))
        assertEquals(0x50.toByte(), frame[18])
        assertEquals(0xA7.toByte(), frame[19])
    }

    @Test
    fun `a body longer than 18 bytes is refused`() {
        try {
            PodProtocol.seal(ByteArray(19))
            fail("19 bytes must be refused")
        } catch (expected: IllegalArgumentException) {
            assertTrue(expected.message!!.contains("18"))
        }
        assertEquals(20, PodProtocol.seal(ByteArray(18)).size)
        assertEquals(20, PodProtocol.seal(ByteArray(0)).size)
    }

    // ---- The fixed frames ----

    @Test
    fun `the three fixed frames`() {
        assertFrame("21 01 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 50 A7", PodProtocol.showPin())
        assertFrame("21 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 40 45", PodProtocol.resume())
        assertFrame("03 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 45 D9", PodProtocol.pingVersion())
    }

    @Test
    fun `the PIN is ASCII in bytes 1 to 6`() {
        assertFrame("20 31 32 33 34 35 36 00 00 00 00 00 00 00 00 00 00 00 18 18", PodProtocol.pin("123456"))
    }

    @Test
    fun `a short PIN keeps its zeros after it`() {
        val frame = PodProtocol.pin("42")
        assertEquals(0x20, frame[0].toInt())
        assertEquals('4'.code, frame[1].toInt())
        assertEquals('2'.code, frame[2].toInt())
        for (i in 3 until 18) assertEquals("byte $i", 0, frame[i].toInt())
        assertTrue(PodProtocol.isValid(frame))
    }

    @Test
    fun `every PIN of 1 to 6 digits makes a valid frame whose bytes are its digits`() {
        for (pin in listOf("0", "7", "00", "12", "000", "999", "0000", "1234", "00000", "98765", "000000", "999999", "012345")) {
            val frame = PodProtocol.pin(pin)
            assertTrue(pin, PodProtocol.isValid(frame))
            assertEquals(pin, String(frame, 1, pin.length, Charsets.US_ASCII))
            for (i in pin.length + 1 until 18) assertEquals(0, frame[i].toInt())
        }
    }

    @Test
    fun `what is a PIN`() {
        for (ok in listOf("1", "123456", "000000")) assertTrue(ok, PodProtocol.isValidPin(ok))
        for (bad in listOf("", "1234567", "12a456", "12 456", "-1", "１２３", "12.3")) assertFalse(bad, PodProtocol.isValidPin(bad))
    }

    @Test
    fun `a PIN that is not valid is refused`() {
        for (bad in listOf("", "1234567", "abc")) {
            try {
                PodProtocol.pin(bad)
                fail("'$bad' must be refused")
            } catch (expected: IllegalArgumentException) {
                assertTrue(expected.message!!.contains("PIN"))
            }
        }
    }

    // ---- The clock ----

    @Test
    fun `the clock in 24 hours is the hour and the minute`() {
        assertFrame("50 01 37 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 51 A8", PodProtocol.setTime(1, 55))
        assertEquals(0x0D, PodProtocol.setTime(13, 55)[1].toInt())
        assertEquals(0x37, PodProtocol.setTime(13, 55)[2].toInt())
        assertEquals(0, PodProtocol.setTime(13, 55)[3].toInt())
    }

    @Test
    fun `the clock in 24 hours for every minute of the day is the raw hour and minute`() {
        for (h in 0..23) for (m in 0..59) {
            val frame = PodProtocol.setTime(h, m, PodClockFormat.H24)
            assertEquals(0x50, frame[0].toInt())
            assertEquals(h, frame[1].toInt())
            assertEquals(m, frame[2].toInt())
            assertTrue(PodProtocol.isValid(frame))
        }
    }

    @Test
    fun `the clock in 12 hours has the AM or PM flag in the two high bits of the hour`() {
        // 1..11 AM: flag 1, 12 noon and 13..23 PM: flag 2, midnight AM and shown as 12.
        val expected = mapOf(
            0 to 0x4C, 1 to 0x41, 5 to 0x45, 11 to 0x4B, 12 to 0x8C, 13 to 0x81, 14 to 0x82, 17 to 0x85, 23 to 0x8B,
        )
        for ((hour, byte) in expected) assertEquals("hour $hour", byte, PodProtocol.setTime(hour, 30, PodClockFormat.H12)[1].toInt() and 0xFF)
        assertEquals(30, PodProtocol.setTime(9, 30, PodClockFormat.H12)[2].toInt())
    }

    @Test
    fun `the 12-hour hour decodes back for every hour`() {
        for (h in 0..23) {
            val byte = PodProtocol.setTime(h, 0, PodClockFormat.H12)[1].toInt() and 0xFF
            val flag = byte shr 6
            val hour12 = byte and 0x3F
            assertEquals("flag of $h", if (h >= 12) 2 else 1, flag)
            assertEquals("hour of $h", if (h % 12 == 0) 12 else h % 12, hour12)
            assertEquals(h, (hour12 % 12) + if (flag == 2) 12 else 0)
        }
    }

    @Test
    fun `an hour or minute out of range is clamped`() {
        assertEquals(23, PodProtocol.setTime(99, 0)[1].toInt())
        assertEquals(0, PodProtocol.setTime(-4, 0)[1].toInt())
        assertEquals(59, PodProtocol.setTime(0, 99)[2].toInt())
        assertEquals(0, PodProtocol.setTime(0, -1)[2].toInt())
    }

    // ---- Calls ----

    @Test
    fun `the call frames`() {
        assertFrame("40 05 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 ED 5E", PodProtocol.call(PodCallState.RINGING))
        for (state in PodCallState.entries) {
            val frame = PodProtocol.call(state)
            assertEquals(0x40, frame[0].toInt())
            assertEquals(state.code, frame[1].toInt())
            assertTrue(PodProtocol.isValid(frame))
        }
        assertEquals(listOf(1, 2, 3, 4, 5), PodCallState.entries.map { it.code })
    }

    // ---- The compass ----

    @Test
    fun `the compass frames that were seen`() {
        assertFrame("10 11 41 00 00 00 01 FF 00 00 00 FF FF FF 70 00 00 00 CE D1", PodProtocol.compass(PodScreen.Compass(PodCompass.SE, true)))
        assertFrame("10 11 41 00 00 00 01 FF 00 00 00 FF FF FF 80 00 00 00 51 9C", PodProtocol.compass(PodScreen.Compass(PodCompass.SW, true)))
        assertFrame("10 11 41 00 00 00 01 FF 00 00 00 FF FF FF 50 00 00 00 F9 9F", PodProtocol.compass(PodScreen.Compass(PodCompass.NE, true)))
        assertFrame("10 11 41 00 00 00 01 FF 00 00 00 FF FF FF 10 00 00 00 97 03", PodProtocol.compass(PodScreen.Compass(PodCompass.N, true)))
    }

    @Test
    fun `the compass codes`() {
        val codes = mapOf(
            PodCompass.N to 0x10, PodCompass.NE to 0x50, PodCompass.E to 0x20, PodCompass.SE to 0x70,
            PodCompass.S to 0x40, PodCompass.SW to 0x80, PodCompass.W to 0x30, PodCompass.NW to 0x60,
        )
        assertEquals(codes, PodCompass.entries.associateWith { it.code })
        for ((sector, code) in codes) {
            val day = PodProtocol.compass(PodScreen.Compass(sector, false))
            assertEquals(code, day[14].toInt() and 0xFF)
            assertEquals(0, day[6].toInt())
            assertEquals(1, PodProtocol.compass(PodScreen.Compass(sector, true))[6].toInt())
        }
    }

    @Test
    fun `a heading is a sector of 45 degrees centred on the compass points`() {
        val points = listOf(
            0f to PodCompass.N, 45f to PodCompass.NE, 90f to PodCompass.E, 135f to PodCompass.SE,
            180f to PodCompass.S, 225f to PodCompass.SW, 270f to PodCompass.W, 315f to PodCompass.NW, 360f to PodCompass.N,
        )
        for ((deg, sector) in points) {
            assertEquals("$deg", sector, PodCompass.ofHeading(deg))
            assertEquals("$deg-22", sector, PodCompass.ofHeading(deg - 22f))
            assertEquals("$deg+22", sector, PodCompass.ofHeading(deg + 22f))
        }
        assertEquals(PodCompass.NE, PodCompass.ofHeading(22.5f))
        assertEquals(PodCompass.N, PodCompass.ofHeading(22.4f))
        assertEquals(PodCompass.N, PodCompass.ofHeading(337.5f))
        assertEquals(PodCompass.NW, PodCompass.ofHeading(337.4f))
    }

    @Test
    fun `the headings of the captured compass frames`() {
        assertEquals(PodCompass.SE, PodCompass.ofHeading(141f))
        assertEquals(PodCompass.SW, PodCompass.ofHeading(235f))
        assertEquals(PodCompass.NE, PodCompass.ofHeading(51f))
        assertEquals(PodCompass.N, PodCompass.ofHeading(10f))
    }

    @Test
    fun `a heading out of the circle is wrapped and nonsense is north`() {
        assertEquals(PodCompass.E, PodCompass.ofHeading(450f))
        assertEquals(PodCompass.W, PodCompass.ofHeading(-90f))
        assertEquals(PodCompass.S, PodCompass.ofHeading(-540f))
        assertEquals(PodCompass.N, PodCompass.ofHeading(Float.NaN))
        assertEquals(PodCompass.N, PodCompass.ofHeading(Float.POSITIVE_INFINITY))
    }

    @Test
    fun `every whole degree has a sector and the sectors are even`() {
        val counts = HashMap<PodCompass, Int>()
        for (d in 0 until 360) counts.merge(PodCompass.ofHeading(d.toFloat()), 1, Int::plus)
        assertEquals(8, counts.size)
        for ((sector, n) in counts) assertEquals("$sector", 45, n)
    }

    // ---- The status frame ----

    @Test
    fun `the recalculating frame that was seen`() {
        assertFrame("10 11 1C 00 00 01 00 FF 00 00 00 00 00 00 00 00 00 00 F7 82", PodProtocol.status(PodScreen.Status(PodManeuverMap.RECALCULATING, false)))
    }

    @Test
    fun `a status frame is a lone icon, in day or night, with no distance`() {
        for (icon in listOf(PodManeuverMap.RECALCULATING, PodManeuverMap.NO_DATA, PodManeuverMap.LOW_BATTERY)) {
            for (night in listOf(false, true)) {
                val f = PodProtocol.status(PodScreen.Status(icon, night))
                assertEquals(icon, f[2].toInt() and 0xFF)
                assertEquals(0, f[3].toInt())
                assertEquals(0, f[4].toInt())
                assertEquals(1, f[5].toInt())
                assertEquals(if (night) 1 else 0, f[6].toInt())
                assertEquals(0xFF, f[7].toInt() and 0xFF)
                for (i in 8 until 18) assertEquals(0, f[i].toInt())
                assertTrue(PodProtocol.isValid(f))
            }
        }
    }

    // ---- The navigation frame ----

    private fun nav(
        icon: Int, meters: Int, band: Int = 0, night: Boolean = true, next: Int = 0xFF, bottom: PodBottom = PodBottom.None, unit: PodUnit = PodUnit.METERS,
    ) = PodProtocol.nav(PodScreen.Nav(icon, PodDistance(meters, unit), band, night, next, bottom))

    @Test
    fun `the navigation frames that were seen`() {
        assertFrame(
            "10 11 14 00 A7 01 01 FF FF FF 41 00 19 02 00 00 00 00 19 1A",
            nav(0x14, 167, bottom = PodBottom.Total(PodDistance(25, PodUnit.KM_TENTHS))),
        )
        assertFrame(
            "10 11 00 00 44 01 21 FF FF FF 41 11 1C 00 00 00 00 00 30 57",
            nav(0x00, 68, band = 2, bottom = PodBottom.Arrival(17, 28, twelveHour = false)),
        )
        assertFrame(
            "10 11 00 00 44 01 21 FF FF FF 41 85 1C 00 00 00 00 00 6D 13",
            nav(0x00, 68, band = 2, bottom = PodBottom.Arrival(17, 28, twelveHour = true)),
        )
        assertFrame(
            "10 11 14 00 A6 01 01 FF FF FF 41 00 08 00 00 00 00 00 79 DC",
            nav(0x14, 166, bottom = PodBottom.Remaining(0, 8)),
        )
    }

    @Test
    fun `the navigation frame carries a field in each byte`() {
        val f = nav(0x2A, 0x1234, band = 6, night = false, next = 0x15, bottom = PodBottom.Total(PodDistance(0xABCD, PodUnit.FEET)), unit = PodUnit.MILE_TENTHS)
        assertEquals(0x10, f[0].toInt())
        assertEquals(0x11, f[1].toInt())
        assertEquals(0x2A, f[2].toInt())
        assertEquals(0x12, f[3].toInt())
        assertEquals(0x34, f[4].toInt())
        assertEquals(3, f[5].toInt())
        assertEquals(0x60, f[6].toInt() and 0xFF)
        assertEquals(0x15, f[7].toInt())
        assertEquals(0xFF, f[8].toInt() and 0xFF)
        assertEquals(0xFF, f[9].toInt() and 0xFF)
        assertEquals(0x41, f[10].toInt())
        assertEquals(0xAB, f[11].toInt() and 0xFF)
        assertEquals(0xCD, f[12].toInt() and 0xFF)
        assertEquals(4, f[13].toInt())
        for (i in 14 until 18) assertEquals("byte $i", 0, f[i].toInt())
    }

    /** What a pod would read back out of a navigation frame, the other way round from [PodProtocol.nav]. */
    private data class Read(val icon: Int, val value: Int, val unit: Int, val band: Int, val night: Int, val next: Int, val b11: Int, val b12: Int, val b13: Int)

    private fun read(f: ByteArray): Read {
        fun u(i: Int) = f[i].toInt() and 0xFF
        return Read(u(2), (u(3) shl 8) or u(4), u(5), u(6) shr 4, u(6) and 0x0F, u(7), u(11), u(12), u(13))
    }

    @Test
    fun `every icon and every distance value round-trips through the frame`() {
        for (icon in 0..255) {
            val r = read(nav(icon, 1000 + icon * 7))
            assertEquals(icon, r.icon)
            assertEquals(1000 + icon * 7, r.value)
        }
        for (value in listOf(0, 1, 9, 10, 99, 100, 255, 256, 999, 1000, 4095, 4096, 32767, 32768, 65534, 65535)) {
            assertEquals(value, read(nav(0x14, value)).value)
        }
    }

    @Test
    fun `a distance value is limited to 16 bits`() {
        assertEquals(0xFFFF, read(nav(0x14, 70_000)).value)
        assertEquals(0, read(nav(0x14, -5)).value)
    }

    @Test
    fun `every unit, band, night and next arrow lands in its byte`() {
        for (unit in PodUnit.entries) for (band in 0..15) for (night in listOf(false, true)) for (next in listOf(0, 1, 0x28, 0x2C, 0xFF)) {
            val r = read(nav(0x15, 100, band = band, night = night, next = next, unit = unit))
            assertEquals(unit.code, r.unit)
            assertEquals(band, r.band)
            assertEquals(if (night) 1 else 0, r.night)
            assertEquals(next, r.next)
        }
    }

    @Test
    fun `a band outside the nibble is clamped`() {
        assertEquals(15, read(nav(0x14, 1, band = 99)).band)
        assertEquals(0, read(nav(0x14, 1, band = -3)).band)
    }

    @Test
    fun `every navigation frame is valid and 20 bytes`() {
        for (icon in 0..255 step 5) for (value in listOf(0, 500, 65535)) {
            val f = nav(icon, value, band = icon % 16, night = icon % 2 == 0, next = icon)
            assertEquals(20, f.size)
            assertTrue(PodProtocol.isValid(f))
        }
    }

    // ---- The bottom line ----

    @Test
    fun `no bottom line is three FF`() {
        val r = read(nav(0x14, 1, bottom = PodBottom.None))
        assertEquals(listOf(0xFF, 0xFF, 0xFF), listOf(r.b11, r.b12, r.b13))
    }

    @Test
    fun `the total distance is the value then the unit`() {
        val r = read(nav(0x14, 1, bottom = PodBottom.Total(PodDistance(229, PodUnit.KM_TENTHS))))
        assertEquals(listOf(0x00, 0xE5, 2), listOf(r.b11, r.b12, r.b13))
        val big = read(nav(0x14, 1, bottom = PodBottom.Total(PodDistance(70_000, PodUnit.METERS))))
        assertEquals(listOf(0xFF, 0xFF, 1), listOf(big.b11, big.b12, big.b13))
    }

    @Test
    fun `the arrival in 24 hours is the hour and the minute for every minute of the day`() {
        for (h in 0..23) for (m in 0..59) {
            val r = read(nav(0x14, 1, bottom = PodBottom.Arrival(h, m, twelveHour = false)))
            assertEquals(listOf(h, m, 0), listOf(r.b11, r.b12, r.b13))
        }
    }

    @Test
    fun `the arrival in 12 hours has AM 40 and PM 80 with the hour as 1 to 12, for every minute of the day`() {
        for (h in 0..23) for (m in 0..59) {
            val r = read(nav(0x14, 1, bottom = PodBottom.Arrival(h, m, twelveHour = true)))
            val hour12 = if (h % 12 == 0) 12 else h % 12
            assertEquals("$h:$m", listOf((if (h >= 12) 0x80 else 0x40) or hour12, m, 0), listOf(r.b11, r.b12, r.b13))
        }
    }

    @Test
    fun `the arrival that was seen in 12 hours is 5 28 PM`() {
        val r = read(nav(0x00, 68, bottom = PodBottom.Arrival(17, 28, twelveHour = true)))
        assertEquals(0x85, r.b11)
        assertEquals(0x1C, r.b12)
    }

    @Test
    fun `the time left is the hours then the minutes`() {
        for ((h, m) in listOf(0 to 0, 0 to 8, 0 to 59, 1 to 0, 2 to 35, 12 to 59, 255 to 59)) {
            val r = read(nav(0x14, 1, bottom = PodBottom.Remaining(h, m)))
            assertEquals(listOf(h, m, 0), listOf(r.b11, r.b12, r.b13))
        }
        assertEquals(255, read(nav(0x14, 1, bottom = PodBottom.Remaining(999, 0))).b11)
        assertEquals(59, read(nav(0x14, 1, bottom = PodBottom.Remaining(0, 99))).b12)
    }

    // ---- Screens ----

    @Test
    fun `a screen is its frame and the clock is none`() {
        assertNull(PodProtocol.screen(PodScreen.Clock))
        val navScreen = PodScreen.Nav(0x14, PodDistance(10, PodUnit.METERS), 0, false, 0xFF, PodBottom.None)
        assertArrayEquals(PodProtocol.nav(navScreen), PodProtocol.screen(navScreen))
        val status = PodScreen.Status(0x1C, true)
        assertArrayEquals(PodProtocol.status(status), PodProtocol.screen(status))
        val compass = PodScreen.Compass(PodCompass.W, false)
        assertArrayEquals(PodProtocol.compass(compass), PodProtocol.screen(compass))
    }

    // ---- Distances ----

    @Test
    fun `a metric distance is metres under a kilometre and tenths of a kilometre from there`() {
        val cases = listOf(
            0 to PodDistance(0, PodUnit.METERS), 1 to PodDistance(1, PodUnit.METERS), 68 to PodDistance(68, PodUnit.METERS),
            167 to PodDistance(167, PodUnit.METERS), 999 to PodDistance(999, PodUnit.METERS),
            1000 to PodDistance(10, PodUnit.KM_TENTHS), 1049 to PodDistance(10, PodUnit.KM_TENTHS), 1050 to PodDistance(11, PodUnit.KM_TENTHS),
            2500 to PodDistance(25, PodUnit.KM_TENTHS), 22_900 to PodDistance(229, PodUnit.KM_TENTHS), 100_000 to PodDistance(1000, PodUnit.KM_TENTHS),
            6_553_500 to PodDistance(65_535, PodUnit.KM_TENTHS), 9_000_000 to PodDistance(65_535, PodUnit.KM_TENTHS),
        )
        for ((m, expected) in cases) assertEquals("$m m", expected, PodProtocol.distanceOf(m))
    }

    @Test
    fun `an unknown distance is zero metres in either system`() {
        assertEquals(PodDistance.ZERO, PodProtocol.distanceOf(-1))
        assertEquals(PodDistance(0, PodUnit.FEET), PodProtocol.distanceOf(-1, imperial = true))
    }

    @Test
    fun `an imperial distance is feet up to 550 of them and then tenths of a mile`() {
        assertEquals(PodDistance(0, PodUnit.FEET), PodProtocol.distanceOf(0, imperial = true))
        assertEquals(PodDistance(33, PodUnit.FEET), PodProtocol.distanceOf(10, imperial = true))
        assertEquals(PodDistance(328, PodUnit.FEET), PodProtocol.distanceOf(100, imperial = true))
        assertEquals(PodDistance(551, PodUnit.FEET).unit, PodUnit.FEET)
        assertEquals(PodDistance(548, PodUnit.FEET), PodProtocol.distanceOf(167, imperial = true))
        assertEquals(PodUnit.MILE_TENTHS, PodProtocol.distanceOf(168, imperial = true).unit)
        assertEquals(PodDistance(10, PodUnit.MILE_TENTHS), PodProtocol.distanceOf(1609, imperial = true))
        assertEquals(PodDistance(2, PodUnit.MILE_TENTHS), PodProtocol.distanceOf(300, imperial = true))
        assertEquals(PodDistance(65_535, PodUnit.MILE_TENTHS), PodProtocol.distanceOf(50_000_000, imperial = true))
    }

    @Test
    fun `the metric distance never goes down as the metres go up`() {
        var last = -1.0
        for (m in 0..200_000 step 7) {
            val d = PodProtocol.distanceOf(m)
            val metres = if (d.unit == PodUnit.METERS) d.value.toDouble() else d.value * 100.0
            assertTrue("$m", metres >= last - 50)
            assertTrue(metres <= m + 50)
            last = metres
        }
    }

    @Test
    fun `the units are numbered as the pod reads them`() {
        assertEquals(listOf(1, 2, 3, 4), PodUnit.entries.map { it.code })
        for (u in PodUnit.entries) assertEquals(u, PodUnit.ofCode(u.code))
        assertNull(PodUnit.ofCode(0))
        assertNull(PodUnit.ofCode(5))
    }

    // ---- Replies ----

    private fun reply(vararg bytes: Int): ByteArray = PodProtocol.seal(ByteArray(bytes.size) { bytes[it].toByte() })

    @Test
    fun `the replies of the pod`() {
        assertEquals(PodReply.Unexpected02, PodProtocol.parse(reply(0x02)))
        assertEquals(PodReply.NavAck, PodProtocol.parse(reply(0x10)))
        assertEquals(PodReply.TimeAck, PodProtocol.parse(reply(0x50)))
        assertEquals(PodReply.Auth(true), PodProtocol.parse(reply(0x20, 1)))
        assertEquals(PodReply.Auth(false), PodProtocol.parse(reply(0x20, 0)))
        assertEquals(PodReply.Auth(false), PodProtocol.parse(reply(0x20, 2)))
        assertEquals(PodReply.Session(0), PodProtocol.parse(reply(0x21, 0)))
        assertEquals(PodReply.Session(1), PodProtocol.parse(reply(0x21, 1)))
        assertEquals(PodReply.Unknown(0x77), PodProtocol.parse(reply(0x77, 1)))
    }

    @Test
    fun `the version is three bytes, in hex, with the third one kept`() {
        val v = PodProtocol.parse(reply(0x03, 0x01, 0x23, 0x45)) as PodReply.Version
        assertEquals(1, v.major)
        assertEquals(0x23, v.minor)
        assertEquals(0x45, v.third)
        assertEquals("01.23.45", v.text)
        assertEquals("10.0A", PodReply.Version(0x10, 0x0A).text)
        assertEquals("10.0A.0F", PodReply.Version(0x10, 0x0A, 0x0F).text)
    }

    @Test
    fun `the unexpected first bytes of the update channel are told apart and never taken for anything else`() {
        assertEquals(PodReply.Unexpected02, PodProtocol.parse(reply(0x02, 1)))
        for (op in 0x04..0x0A) assertEquals("op $op", PodReply.UpdateChannel(op), PodProtocol.parse(reply(op, 1)))
        assertEquals(PodReply.Unknown(0x0B), PodProtocol.parse(reply(0x0B)))
        assertEquals(PodReply.Unknown(0x01), PodProtocol.parse(reply(0x01)))
    }

    @Test
    fun `the serial is the ASCII up to the first zero, 9 characters at most, and its text is never printed`() {
        assertEquals(PodReply.Serial("AB12"), PodProtocol.parse(reply(0x30, 'A'.code, 'B'.code, '1'.code, '2'.code)))
        assertEquals(PodReply.Serial("ABCDEFGHI"), PodProtocol.parse(reply(0x30, *"ABCDEFGHIJK".map { it.code }.toIntArray())))
        assertEquals(PodReply.Serial(""), PodProtocol.parse(reply(0x30)))
        assertEquals("Serial(hidden)", PodReply.Serial("ABCDEFGHI").toString())
    }

    @Test
    fun `a whole frame with a bad CRC is corrupt, whatever it says`() {
        for (i in 0 until 20) {
            val frame = reply(0x20, 1).also { it[i] = (it[i].toInt() xor 0x5A).toByte() }
            assertEquals("byte $i", PodReply.Corrupt, PodProtocol.parse(frame))
        }
    }

    @Test
    fun `a short reply is read by its opcode, with no CRC to check`() {
        assertEquals(PodReply.Auth(true), PodProtocol.parse(byteArrayOf(0x20, 0x01)))
        assertEquals(PodReply.Unexpected02, PodProtocol.parse(byteArrayOf(0x02)))
        assertEquals(PodReply.Version(1, 2), PodProtocol.parse(byteArrayOf(0x03, 0x01, 0x02)))
        assertEquals(PodReply.Version(1, 2, 3), PodProtocol.parse(byteArrayOf(0x03, 0x01, 0x02, 0x03)))
    }

    @Test
    fun `an empty reply, or one too short for its opcode, is malformed`() {
        assertEquals(PodReply.Malformed, PodProtocol.parse(ByteArray(0)))
        assertEquals(PodReply.Malformed, PodProtocol.parse(byteArrayOf(0x20)))
        assertEquals(PodReply.Malformed, PodProtocol.parse(byteArrayOf(0x21)))
        assertEquals(PodReply.Malformed, PodProtocol.parse(byteArrayOf(0x03, 0x01)))
    }

    @Test
    fun `the echo of the resume handshake reads as a session reply`() {
        assertEquals(PodReply.Session(0), PodProtocol.parse(PodProtocol.resume()))
        assertEquals(PodReply.Session(1), PodProtocol.parse(PodProtocol.showPin()))
    }
}
