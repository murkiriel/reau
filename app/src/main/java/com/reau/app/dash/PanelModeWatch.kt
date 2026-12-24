package com.reau.app.dash

/**
 * Which joystick mode the dash is in, as its codes tell (measured in the dash's behaviour): its map mode, where the sides come as zoom (0x13, 0x14) and down as 0x15, or its media mode,
 * where the sides are the tracks (0x09, 0x0A), up and down the volume (0x06, 0x07) and the middle play/pause (0x05). The middle (0x18) is the switch between the two (measured: it takes the map mode into the media mode; whether it brings it back is not known, so it is read as a switch and the next code of a mode sets the mode right). The 0x12
 * means two things that look the same on the wire: in the map mode with the projection on it is the yes to the dash's own "Exit navigation?" box (the up button asks the box, the dash
 * sends the 0x12 only on the yes); in the media mode, and elsewhere, a "back" the dash may send with no box at all ([DashSession.backFromDash] tells them apart with this).
 *
 * The dash starts every connection in its map mode (it goes back to the map on every ignition), so [reset] leaves it there; only a code of the other mode moves it. The 0x12 leaves the
 * media mode (it is its back) and moves nothing otherwise. One instance per connection, written by the thread that reads the dash and read by it alone. Pure, so the JVM tests cover it.
 */
internal class PanelModeWatch {
    enum class Mode { MAP, MEDIA }

    /** The mode the last codes said; the map mode before any code. */
    @Volatile var current: Mode = Mode.MAP
        private set

    /** A connection begins over or ends: the dash is in its map mode. */
    fun reset() {
        current = Mode.MAP
    }

    /** A button [code] came: the mode it says, if it says one (the 0x12 and the codes of no mode leave it as it is). */
    fun press(code: Int) {
        when (code) {
            in MAP_CODES -> current = Mode.MAP
            in MEDIA_CODES -> current = Mode.MEDIA
            JOYSTICK_IN -> current = if (current == Mode.MAP) Mode.MEDIA else Mode.MAP
        }
    }

    /** The 0x12 came in the media mode: it was the dash's back out of it, and the dash is in its map mode again. */
    fun leftMedia() {
        current = Mode.MAP
    }

    private companion object {
        /** Zoom out (right) 0x13, zoom in (left) 0x14 and down 0x15. */
        val MAP_CODES = setOf(0x13, 0x14, 0x15)

        /** Play/pause 0x05, volume 0x06 and 0x07, next 0x09 and previous 0x0A. */
        val MEDIA_CODES = setOf(0x05, 0x06, 0x07, 0x09, 0x0A)

        /** The middle: from the map mode it puts the dash in its media mode. */
        const val JOYSTICK_IN = 0x18
    }
}
