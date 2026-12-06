package com.reau.app.dash

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The lines of the dash's `09 04` and `09 06` ([PanelNoticeWatch]), with the test's own clock. */
class PanelNoticeWatchTest {
    private val watch = PanelNoticeWatch()
    private val v55 = byteArrayOf(0x55)
    private val where = "7.4 s into the stream, STREAMING"

    @Test
    fun `the first 09 04 55 is the latch on, the second within a second says repeat`() {
        assertEquals("dash echoed the navigation latch on (0904:55), answered 0612:55 [#1, $where]", watch.latchEcho(v55, 10_000, where))
        assertEquals("dash echoed the navigation latch on (0904:55) (repeat), answered 0612:55 [#2, $where]", watch.latchEcho(v55, 10_500, where))
    }

    @Test
    fun `999 ms is a repeat and 1000 ms is a new notice`() {
        watch.latchEcho(v55, 10_000, where)
        assertTrue(watch.latchEcho(v55, 10_999, where).contains("(repeat)"))
        val other = PanelNoticeWatch()
        other.latchEcho(v55, 10_000, where)
        assertFalse(other.latchEcho(v55, 11_000, where).contains("(repeat)"))
    }

    @Test
    fun `the third of a row is a repeat of the second, a late one is not`() {
        watch.latchEcho(v55, 0, where)
        watch.latchEcho(v55, 600, where)
        assertTrue(watch.latchEcho(v55, 1_200, where).contains("(repeat)"))
        assertFalse(watch.latchEcho(v55, 30_000, where).contains("(repeat)"))
    }

    @Test
    fun `AA is the latch off, told and not answered`() {
        val line = watch.latchEcho(byteArrayOf(0xAA.toByte()), 1_000, where)
        assertEquals("dash echoed the navigation latch off (0904:AA) [#1, $where]", line)
    }

    @Test
    fun `another value says it as it is`() {
        assertEquals("dash sent 0904:AB (unknown value) [#1, $where]", watch.latchEcho(byteArrayOf(0xAB.toByte()), 1_000, where))
    }

    @Test
    fun `a different value or notice is not the repeat of the last`() {
        watch.latchEcho(v55, 1_000, where)
        assertFalse(watch.latchEcho(byteArrayOf(0xAA.toByte()), 1_100, where).contains("(repeat)"))
        assertFalse(watch.unknownIdr(byteArrayOf(0xAA.toByte()), 1_200, where).contains("(repeat)"))
    }

    @Test
    fun `a 09 06 of another value has its own number and repeats the same way`() {
        val aa = byteArrayOf(0xAA.toByte())
        watch.latchEcho(v55, 100, where)
        assertEquals("dash sent 0906:AA (unknown value) [#1, $where]", watch.unknownIdr(aa, 1_000, where))
        assertEquals("dash sent 0906:AA (unknown value) (repeat) [#2, $where]", watch.unknownIdr(aa, 1_400, where))
    }

    @Test
    fun `the value is told whole up to 8 bytes, and an empty one says so`() {
        assertEquals("dash sent 0904:0102AB (unknown value) [#1, $where]", watch.latchEcho(byteArrayOf(1, 2, 0xAB.toByte()), 0, where))
        assertEquals("0102030405060708", PanelNoticeWatch.hex(ByteArray(10) { (it + 1).toByte() }))
        assertEquals("(empty)", PanelNoticeWatch.hex(ByteArray(0)))
    }

    @Test
    fun `only a first byte of 55 is the latch on and of AA the latch off`() {
        assertTrue(PanelNoticeWatch.isFiftyFive(v55))
        assertTrue(PanelNoticeWatch.isAa(byteArrayOf(0xAA.toByte(), 0x01)))
        assertFalse(PanelNoticeWatch.isAa(v55))
        assertFalse(PanelNoticeWatch.isAa(ByteArray(0)))
        assertTrue(PanelNoticeWatch.isFiftyFive(byteArrayOf(0x55, 0x01)))
        assertFalse(PanelNoticeWatch.isFiftyFive(byteArrayOf(0x54)))
        assertFalse(PanelNoticeWatch.isFiftyFive(ByteArray(0)))
    }

    @Test
    fun `a new connection begins the numbers and the last notice again`() {
        watch.latchEcho(v55, 1_000, where)
        watch.reset()
        assertEquals("dash echoed the navigation latch on (0904:55), answered 0612:55 [#1, $where]", watch.latchEcho(v55, 1_100, where))
    }
}
