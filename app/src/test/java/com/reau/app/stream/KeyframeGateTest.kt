package com.reau.app.stream

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What reaches the dash when a stream to it starts or restarts: nothing until a keyframe. A dash that is handed
 * a partial frame first shows black with video flowing (OpenCfMoto paid for that one).
 */
class KeyframeGateTest {
    private val config = bytes(0, 0, 0, 1, 0x67, 0x42, 0, 0x29, 0, 0, 0, 1, 0x68, 0x01)
    private val pFrame = bytes(0, 0, 0, 1, 0x41, 0x11, 0x22)
    private val idr = bytes(0, 0, 0, 1, 0x65, 0x11, 0x22)

    @Test
    fun `a new gate lets no frame through until a keyframe comes`() {
        val gate = KeyframeGate()
        assertFalse(gate.admit(pFrame, isKey = false))
        assertFalse(gate.admit(pFrame, isKey = false))
        assertTrue(gate.admit(idr, isKey = true))
        assertTrue(gate.admit(pFrame, isKey = false))
        assertEquals(2, gate.dropped)
    }

    @Test
    fun `the parameter sets always pass, or the keyframe after them could not be decoded`() {
        val gate = KeyframeGate()
        assertTrue(gate.admit(config, isKey = false))
        assertFalse("the gate is still closed for frames", gate.admit(pFrame, isKey = false))
        assertEquals(1, gate.dropped)
    }

    @Test
    fun `closing the gate again drops frames until the next keyframe`() {
        val gate = KeyframeGate()
        gate.admit(idr, isKey = true)
        gate.close()
        assertFalse(gate.admit(pFrame, isKey = false))
        assertTrue(gate.admit(config, isKey = false))
        assertTrue(gate.admit(idr, isKey = true))
        assertTrue(gate.admit(pFrame, isKey = false))
        assertEquals(1, gate.dropped)
    }

    @Test
    fun `a keyframe that carries its own parameter sets opens the gate`() {
        val gate = KeyframeGate()
        assertTrue(gate.admit(config + idr, isKey = true))
        assertTrue(gate.admit(pFrame, isKey = false))
    }

    @Test
    fun `three-byte start codes are read as well`() {
        val gate = KeyframeGate()
        assertTrue("parameter sets", gate.admit(bytes(0, 0, 1, 0x68, 0x01), isKey = false))
        assertFalse("a frame", gate.admit(bytes(0, 0, 1, 0x41, 0x11), isKey = false))
    }

    @Test
    fun `a buffer that is not a NAL unit at all does not pass a closed gate`() {
        val gate = KeyframeGate()
        assertFalse(gate.admit(ByteArray(0), isKey = false))
        assertFalse(gate.admit(bytes(1, 2, 3, 4, 5), isKey = false))
        assertFalse(gate.admit(bytes(0, 0, 0, 0, 0, 0), isKey = false))
    }

    @Test
    fun `a flag that says keyframe on a buffer with no IDR in it opens nothing, and the parameter sets in it still pass`() {
        val gate = KeyframeGate()
        assertTrue("a parameter sets buffer flagged as a keyframe is kept", gate.admit(config, isKey = true))
        assertFalse("and the gate is still closed for frames", gate.admit(pFrame, isKey = false))
        assertFalse("a slice that is no IDR, flagged as a keyframe, is no way to begin", gate.admit(pFrame, isKey = true))
        assertFalse(gate.admit(pFrame, isKey = false))
        assertEquals("the three frames held back", 3, gate.dropped)
        assertTrue("the IDR itself opens it", gate.admit(idr, isKey = true))
        assertTrue(gate.admit(pFrame, isKey = false))
    }

    @Test
    fun `the IDR is found after any start code and in a buffer with the parameter sets before it`() {
        assertTrue(KeyframeGate.carriesIdr(idr))
        assertTrue(KeyframeGate.carriesIdr(config + idr))
        assertTrue("three-byte start code", KeyframeGate.carriesIdr(bytes(0, 0, 1, 0x65, 0x11)))
        assertTrue("a start code at the very end of the buffer, with its header", KeyframeGate.carriesIdr(bytes(9, 9, 0, 0, 1, 0x25)))
        assertFalse(KeyframeGate.carriesIdr(pFrame))
        assertFalse(KeyframeGate.carriesIdr(config))
        assertFalse("a 5 in the payload is no NAL type", KeyframeGate.carriesIdr(bytes(0, 0, 0, 1, 0x41, 0x65, 5)))
        assertFalse(KeyframeGate.carriesIdr(ByteArray(0)))
        assertFalse("a start code with no header after it", KeyframeGate.carriesIdr(bytes(0, 0, 1)))
    }

    private fun bytes(vararg values: Int) = ByteArray(values.size) { values[it].toByte() }
}
