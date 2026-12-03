package com.reau.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.reau.app.R
import com.reau.app.dash.video.VideoEncoder
import com.reau.app.settings.REauSettings
import com.reau.app.ui.components.Info
import com.reau.app.ui.components.SegmentedRow

/** How long the projection waits for a dash that is gone before it turns itself off (5, 10, 20 minutes, or never). */
@Composable
internal fun NoDashStop(s: REauSettings, change: (REauSettings) -> Unit) {
    val options = REauSettings.NO_DASH_STOP_MINUTES.map { minutes ->
        val label = if (minutes == 0) stringResource(R.string.no_dash_stop_never) else stringResource(R.string.no_dash_stop_minutes, minutes)
        label to "no_dash_stop_$minutes"
    }
    SegmentedRow(
        stringResource(R.string.no_dash_stop_title), options, REauSettings.NO_DASH_STOP_MINUTES.indexOf(s.noDashStopMinutes),
        { change(s.copy(noDashStopMinutes = REauSettings.NO_DASH_STOP_MINUTES[it])) },
        sub = stringResource(if (s.noDashStopMinutes == 0) R.string.no_dash_stop_sub_never else R.string.no_dash_stop_sub),
        now = true, info = Info(stringResource(R.string.no_dash_stop_title), stringResource(R.string.no_dash_stop_info)), tag = "no_dash_stop",
    )
}

/** The projection comes back by itself when the phone's system ends REau in the middle of a ride; on by default. */
@Composable
internal fun ResumeAfterKill(s: REauSettings, change: (REauSettings) -> Unit) {
    SettingSwitch(
        R.string.resume_after_kill_title, R.string.resume_after_kill_sub, R.string.resume_after_kill, s.resumeAfterKill, "resume_after_kill", now = true,
    ) {
        change(s.copy(resumeAfterKill = it))
    }
}

/**
 * The experimental test of the video's encoder (26/11/2026): the phone's own or Android's software one, as two segments (tags `video_encoder`, `video_encoder_PHONE`,
 * `video_encoder_SOFTWARE`). Read when the video opens, so it counts from the next stream (no "now" chip). The row of a debug build only ([videoEncoderRow]).
 */
@Composable
internal fun VideoEncoderChoice(s: REauSettings, change: (REauSettings) -> Unit) {
    val names = mapOf(VideoEncoder.PHONE to R.string.video_encoder_phone, VideoEncoder.SOFTWARE to R.string.video_encoder_software)
    SegmentedRow(
        stringResource(R.string.video_encoder_title),
        VideoEncoder.entries.map { stringResource(names.getValue(it)) to "video_encoder_${it.name}" },
        VideoEncoder.entries.indexOf(s.videoEncoder),
        { change(s.copy(videoEncoder = VideoEncoder.entries[it])) },
        sub = stringResource(R.string.video_encoder_sub),
        info = Info(stringResource(R.string.video_encoder_title), stringResource(R.string.video_encoder_info)),
        tag = "video_encoder",
    )
}

/**
 * The debug build's test "Lighter video: 200/100 kbps" ([com.reau.app.dash.video.LightVideo]): a switch, off from the factory, red as the other experimental rows. Read when the video
 * opens, so it counts from the next stream (no "now" chip).
 */
@Composable
internal fun LightVideoSwitch(s: REauSettings, change: (REauSettings) -> Unit) {
    SettingSwitch(R.string.light_video_title, R.string.light_video_sub, R.string.light_video, s.lightVideo, "light_video") {
        change(s.copy(lightVideo = it))
    }
}

/**
 * The row of the encoder's choice for the settings' list, or none: it is shown only in a debug build ([debugBuild]; the owner's decision of 28/11/2026), in red and saying
 * "experimental" as its title does. A release has no row, and the encoder in force there is the phone's own ([REauSettings.videoEncoderInUse]).
 */
internal fun videoEncoderRow(s: REauSettings, change: (REauSettings) -> Unit, debugBuild: Boolean = com.reau.app.BuildConfig.DEBUG): (@Composable () -> Unit)? =
    if (debugBuild) ({ VideoEncoderChoice(s, change) }) else null

/** The row of the light video test for the settings' list, or none: a debug build's only ([debugBuild]), like [videoEncoderRow]; a release has no row and takes no stored value ([REauSettings.lightVideoInUse]). */
internal fun lightVideoRow(s: REauSettings, change: (REauSettings) -> Unit, debugBuild: Boolean = com.reau.app.BuildConfig.DEBUG): (@Composable () -> Unit)? =
    if (debugBuild) ({ LightVideoSwitch(s, change) }) else null
