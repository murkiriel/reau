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

/**
 * Whether the analog screen known in a session still holds for the one that opens after it failed. A dash does not say its screen again to a session that begins over on the same
 * link, so without this REau forgot it and sent video to an analog dash (22 minutes in a ride log). A mistake the other way (no video to a dash that shows it) is far worse, so the
 * screen is kept only with proof that the dash did not restart, and it always restarts in its map mode: the same network of the phone, a heartbeat heard at most [MAX_GAP_MS]
 * ago, and then, in the new session, a heartbeat counter ([DashReadiness.counterOf], one a second) that goes on from the last one ([sameRun]) and is higher than a dash started
 * since then could say. Not thread-safe beyond its volatile fields: the session's threads take turns. Pure, so the JVM tests cover it.
 */
internal class AnalogCarry {
    @Volatile private var link: Any? = null
    @Volatile private var counter = -1
    @Volatile private var beatAtMs = 0L

    /** The dash's heartbeat said [count] at [nowMs], heard on [onLink]. */
    fun beat(onLink: Any?, count: Int, nowMs: Long) {
        link = onLink
        counter = count
        beatAtMs = nowMs
    }

    /** A session opens on [onLink] at [nowMs]: whether the last heartbeat is of this link and recent enough to be proved by the next one. */
    fun mayCarry(onLink: Any?, nowMs: Long): Boolean = onLink != null && onLink == link && counter >= 0 && nowMs - beatAtMs <= MAX_GAP_MS

    /**
     * Whether the first heartbeat of the new session, [count] at [nowMs], is of the same run of the dash as the last one heard: it went on by the time that passed, and it is
     * more than that time (a dash that restarted in between cannot have been on for longer). The counter wraps at 256: one that wrapped in between is low, and taken as a restart.
     */
    fun sameRun(count: Int, nowMs: Long): Boolean {
        if (counter < 0) return false
        val passed = (nowMs - beatAtMs).coerceAtLeast(0) / MS_PER_S
        val went = count - counter
        return count > passed + RESTART_MARGIN_S && kotlin.math.abs(went - passed) <= DRIFT_S
    }

    companion object {
        /** The longest the dash may go unheard for its screen to be kept: a session begins again in 4 to 8 s, and longer is time enough for it to change unheard. */
        const val MAX_GAP_MS = 15_000L

        /** How far the counter may be from the time that passed: heartbeats arrive late or in a bunch. */
        private const val DRIFT_S = 5L
        private const val RESTART_MARGIN_S = 2L
        private const val MS_PER_S = 1_000L
    }
}
