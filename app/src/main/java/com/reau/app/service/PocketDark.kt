package com.reau.app.service

import java.util.Locale

/**
 * The pocket's plan B of REau's lock mode (0.4.1, from the Xiaomi pilot's ride of 28/11/2026): "in the pocket" is the proximity sensor saying near OR the light sensor
 * saying dark. On that phone the proximity sensor said "far" as soon as the bike moved, with the phone in the rider's pocket (many recent phones have no optical sensor
 * there: the reading is made up from the earpiece and the movement, for a call, and Android hands it out as the ordinary proximity sensor with no way to ask for
 * another), so the screen stayed lit against the cloth for the whole ride and was touched by it. When the proximity says near, nothing changes: the proximity wake lock
 * turns the display off. When ONLY the light says dark, the lock screen goes to ABSOLUTE black, with no clock and no text, at the lowest brightness, and takes NO
 * touch, the unlock track included. On an OLED screen a black pixel is switched off, so it costs next to nothing, and the screen is still on for the system, which is
 * what keeps a maker's task killer away.
 *
 * The rider still has to use the phone as before, so it is guarded:
 * - it goes in only after [ENTER_AFTER_MS] of dark WITHOUT A BREAK ([ENTER_LUX] or less) and with NO touch in that time ([touch] starts the count again): a phone in
 *   the hand, being used, never goes in;
 * - the power button always brings the screen back and holds the plan B off for [SUSPEND_MS] ([powerButton]), so it does not go black again while the rider looks at
 *   it at night in a dark place;
 * - the light coming back takes it out by itself ([EXIT_LUX] or more: taking the phone out of the pocket), and the screen is back at the phone's own brightness;
 * - between the two marks nothing changes (hysteresis), so a reading that wobbles around one of them does not make the screen blink.
 *
 * The marks: a pocket, a bag or a closed tank bag read 0 to 1 lux; a dim room 30 to 50; a lit street at night 5 to 20 under the lamps; a garage with its light on over
 * 50; a tunnel with its lamps 20 or more. [ENTER_LUX] of 3 is under all of them but the pocket and an unlit road at night; [EXIT_LUX] of 10 is over what a pocket
 * lets through with the cloth moving and under any place with a lamp. The case the marks cannot tell from a pocket is a phone on the handlebar on an unlit road at
 * night, or in a tunnel with no lamps for more than five seconds: the screen goes black there too, the first lamp or headlight brings it back, and the power button
 * brings it back for a minute at once. A phone with no light sensor never goes in.
 *
 * Pure: the readings and the clock are handed in (one clock, in ms), so the tests drive it with made-up sensors.
 */
internal class PocketDark(
    private val enterLux: Float = ENTER_LUX,
    private val exitLux: Float = EXIT_LUX,
    private val enterAfterMs: Long = ENTER_AFTER_MS,
    private val suspendMs: Long = SUSPEND_MS,
) {
    /** What changed, for the screen and the ride log. */
    sealed interface Change {
        val line: String

        /** The plan B went in: [lux] the reading, [darkMs] how long the dark had lasted. */
        class In(lux: Float, darkMs: Long) : Change {
            override val line = String.format(
                Locale.US, "pocket plan B on: dark (%.1f lux) for %.1f s with no touch and the proximity not near: black screen, touches ignored",
                lux, darkMs / 1_000.0,
            )
        }

        /** It went out because the light came back to [lux], after [darkMs] in. */
        class Light(lux: Float, darkMs: Long) : Change {
            override val line = String.format(Locale.US, "pocket plan B off: light back (%.1f lux) after %.1f s", lux, darkMs / 1_000.0)
        }

        /** It went out (or was held off) by the power button, and is held off for [suspendMs]. */
        class Power(wasIn: Boolean, suspendMs: Long) : Change {
            override val line = "pocket plan B ${if (wasIn) "off" else "held off"}: power button, suspended for ${suspendMs / 1_000} s"
        }
    }

    /** Whether the plan B is in now: the screen is black and takes no touch. */
    var dark = false
        private set

    private var lux: Float? = null
    private var darkSinceMs: Long? = null
    private var inSinceMs = 0L
    private var suspendedUntilMs = Long.MIN_VALUE

    /** The light sensor read [value] lux at [nowMs]; [proximityNear] is the proximity sensor's reading (null: not known). The change it makes, if any. */
    fun light(value: Float, nowMs: Long, proximityNear: Boolean?): Change? {
        lux = value
        if (!dark) {
            if (value > enterLux) darkSinceMs = null else if (darkSinceMs == null) darkSinceMs = nowMs
            return look(nowMs, proximityNear)
        }
        return if (value < exitLux) {
            null
        } else {
            dark = false
            darkSinceMs = null
            Change.Light(value, nowMs - inSinceMs)
        }
    }

    /**
     * Time went by with no new reading (a light sensor only speaks when the light changes): at [nowMs], whether the dark has lasted long enough to go in. Not while the
     * proximity says near (the proximity lock has the display off then, and that is the pocket's first plan), and not while the power button's hold lasts.
     */
    fun look(nowMs: Long, proximityNear: Boolean?): Change? {
        val since = darkSinceMs
        val value = lux
        if (dark || since == null || value == null) return null
        return if (proximityNear == true || nowMs < suspendedUntilMs || nowMs - since < enterAfterMs) {
            null
        } else {
            dark = true
            inSinceMs = nowMs
            Change.In(value, nowMs - since)
        }
    }

    /** How long from [nowMs] until [look] may say yes, or null with no dark being counted: when to look again. */
    fun msUntilLook(nowMs: Long): Long? {
        val since = darkSinceMs ?: return null
        if (dark) return null
        return maxOf(since + enterAfterMs, suspendedUntilMs).minus(nowMs).coerceAtLeast(0L)
    }

    /** A touch on the lock screen at [nowMs]: the phone is in a hand, so the dark starts to be counted again. Nothing when the plan B is in (it takes no touch). */
    fun touch(nowMs: Long) {
        if (!dark && darkSinceMs != null) darkSinceMs = nowMs
    }

    /** The power button at [nowMs]: out, if it was in, and held off for [suspendMs] from now either way. */
    fun powerButton(nowMs: Long): Change {
        val wasIn = dark
        dark = false
        suspendedUntilMs = nowMs + suspendMs
        // The dark, if it goes on, is counted again from the end of the hold.
        if (darkSinceMs != null) darkSinceMs = nowMs
        return Change.Power(wasIn, suspendMs)
    }

    /** The lock mode ended (or the app left the front): nothing is in and nothing is counted; the power button's hold stays. */
    fun ended() {
        dark = false
        darkSinceMs = null
        lux = null
    }

    companion object {
        /** Dark: this many lux or less. */
        const val ENTER_LUX = 3f

        /** Light again: this many lux or more. */
        const val EXIT_LUX = 10f

        /** The dark has to last this long, with no break and no touch. */
        const val ENTER_AFTER_MS = 5_000L

        /** After the power button the plan B is held off for this long. */
        const val SUSPEND_MS = 60_000L
    }
}
