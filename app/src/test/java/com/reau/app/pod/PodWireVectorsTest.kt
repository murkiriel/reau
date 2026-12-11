package com.reau.app.pod

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Frames seen on the wire, from captures of a real pod and of the app that talks to it: the frames they say are the frames built here, byte by byte. */
class PodWireVectorsTest {
    private fun hex(text: String): ByteArray = text.trim().split(Regex("\\s+")).map { it.toInt(16).toByte() }.toByteArray()

    private fun frame(head: String, crc: String): ByteArray = hex(head).let { it + ByteArray(18 - it.size) } + hex(crc)

    private val partida = PodScreen.Nav(
        icon = 0x3C, distance = PodDistance(0, PodUnit.METERS), proximity = 4, night = false, next = 0x14,
        bottom = PodBottom.Total(PodDistance(51, PodUnit.KM_TENTHS)), layout = PodNavLayout.REPEATED,
    )

    @Test
    fun `the departure frame, by day, with the distance repeated and the flag 1`() {
        assertArrayEquals(frame("10 11 3C 00 00 01 40 14 00 00 11 00 33 02", "0E 2F"), PodProtocol.nav(partida))
    }

    @Test
    fun `the same by night with the arrival at 3 56 PM, and a minute later`() {
        val night = partida.copy(night = true, bottom = PodBottom.Arrival(15, 56, twelveHour = true))
        assertArrayEquals(frame("10 11 3C 00 00 01 41 14 00 00 11 83 38", "F9 00"), PodProtocol.nav(night))
        val later = night.copy(bottom = PodBottom.Arrival(15, 57, twelveHour = true))
        assertArrayEquals(frame("10 11 3C 00 00 01 41 14 00 00 11 83 39", "BC A0"), PodProtocol.nav(later))
    }

    @Test
    fun `the flag of byte 10 is 2 from 1 m to 60 m and 1 outside, in metres only`() {
        fun b10(value: Int, unit: PodUnit) = PodProtocol.nav(partida.copy(distance = PodDistance(value, unit)))[10].toInt() and 0xFF
        assertEquals(0x11, b10(0, PodUnit.METERS))
        assertEquals(0x12, b10(1, PodUnit.METERS))
        assertEquals(0x12, b10(60, PodUnit.METERS))
        assertEquals(0x11, b10(61, PodUnit.METERS))
        assertEquals(0x11, b10(500, PodUnit.METERS))
        assertEquals(0x21, b10(5, PodUnit.KM_TENTHS))
        assertEquals(0x31, b10(5, PodUnit.MILE_TENTHS))
        assertEquals(0x41, b10(5, PodUnit.FEET))
    }

    @Test
    fun `the repeated form repeats the distance in bytes 8 and 9`() {
        for (value in listOf(0, 1, 59, 60, 61, 255, 256, 999, 4_660, 65_535)) {
            val f = PodProtocol.nav(partida.copy(distance = PodDistance(value, PodUnit.METERS)))
            assertEquals(f[3], f[8])
            assertEquals(f[4], f[9])
        }
    }

    @Test
    fun `the form we send, with FF FF 41, for the same departure`() {
        assertArrayEquals(frame("10 11 3C 00 00 01 40 14 FF FF 41 00 33 02", "24 72"), PodProtocol.nav(partida.copy(layout = PodNavLayout.FILLER)))
    }

    @Test
    fun `the clock of 15 41 in 12 hours`() {
        assertArrayEquals(frame("50 83 29", "72 50"), PodProtocol.setTime(15, 41, PodClockFormat.H12))
    }

    @Test
    fun `the clock for the hours of the wire, in 12 hours`() {
        val bytes = mapOf(15 to 0x83, 21 to 0x89, 22 to 0x8A, 23 to 0x8B, 0 to 0x4C)
        for ((hour, byte) in bytes) assertEquals("hour $hour", byte, PodProtocol.setTime(hour, 8, PodClockFormat.H12)[1].toInt() and 0xFF)
    }

    @Test
    fun `the clock at 00 08 and at noon in 12 hours`() {
        assertArrayEquals(frame("50 4C 08", "E1 D2"), PodProtocol.setTime(0, 8, PodClockFormat.H12))
        assertArrayEquals(frame("50 8C 00", "78 5B"), PodProtocol.setTime(12, 0, PodClockFormat.H12))
    }

    @Test
    fun `the request for the serial`() {
        assertArrayEquals(frame("30 00", "42 8B"), PodProtocol.serialRequest())
    }

    @Test
    fun `the pod takes the PIN`() {
        val answer = frame("20 01", "A0 96")
        assertTrue(PodProtocol.isValid(answer))
        assertEquals(PodReply.Auth(true), PodProtocol.parse(answer))
    }

    @Test
    fun `the two versions a pod has said`() {
        val old = frame("03 07 05 01", "B1 7D")
        val newer = frame("03 12 10 01", "F7 EA")
        assertTrue(PodProtocol.isValid(old))
        assertTrue(PodProtocol.isValid(newer))
        assertEquals("07.05.01", (PodProtocol.parse(old) as PodReply.Version).text)
        assertEquals("12.10.01", (PodProtocol.parse(newer) as PodReply.Version).text)
        assertEquals(PodReply.Version(7, 5, 1), PodProtocol.parse(old))
    }

    @Test
    fun `a roundabout, exit 1, in right-hand traffic, 100 m, with 2 5 km to go`() {
        val screen = PodScreen.Nav(
            icon = PodManeuverMap.iconFor(34, 1)!!, distance = PodDistance(100, PodUnit.METERS), proximity = 0, night = false, next = 0xFF,
            bottom = PodBottom.Total(PodDistance(25, PodUnit.KM_TENTHS)),
        )
        assertArrayEquals(frame("10 11 32 00 64 01 00 FF FF FF 41 00 19 02", "6D A2"), PodProtocol.nav(screen))
    }

    @Test
    fun `none of these frames is one the guard refuses`() {
        for (f in listOf(
            frame("10 11 3C 00 00 01 40 14 00 00 11 00 33 02", "0E 2F"), frame("50 83 29", "72 50"), frame("30 00", "42 8B"), PodProtocol.setTime(12, 0),
        )) assertTrue(PodProtocol.isSendable(f))
        assertFalse(PodProtocol.isSendable(frame("20 01", "A0 97")))
    }
}
