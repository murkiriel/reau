package com.reau.app.video

import java.util.TimeZone

/**
 * The millisecond clock of the debug build, to measure the delay: the time is written on every frame the compositor draws for the dash ([MsClockInk]) and shown
 * live on the phone's "Tela do Android Auto", both from [now] and [text]. Film the phone and the dash together and compare the two times. No Android in it.
 *
 * **What the difference measures:** from the moment REau's compositor draws a frame to the moment the dash shows it: the rest of the GL work, the encoder, the
 * Wi-Fi link, the dash's decoder and its screen.
 *
 * **What it does not measure:** anything before the compositor (Android Auto drawing the map, the link to Android Auto and its decoder: the map under the clock
 * may be older than the clock says), nor the time from a touch or a button to the picture. A frame stays on the dash until the next one, so a reading taken at
 * any instant also carries the age of that frame, up to one frame interval: with the picture standing still that is twice the moving one, about a third of a second
 * at 6 fps, half a second at 4 and a whole second at 2. Read it at the instant the number on the dash changes, or keep the smallest of several readings. The phone's screen and the camera add about one of their own frames of error. The changing digits also give
 * the encoder a little more to send than a still picture would.
 */
object MsClock {
    /** The one time source of the clock, on the dash's video and on the phone. */
    fun now(): Long = System.currentTimeMillis()

    /** [atMs] as the time of day in [zone], HH:MM:SS.mmm. */
    fun text(atMs: Long, zone: TimeZone = TimeZone.getDefault()): String {
        val day = Math.floorMod(atMs + zone.getOffset(atMs), MS_PER_DAY)
        val text = StringBuilder(TEXT_LENGTH)
        fun put(value: Long, digits: Int) {
            val number = value.toString()
            repeat(digits - number.length) { text.append('0') }
            text.append(number)
        }
        put(day / MS_PER_HOUR, 2)
        text.append(':')
        put(day % MS_PER_HOUR / MS_PER_MINUTE, 2)
        text.append(':')
        put(day % MS_PER_MINUTE / MS_PER_SECOND, 2)
        text.append('.')
        put(day % MS_PER_SECOND, 3)
        return text.toString()
    }

    private const val TEXT_LENGTH = 12
    private const val MS_PER_SECOND = 1_000L
    private const val MS_PER_MINUTE = 60_000L
    private const val MS_PER_HOUR = 3_600_000L
    private const val MS_PER_DAY = 86_400_000L
}

/**
 * The clock's place in the compositor's frame (its thread only). Off, [draw] returns at once: no time is read, nothing is drawn and the frame is what it was.
 * On, every frame drawn, new or repeated, is stamped with the time it is drawn at. The pace is left as it is: a repeated frame is composed again anyway, so it
 * carries a new time, and drawing more often than usual would change the very delay being measured (and could pass the frame ceiling). A clock that fails to draw
 * goes off and says so ([failed]); the video goes on without it.
 */
class MsClockLayer(
    private val paint: (String, MsClockOverlay) -> Unit,
    private val drop: () -> Unit,
    private val failed: (Throwable) -> Unit = {},
    private val time: () -> Long = MsClock::now,
) {
    var look = MsClockOverlay()
        private set

    /** Takes the switch, the place and the size; the line for the ride log when the clock went on or off, else null. */
    fun set(wanted: MsClockOverlay): String? {
        val changed = wanted.on != look.on
        look = wanted
        if (!changed) return null
        if (!wanted.on) drop()
        return "compositor: millisecond clock ${if (wanted.on) "on" else "off"}"
    }

    fun draw() {
        if (!look.on) return
        runCatching { paint(MsClock.text(time()), look) }.onFailure {
            look = look.copy(on = false)
            drop()
            failed(it)
        }
    }
}
