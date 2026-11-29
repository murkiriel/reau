package com.reau.app.dash

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The dash's `09 07` ([PanelScreenWatch]): 55 is the analog screen (instruments only, no video) and AA the digital one (the video), the reverse of the usual 55 = on. One line of
 * the ride log at each change, in every build; a repeated value says nothing; a new connection starts over.
 */
class PanelScreenWatchTest {
    private val watch = PanelScreenWatch()

    @Test
    fun `55 is the analog screen and AA the digital one`() {
        assertEquals(PanelScreen.ANALOG, PanelScreen.of(0x55))
        assertEquals(PanelScreen.DIGITAL, PanelScreen.of(0xAA))
        assertNull(PanelScreen.of(0x00))
        assertNull(PanelScreen.of(0xA5))
        assertEquals("a byte read as signed still is AA", PanelScreen.DIGITAL, PanelScreen.of(0xAA.toByte().toInt()))
    }

    @Test
    fun `each change says one clear line, and the second tells how long the first lasted`() {
        val analog = watch.onReading(0x55, 1_000L)!!
        assertEquals(PanelScreen.ANALOG, analog.screen)
        assertEquals("dash screen: analog (no video)", analog.line)
        val digital = watch.onReading(0xAA, 1_000L + 802_379L)!!
        assertEquals(PanelScreen.DIGITAL, digital.screen)
        assertEquals("dash screen: digital (video), after 802.4 s of analog", digital.line)
        assertEquals(PanelScreen.DIGITAL, watch.current)
    }

    @Test
    fun `the first reading of a connection says the screen with no time`() {
        assertEquals("dash screen: digital (video)", watch.onReading(0xAA, 5L)!!.line)
    }

    @Test
    fun `a value that did not change says nothing`() {
        watch.onReading(0x55, 0L)
        assertNull(watch.onReading(0x55, 1_000L))
        assertNull(watch.onReading(0x55, 2_000L))
        assertEquals(PanelScreen.ANALOG, watch.current)
    }

    @Test
    fun `a value that is neither says one line once and changes nothing`() {
        watch.onReading(0xAA, 0L)
        val odd = watch.onReading(0x12, 10L)!!
        assertNull(odd.screen)
        assertTrue(odd.line, odd.line.startsWith("dash screen: unknown value 0x12"))
        assertNull("the same strange value is not told twice", watch.onReading(0x12, 20L))
        assertEquals("the screen stays as it was", PanelScreen.DIGITAL, watch.current)
        assertNull("and the same screen as before still says nothing", watch.onReading(0xAA, 30L))
    }

    @Test
    fun `a new connection starts over, and tells its first reading again`() {
        watch.onReading(0x55, 0L)
        watch.reset()
        assertNull(watch.current)
        assertEquals("dash screen: analog (no video)", watch.onReading(0x55, 9L)!!.line)
    }
}
