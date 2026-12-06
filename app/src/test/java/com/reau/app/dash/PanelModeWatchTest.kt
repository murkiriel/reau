package com.reau.app.dash

import com.reau.app.dash.PanelModeWatch.Mode
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Which joystick mode the dash is in by its codes ([PanelModeWatch]): the map mode at the start of a connection, the media mode after the media codes or the middle, the map mode
 * again after the map codes or the dash's own back (0x12) out of the media mode. The 0x12 and the codes of no mode move nothing.
 */
class PanelModeWatchTest {
    private val watch = PanelModeWatch()

    @Test
    fun `a connection starts in the map mode`() {
        assertEquals(Mode.MAP, watch.current)
    }

    @Test
    fun `each media code puts it in the media mode and each map code puts it back`() {
        for (media in listOf(0x05, 0x06, 0x07, 0x09, 0x0A)) {
            watch.reset()
            watch.press(media)
            assertEquals("0x%02X".format(media), Mode.MEDIA, watch.current)
        }
        for (map in listOf(0x13, 0x14, 0x15)) {
            watch.press(0x05)
            watch.press(map)
            assertEquals("0x%02X".format(map), Mode.MAP, watch.current)
        }
    }

    @Test
    fun `the middle switches between the two, and the next code of a mode sets it right`() {
        watch.press(0x18)
        assertEquals(Mode.MEDIA, watch.current)
        watch.press(0x18)
        assertEquals(Mode.MAP, watch.current)
        watch.press(0x18)
        watch.press(0x14)
        assertEquals("a map code after a middle that did not bring it back", Mode.MAP, watch.current)
    }

    @Test
    fun `the codes of no mode, and the 0x12 itself, move nothing`() {
        watch.press(0x05)
        for (other in listOf(0x01, 0x02, 0x03, 0x04, 0x0B, 0x12, 0x16, 0xFF)) {
            watch.press(other)
            assertEquals("0x%02X".format(other), Mode.MEDIA, watch.current)
        }
        watch.reset()
        for (other in listOf(0x0B, 0x12, 0x16)) {
            watch.press(other)
            assertEquals(Mode.MAP, watch.current)
        }
    }

    @Test
    fun `the dash's back leaves the media mode, and a new connection starts in the map mode`() {
        watch.press(0x06)
        watch.leftMedia()
        assertEquals(Mode.MAP, watch.current)
        watch.press(0x06)
        watch.reset()
        assertEquals(Mode.MAP, watch.current)
    }
}
