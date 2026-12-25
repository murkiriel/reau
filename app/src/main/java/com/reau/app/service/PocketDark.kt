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
 * - the dark is NOT counted while the proximity says near (the proximity lock has the display off then), and the proximity going from near to far is "taken out of
 *   the pocket" ([proximity]): the plan B goes out if it was in, and the count starts again from that moment, held off for [REARM_MS], so a phone taken out of a pocket is
 *   never black in the rider's hand (the 0.4.1 preview went black at once, with 489 s of dark counted while the proximity had the display off);
 * - the light coming back takes it out by itself: [EXIT_LUX] or more, or, at night, a reading that rises clearly over what the pocket read ([RELATIVE_FACTOR] times the
 *   lowest reading since the dark began plus [RELATIVE_MARGIN_LUX], and over [ENTER_LUX]): taking the phone out of the pocket in the street at night is 4 to 8 lux, never 10;
 * - a long swipe on the black screen ([swipe], see [PocketSwipe]) takes it out and holds it off for [SUSPEND_MS], whatever the light: the way out that never depends on a sensor;
 * - between the marks nothing changes (hysteresis), so a reading that wobbles around one of them does not make the screen blink;
 * - the night's way out has no mark of its own to hold it: after it, the dark has to last [REARM_MS], not [ENTER_AFTER_MS], to go in again, until a reading of
 *   [EXIT_LUX] or more, or the end of the lock. A light that wobbles just over [ENTER_LUX] then leaves the screen lit; only dark stretches of [REARM_MS] still black it;
 * - a notice that needs the rider's eyes ([notice]: Android Auto stopped answering and the steps to repair it are on the screen, 0.4.1) takes it out and keeps it out for
 *   as long as the notice is up, whatever the light says: a black screen is where it could not be read.
 *
 * The marks: a pocket, a bag or a closed tank bag read 0 to 1 lux; a dim room 30 to 50; a lit street at night 5 to 20 under the lamps; a garage with its light on over
 * 50; a tunnel with its lamps 20 or more. [ENTER_LUX] of 3 is under all of them but the pocket and an unlit road at night; [EXIT_LUX] of 10 is over what a pocket
 * lets through with the cloth moving and under any place with a lamp. The case the marks cannot tell from a pocket is a phone on the handlebar on an unlit road at
 * night, or in a tunnel with no lamps for more than five seconds: the screen goes black there too, the first lamp or headlight brings it back, and the power button
 * brings it back for a minute at once. A phone with no light sensor never goes in.
 *
 * Pure: the readings and the clock are handed in (one clock, in ms), so the tests drive it with made-up sensors.
 */
@Suppress("TooManyFunctions") // one small function per way in and out (light, proximity, look, touch, button, swipe, left) on one shared state
internal class PocketDark(
    private val enterLux: Float = ENTER_LUX,
    private val exitLux: Float = EXIT_LUX,
    private val enterAfterMs: Long = ENTER_AFTER_MS,
    private val suspendMs: Long = SUSPEND_MS,
    private val rearmMs: Long = REARM_MS,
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
            override val lit = true
        }

        /** It went out because the light ROSE to [lux] over the [floor] the pocket had read (the night's way out, where the light never reaches [EXIT_LUX]), after [darkMs] in. */
        class Rise(lux: Float, floor: Float, darkMs: Long) : Change {
            override val line = String.format(
                Locale.US, "pocket plan B off: light rose (%.1f lux over %.1f lux in the dark) after %.1f s", lux, floor, darkMs / 1_000.0,
            )
            override val lit = true
        }

        /** It went out (or was held off) by the power button, and is held off for [suspendMs]. */
        class Power(wasIn: Boolean, suspendMs: Long) : Change {
            override val line = "pocket plan B ${if (wasIn) "off" else "held off"}: power button, suspended for ${suspendMs / 1_000} s"
        }

        /** The proximity went from near to far: the phone is out of the pocket. It was in ([wasIn]) or not; the dark is counted again after [holdMs]. */
        class Uncovered(private val wasIn: Boolean, holdMs: Long, darkMs: Long) : Change {
            override val line = if (wasIn) {
                String.format(
                    Locale.US, "pocket plan B off: proximity uncovered, out of the pocket, after %.1f s; the dark is counted again after %d s",
                    darkMs / 1_000.0, holdMs / 1_000,
                )
            } else {
                "pocket dark count restarted: proximity uncovered, out of the pocket; held off for ${holdMs / 1_000} s"
            }
            override val lit = true
        }

        /** It went out by the long swipe on the black screen, after [darkMs] in, and is held off for [suspendMs]. */
        class Swipe(suspendMs: Long, darkMs: Long) : Change {
            override val line = String.format(Locale.US, "pocket plan B off: long swipe after %.1f s, suspended for %d s", darkMs / 1_000.0, suspendMs / 1_000)
            override val lit = true
        }

        /** The lock screen left the front with the plan B in (a gesture, the recents, a call): it is held off for [suspendMs], for the rider is using the phone. */
        class Left(suspendMs: Long, darkMs: Long) : Change {
            override val line = String.format(
                Locale.US, "pocket plan B off: the lock screen left the front after %.1f s in, suspended for %d s", darkMs / 1_000.0, suspendMs / 1_000,
            )
        }

        /** It went out because a notice for the rider came up ([wasIn]: it was in), and stays out while the notice is up. It does not count as a light of the pocket ([lit] is false), see below. */
        class Notice(wasIn: Boolean) : Change {
            override val line = if (wasIn) {
                "pocket plan B off: a notice for the rider is up (Android Auto needs a hand); held off while it lasts"
            } else {
                "pocket plan B held off: a notice for the rider is up (Android Auto needs a hand)"
            }
            // NOT a light of the pocket (01/12/2026, the review): the screen lights for the rider to read the notice by its own road, the repair effect of the lock screen ([ScreenLock.BrightnessRule.notice]:
            // the phone's own brightness, the texts, `reason=repair-notice` in the log). Counting it here as well moved the track a height under the rider's eyes and wrote `reason=pocket`.
            override val lit = false
        }

        /** Whether the screen is lit again by this change, so the phone's own brightness comes back. */
        val lit: Boolean get() = false
    }

    /** Whether the plan B is in now: the screen is black and takes no touch. */
    var dark = false
        private set

    private var lux: Float? = null

    /** The lowest reading since the dark began (the plan B's own floor, for the night's way out); null with no dark counted. */
    private var floorLux: Float? = null
    private var darkSinceMs: Long? = null
    private var inSinceMs = 0L

    /** It last went out by the night's rise, and no [exitLux] was read since: the dark has to last longer to go in again. */
    private var afterRise = false
    private val darkNeededMs get() = if (afterRise) rearmMs else enterAfterMs
    private var suspendedUntilMs = Long.MIN_VALUE
    private var lastNear: Boolean? = null

    /** A notice for the rider is up: the plan B does not go in meanwhile ([notice]). */
    private var noticeUp = false

    /** The light sensor read [value] lux at [nowMs]; [proximityNear] is the proximity sensor's reading (null: not known). The change it makes, if any. */
    fun light(value: Float, nowMs: Long, proximityNear: Boolean?): Change? {
        val uncovered = track(proximityNear, nowMs)
        lux = value
        if (value >= exitLux) afterRise = false
        if (dark) {
            floorLux = minOf(floorLux ?: value, value)
            return leave(value, nowMs)
        }
        if (value > enterLux || proximityNear == true) {
            darkSinceMs = null
            floorLux = null
        } else {
            if (darkSinceMs == null) darkSinceMs = nowMs
            floorLux = minOf(floorLux ?: value, value)
        }
        return uncovered ?: enter(nowMs)
    }

    /** The plan B is in and the light read [value]: out when it is light ([EXIT_LUX]) or has risen clearly over the pocket's own floor (the night's way out). */
    private fun leave(value: Float, nowMs: Long): Change? {
        val floor = floorLux ?: value
        val inMs = nowMs - inSinceMs
        val change = when {
            value >= exitLux -> Change.Light(value, inMs)
            value > enterLux && value >= floor * RELATIVE_FACTOR + RELATIVE_MARGIN_LUX -> Change.Rise(value, floor, inMs)
            else -> return null
        }
        dark = false
        afterRise = change is Change.Rise
        darkSinceMs = null
        floorLux = null
        return change
    }

    /**
     * The proximity sensor read [near] at [nowMs] (null: not known). Near: the dark is not counted (the proximity lock has the display off). From near to not near, the phone
     * is out of the pocket: the plan B goes out if it was in and the dark, if it goes on, is counted again from now and held off for [REARM_MS] (the rider is looking at the
     * screen). The change it makes, if any.
     */
    fun proximity(near: Boolean?, nowMs: Long): Change? = track(near, nowMs)

    private fun track(near: Boolean?, nowMs: Long): Change? {
        val wasNear = lastNear == true
        lastNear = near
        if (near == true && !dark) {
            darkSinceMs = null
            floorLux = null
        }
        return if (near != true && wasNear) uncovered(nowMs) else null
    }

    /** The proximity went from near to far at [nowMs]: out of the pocket. */
    private fun uncovered(nowMs: Long): Change {
        val wasIn = dark
        val inMs = nowMs - inSinceMs
        dark = false
        suspendedUntilMs = maxOf(suspendedUntilMs, nowMs + rearmMs)
        val dim = lux?.let { it <= enterLux } == true
        darkSinceMs = if (dim) nowMs else null
        floorLux = if (dim) lux else null
        return Change.Uncovered(wasIn, rearmMs, if (wasIn) inMs else 0L)
    }

    /**
     * Time went by with no new reading (a light sensor only speaks when the light changes): at [nowMs], whether the dark has lasted long enough to go in. Not while the
     * proximity says near (the proximity lock has the display off then, and that is the pocket's first plan), and not while a hold lasts (the power button's, the swipe's,
     * the proximity's uncovering).
     */
    fun look(nowMs: Long, proximityNear: Boolean?): Change? = track(proximityNear, nowMs) ?: enter(nowMs)

    private fun enter(nowMs: Long): Change? {
        val since = darkSinceMs
        val value = lux
        return when {
            noticeUp -> null
            dark || since == null || value == null -> null
            nowMs < suspendedUntilMs || nowMs - since < darkNeededMs -> null
            else -> {
                dark = true
                inSinceMs = nowMs
                Change.In(value, nowMs - since)
            }
        }
    }

    /** How long from [nowMs] until [look] may say yes, or null with no dark being counted: when to look again. */
    fun msUntilLook(nowMs: Long): Long? {
        val since = darkSinceMs ?: return null
        // A notice up holds the plan B off whatever the clock says ([enter]): there is nothing to look at, and a 0 here would have the screen post the look again every
        // few milliseconds for as long as the notice lasts (the phone in a pocket, the repair not made).
        if (dark || noticeUp) return null
        return maxOf(since + darkNeededMs, suspendedUntilMs).minus(nowMs).coerceAtLeast(0L)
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

    /** The long swipe on the black screen at [nowMs]: out, held off for [suspendMs]. Null when the plan B was not in (a swipe on the lock screen is the touch it always was). */
    fun swipe(nowMs: Long): Change? = handOut(nowMs) { Change.Swipe(suspendMs, it) }

    /** The lock screen left the front at [nowMs] with the plan B in (a gesture, the recents, a call): out and held off for [suspendMs]. Null when it was not in. */
    fun left(nowMs: Long): Change? = handOut(nowMs) { Change.Left(suspendMs, it) }

    private fun handOut(nowMs: Long, change: (Long) -> Change): Change? {
        if (!dark) return null
        val inMs = nowMs - inSinceMs
        dark = false
        suspendedUntilMs = nowMs + suspendMs
        darkSinceMs = nowMs
        return change(inMs)
    }

    /**
     * A notice that must be read ([on]: the guided repair of Android Auto) came or went at [nowMs]. Up: the plan B goes out if it was in, and stays out while it lasts
     * (the change says it; null when the state did not change). Gone: the dark is counted again from now, as after the power button.
     */
    fun notice(on: Boolean, nowMs: Long): Change? {
        if (on == noticeUp) return null
        noticeUp = on
        if (!on) {
            if (darkSinceMs != null) darkSinceMs = nowMs
            return null
        }
        val wasIn = dark
        if (wasIn) dark = false
        return Change.Notice(wasIn)
    }

    /** The lock mode ended (or the app left the front): nothing is in and nothing is counted; the hold stays. */
    fun ended() {
        dark = false
        darkSinceMs = null
        floorLux = null
        lux = null
        lastNear = null
        afterRise = false
    }

    companion object {
        /** Dark: this many lux or less. */
        const val ENTER_LUX = 3f

        /** Light again: this many lux or more. */
        const val EXIT_LUX = 10f

        /** The night's way out: the light is over this many times the lowest reading since the dark began, plus [RELATIVE_MARGIN_LUX] (and over [ENTER_LUX]). */
        const val RELATIVE_FACTOR = 2f

        /** The lux added to [RELATIVE_FACTOR] times the floor: from a pocket's 0 lux, 3 lux and a little is a street at night; with a floor of 1, 5. */
        const val RELATIVE_MARGIN_LUX = 3f

        /** The dark has to last this long, with no break and no touch ([REARM_MS] after the night's way out). */
        const val ENTER_AFTER_MS = 5_000L

        /** After the power button, or the long swipe, the plan B is held off for this long. */
        const val SUSPEND_MS = 60_000L

        /** After the proximity goes from near to far (the phone out of the pocket) the plan B is held off for this long; after the night's way out, the dark has to last it. */
        const val REARM_MS = 15_000L
    }
}
