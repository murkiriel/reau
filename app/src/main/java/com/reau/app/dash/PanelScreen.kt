package com.reau.app.dash

import java.util.Locale

/** What the dash shows now, as its `09 07` says (measured in the dash's behaviour): the instruments alone, or the projected video. */
internal enum class PanelScreen(val line: String) {
    /** `09 07 = 55`: the instruments and the maneuver ring only; the dash does not show the video. */
    ANALOG("analog (no video)"),

    /** `09 07 = AA`: the dash shows the video, the projection. The reverse of the usual 55 = on, AA = off. */
    DIGITAL("digital (video)"),
    ;

    companion object {
        const val ANALOG_VALUE = 0x55
        const val DIGITAL_VALUE = 0xAA

        /** The screen a `09 07` value says; null for any other value. */
        fun of(value: Int): PanelScreen? = when (value and 0xFF) {
            ANALOG_VALUE -> ANALOG
            DIGITAL_VALUE -> DIGITAL
            else -> null
        }
    }
}

/**
 * The dash's `09 07`, told in the ride log at each change (in every build): "dash screen: analog (no video)" or "dash screen: digital (video)". It arrives in the
 * connection's state block (`0F04 0907 0908 0303 …`) and alone at each change the rider makes on the dash. A value repeated says nothing; a value that is neither 55 nor AA says
 * one line (once per value) and changes nothing. One instance per connection ([reset] at the start of each). Pure, so the JVM tests cover it.
 */
internal class PanelScreenWatch {
    /** What a reading came to: the screen it says (null: an unknown value) and the line for the ride log. */
    class Change(val screen: PanelScreen?, val line: String)

    // Written by the thread that reads the dash, read by the ones that make the cards (the ring follows the analog screen).
    @Volatile private var last: PanelScreen? = null
    private var sinceMs = 0L
    private val unknownSaid = HashSet<Int>()

    /** The screen the dash showed at the last reading of this connection; null before the first. */
    val current: PanelScreen? get() = last

    /** A new connection: the next reading is the first of it. */
    fun reset() {
        last = null
        unknownSaid.clear()
    }

    /** One `09 07` reading ([value] 0 to 255) at [nowMs] (monotonic): the change to tell, or null when it is the screen already known. */
    fun onReading(value: Int, nowMs: Long): Change? {
        val screen = PanelScreen.of(value)
        return when {
            screen == null -> unknown(value)
            screen == last -> null
            else -> changeTo(screen, nowMs)
        }
    }

    /** A value that is neither 55 nor AA: one line for each value, and the screen stays as it was. */
    private fun unknown(value: Int): Change? =
        if (unknownSaid.add(value and 0xFF)) {
            Change(null, "dash screen: unknown value 0x%02X (the screen stays as it was)".format(Locale.US, value and 0xFF))
        } else {
            null
        }

    private fun changeTo(screen: PanelScreen, nowMs: Long): Change {
        val before = last
        last = screen
        val since = sinceMs
        sinceMs = nowMs
        val after = if (before == null) "" else ", after %.1f s of ${before.line.substringBefore(' ')}".format(Locale.US, (nowMs - since) / MS_PER_S)
        return Change(screen, "dash screen: ${screen.line}$after")
    }

    private companion object {
        const val MS_PER_S = 1000.0
    }
}
