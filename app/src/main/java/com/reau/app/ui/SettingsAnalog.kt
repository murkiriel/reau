package com.reau.app.ui

import androidx.compose.runtime.Composable
import com.reau.app.R
import com.reau.app.settings.REauSettings

/**
 * The debug build's tool of the analog screen ([com.reau.app.service.AnalogHold]): with the dash showing only its instruments REau stops making the video and takes
 * Android Auto's video focus away, and starts a new stream when the dash is digital again. Read at each change of the dash's screen and at the switch itself, so it counts at once.
 */
@Composable
internal fun AnalogStopsVideoSwitch(s: REauSettings, change: (REauSettings) -> Unit) {
    SettingSwitch(
        R.string.analog_stops_video_title, R.string.analog_stops_video_sub, R.string.analog_stops_video, s.analogStopsVideo, "analog_stops_video", now = true,
    ) {
        change(s.copy(analogStopsVideo = it))
    }
}

/**
 * The row of the analog screen's tool for the settings' list, or none: it is shown only in a debug build ([debugBuild]); a release has no row and the tool does not act
 * ([REauSettings.analogStopsVideoInUse]).
 */
internal fun analogStopsVideoRow(
    s: REauSettings,
    change: (REauSettings) -> Unit,
    debugBuild: Boolean = com.reau.app.BuildConfig.DEBUG,
): (@Composable () -> Unit)? = if (debugBuild) ({ AnalogStopsVideoSwitch(s, change) }) else null
