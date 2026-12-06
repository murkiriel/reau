package com.reau.app.service

/**
 * The decision of "Tela acesa com o celular bloqueado", with no Android in it: given the rider's choice and what the function has just done, does the screen
 * light now (the moment it goes off). [ScreenKeeper] asks it and does the lighting. The modes by interval (every 30 s to 4 min) were tried in the 0.3.9x series and
 * could not light a screen that was already locked: only "sempre que a tela apagar" is left.
 */
internal object ScreenKeepPolicy {
    /** Nothing lights again within this long of the last light: the screen cannot be turned on and off in a loop that drains the battery. */
    const val MIN_GAP_MS = 3_000L

    /**
     * Why nothing is lit, in one word for the log, or null when the screen is to be lit. [sinceLastWakeMs] is null before the first light. [pausedByRider]: the rider
     * paused the function for this projection. It lights wherever the phone is, a pocket too: the rider wanted the function to hold the phone awake, so the function itself
     * asks no sensor. The one exception is [proximity] (0.3.99): REau's own lock holds the proximity wake lock and [proximityCovers] says the display is off because the
     * sensor is covered, so lighting it would only fight the sensor. [panel] is the dash's absence ([ScreenKeepPanel.absentMs], null when it is there): once it is over its limit
     * the screen is no longer lit, for a bike that was switched off with the projection left on would otherwise light it for hours (a ride of 05/12: 76 minutes,
     * 394 lights, the battery from 67 % to 30 %); the light comes back by itself with the dash.
     */
    fun why(
        enabled: Boolean,
        sinceLastWakeMs: Long?,
        pausedByRider: Boolean = false,
        proximity: Boolean = false,
        panel: ScreenKeepPanel.Absence? = null,
    ): String? = when {
        !enabled -> WHY_OFF
        // "Apagar a tela nesta viagem": the rider asked for the screen to go off, for this projection only.
        pausedByRider -> WHY_PAUSED
        // The proximity lock turned the display off on purpose (a pocket): no light, and no count of the gap or of the dark retries.
        proximity -> WHY_PROXIMITY
        // No dash for a while: nobody is riding, so the screen is let go to the phone's own timeout.
        panel?.over == true -> WHY_NO_PANEL
        sinceLastWakeMs != null && sinceLastWakeMs in 0L until MIN_GAP_MS -> WHY_GAP
        else -> null
    }

    const val WHY_OFF = "off"
    const val WHY_PAUSED = "paused"
    const val WHY_GAP = "gap"
    const val WHY_PROXIMITY = "proximity"
    const val WHY_NO_PANEL = "no-panel"

    /**
     * How long a display that went off is given for the sensor to say "covered" (and a sensor that said "far" is given after it changed): the display's change and the sensor's
     * event come by two roads and either may be first. Inside this time a "far" reading is not yet proof that the screen went off for another reason.
     */
    const val PROXIMITY_GRACE_MS = 1_500L

    /**
     * Whether a display that is not on is off because REau's proximity wake lock ([ProximityLock]) holds it so (0.3.99), and not for another reason (the power button, a
     * timeout): [held] the lock is held now, [interactive] `PowerManager.isInteractive` (the proximity lock does not change it, a real sleep does, but during a projection of
     * Android Auto it stays true, so it is not enough alone), [near] the proximity sensor's last reading (covered, uncovered or not known: no sensor, or none yet), and
     * [quietMs] how long both the display's state and the sensor have been unchanged. Not held or not interactive: a real off. A sensor that is covered: the lock. A sensor
     * that says uncovered, or has not said anything yet (none, or no reading since the lock was taken): not the lock, unless it or the display changed less than
     * [PROXIMITY_GRACE_MS] ago (the other road may be late). An unknown sensor is covered only for that grace, never for good: with no sensor to be heard a real off during a
     * projection (where `isInteractive` stays true) would otherwise be taken for the lock's for ever, and the screen would stay dark with nothing to bring it back.
     */
    fun proximityCovers(held: Boolean, interactive: Boolean, near: Boolean?, quietMs: Long): Boolean =
        held && interactive && (near == true || quietMs < PROXIMITY_GRACE_MS)

    /** The sensor's last reading, as one word for the log. */
    fun proximityNearText(near: Boolean?): String = when (near) {
        true -> "near"
        false -> "far"
        null -> "unknown"
    }

    /** The line of a decision not to light the screen: the reason. */
    fun nothingLine(why: String) = "nothing trigger=screenoff reason=$why"

    /** Where a change of the screen's state was seen: the display's listener, the SCREEN_OFF/SCREEN_ON broadcast, or the safety tick. */
    enum class Via(val logName: String) { LISTENER("listener"), BROADCAST("broadcast"), TICK("tick") }

    /** How often the safety tick looks at the display while the function is on and the projection runs: it serves when the display's listener fails. */
    const val TICK_MS = 5_000L

    /**
     * What the function knows of the screen: off or on, from the default display's state (during a projection of Android Auto the phone stays "interactive" and no
     * SCREEN_OFF broadcast comes, found in the 0.3.92 test). The three sources say the same thing, so a change is taken once, from whoever sees it first.
     */
    class DisplayEdge(off: Boolean = false) {
        var off = off
            private set
        private var group = ScreenLockLog.Grouper()

        /** What [heard] says of a change: [line] is what to write, or null when the change is taken but its line is left out (grouped, see [heard]). */
        class Change(val line: String?)

        /**
         * [nowOff] was seen by [via] at [nowMs]: null when the screen was already known to be so, else the change. Its line is the first one at once and then at most one in
         * [ScreenLockLog.GROUP_MS] with the count of changes so far (`display off via=listener n=7`): a sensor that flaps in a pocket would fill the log with them.
         */
        fun heard(nowOff: Boolean, via: Via, nowMs: Long): Change? {
            if (nowOff == off) return null
            off = nowOff
            val line = group.hit(nowMs)?.let { count ->
                "display ${if (nowOff) "off" else "on"} via=${via.logName}" + if (count > 1L) " n=$count" else ""
            }
            return Change(line)
        }

        /** The screen is known to be [nowOff] with no change to say (the function begins). */
        fun reset(nowOff: Boolean) {
            off = nowOff
            group = ScreenLockLog.Grouper()
        }
    }

    /** Whether a `Display.STATE_*` of the default display is the screen gone off: anything but on (`Display.STATE_ON`, 2). */
    fun displayOff(state: Int): Boolean = state != DISPLAY_ON

    private const val DISPLAY_ON = 2

    /** Seconds since the screen went off, rounded down, for the log's `after=Ns`. */
    fun secondsOff(offSinceMs: Long, nowMs: Long): Long = ((nowMs - offSinceMs).coerceAtLeast(0L)) / 1_000L

    /** The ride log's lines, under the tag [TAG] (so the file reads `[screen-keep] on mode=off lockui=off`). */
    const val TAG = "screen-keep"

    /** The line for the function going on (`mode=off` is the one mode of the light, "sempre que a tela apagar", and `lockui=on` the screen over the lock: kept as the readers of the log know them). */
    const val ON_LINE = "on mode=off lockui=on"

    /** The line for a light of the screen, with what asked for it: the screen going off ([REASON_SCREENOFF]), the function beginning with the screen already off ([REASON_START]) or the safety tick finding it still dark ([REASON_DARK]). */
    fun wakeLine(afterSeconds: Long, reason: String = REASON_SCREENOFF) = "wake reason=$reason after=${afterSeconds}s"

    const val REASON_SCREENOFF = "screenoff"
    const val REASON_START = "start"
    const val REASON_DARK = "dark"

    /** The dash came back and the screen had gone off while it was away (and was not lit then, [WHY_NO_PANEL]): it is lit now. */
    const val REASON_PANEL = "panel"

    /** How long after a light the screen must still be off for the safety tick to light it again (the gap [MIN_GAP_MS] is respected by the decision as always). */
    const val DARK_AFTER_MS = MIN_GAP_MS

    /** How many times in a row the tick lights a screen that stays dark: a phone that ignores the light is not asked for ever (the count starts again when the screen is seen on). */
    const val MAX_DARK_TRIES = 3

    /**
     * Whether the safety tick lights the screen again: the display is still off ([displayOff]) after a light was asked ([lightAsked], and the screen not seen on since),
     * [sinceLastWakeMs] ago, which is at least [DARK_AFTER_MS], and fewer than [MAX_DARK_TRIES] tries were made. A light that did not light the screen is not repeated by any event,
     * for the state of the display did not change.
     */
    fun darkRetry(displayOff: Boolean, lightAsked: Boolean, sinceLastWakeMs: Long?, tries: Int): Boolean =
        displayOff && lightAsked && sinceLastWakeMs != null && sinceLastWakeMs >= DARK_AFTER_MS && tries < MAX_DARK_TRIES

    const val OFF_LINE = "off"

    /** The rider pressed "Apagar a tela nesta viagem" on the screen over the lock screen. */
    const val PAUSED_LINE = "paused by rider"

    /** The app's activity set showWhenLocked and turnScreenOn (the function and its lock-screen choice are on and the projection runs). */
    const val ARMED_LINE = "lockui armed"

    /** The mode ended over the lock screen with the activity still in front (the screen went off): REau's lock screen went in again, so the main screen is never over it. */
    const val AGAIN_LINE = "lockui again"

    /** The mode ended over the lock screen with the projection (the arming ends with it): the activity is no longer shown over the lock screen until it is resumed. */
    const val HIDDEN_LINE = "lockui hidden"

    /** The mode went in again too many times in a short while: the activity is no longer shown over the lock screen until it is resumed ([com.reau.app.service.ScreenLock.ReentryBrake]). */
    const val BRAKE_LINE = "lockui brake"

    /** The activity was in front over the lock screen with no mode over it ([ScreenLock.needsGuard]): the window got the focus, or the display lit ([why]). */
    fun guardLine(why: String) = "lockui guard ($why)"
    const val GUARD_FOCUS = "focus"
    const val GUARD_DISPLAY = "display"

    /** The phone's lock screen locked with the activity already in front and the screen already lit (a trust agent lost its trust): no focus or display change comes with it. */
    const val GUARD_KEYGUARD = "keyguard"

    /** The app's activity was resumed over the lock screen and showed its screen of the function. */
    const val SHOWN_LINE = "lockui shown"

    /** The screen was lit with the phone locked but REau was not the activity in front (the rider was in another app): nothing could show. */
    const val NOT_FRONT_LINE = "lockui not-front"

    /** The screen was lit and REau was in front, but the phone had no lock screen up: nothing to show it over. */
    const val NO_KEYGUARD_LINE = "lockui no-keyguard"

    /**
     * What a moment after a light of the screen says of the lock screen choice: [NOT_FRONT_LINE] when the app's activity is not the resumed one, [NO_KEYGUARD_LINE] when it
     * is and the phone is not locked, and null when it is in front over the lock screen (the activity itself says [SHOWN_LINE] then).
     */
    fun frontLine(activityResumed: Boolean, keyguardLocked: Boolean): String? = when {
        !activityResumed -> NOT_FRONT_LINE
        !keyguardLocked -> NO_KEYGUARD_LINE
        else -> null
    }
}
