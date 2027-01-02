package com.reau.app.stream

import com.reau.app.dash.DashConfig

/**
 * The pace of the screens of Android Auto that are not the navigation's (its app menu and the other apps): **6 frames a second, in both video paces**, at profile A's bitrate (the owner's decision of
 * 26/12/2026: the quality step, profile B, exists in the navigation alone). Only the pace changes: the encoder is built once for the pace of A and is never replaced for this. The heat takes it as it takes profile A: by the status the stream
 * started with, on the steps of [ThermalCeiling] over that 6 ([VideoLoop.governorFor]); heat that comes later moves neither, and it is never profile B's pace or bitrate.
 *
 * The encoder places a keyframe every `encoderFps × keyframeSec` frames, so at 6 fps with a hint of 4 (the Original pace) they would come every 0.67 s instead of every second (1.49 a second in the logs of
 * 31/10 and 01/11/2026). The encoder is asked for a longer interval ([DashLogic.encoderKeyframeSec], 2 s = 8 frames on a hint of 4) and the governor asks for the keyframe by the clock at every pace
 * ([DashLogic.paceSyncNeeded]), in the navigation too, timed from the keyframe that goes out so that they come one a second and not later ([StreamGovernor.askInMs] and [StreamGovernor.onClock]);
 * only the poll's fallback would leave them 1.25 to 1.5 s apart. An Original stream started hot is at 4 on every screen, and the keyframes are the encoder's own. The `idr=` of the windows at `target=6` is what to watch on the dash.
 *
 * It always runs ([com.reau.app.settings.REauSettings.lightScreenFps]; it is no longer a setting).
 *
 * Only the app menu is told with certainty (the display of `GhAppLauncherService`); a music screen and the map are the same display. A screen not recognised counts as the last one recognised
 * ([com.reau.app.aa.AaScreenWatch]: an unsure look keeps it). Pure, so the JVM tests cover it.
 */
internal class LightScreen(private val holdMs: Long = HOLD_MS) {
    private var on = false
    private var holdUntilMs = 0L

    /**
     * Whether the pace of the screens that are not the navigation's is on at [nowMs]: at once when the screen is one of them, and [holdMs] after it stops being (the screen's own read already holds a
     * new screen 400 ms, so this only smooths a flicker, and a touch that leaves the menu for the map does not keep that pace there).
     */
    fun update(light: Boolean, nowMs: Long): Boolean {
        if (light) {
            on = true
            holdUntilMs = nowMs + holdMs
        } else if (on && nowMs >= holdUntilMs) {
            on = false
        }
        return on
    }

    companion object {
        const val HOLD_MS = 500L

        /**
         * Whether [screen] is one that is not the navigation's: the app menu and the other apps (Spotify, the phone...). The navigation (Waze, Google Maps) follows the rider's profile, and so does a
         * session in which no screen was recognised yet.
         */
        fun wanted(screen: com.reau.app.aa.AaScreen): Boolean =
            screen == com.reau.app.aa.AaScreen.MENU || screen == com.reau.app.aa.AaScreen.APPS

        /**
         * The pace's rate on such a screen: [light] fps, never above [DashConfig.PROFILE_FULL_FPS]: the dash has trouble with its buttons and its reserve icon above 6 fps (measured on the bike,
         * 20/11/2026). Neither the profile's pace nor the heat of the moment enters into it: what the heat takes is taken from [light] when the stream starts ([VideoLoop.governorFor]).
         */
        fun fps(light: Int): Int = minOf(light, DashConfig.PROFILE_FULL_FPS)
    }
}
