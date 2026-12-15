package com.reau.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.reau.app.R
import com.reau.app.dash.video.VideoEncoder
import com.reau.app.settings.REauSettings
import com.reau.app.ui.components.Info
import com.reau.app.ui.components.RowAction
import com.reau.app.ui.components.RowButton
import com.reau.app.ui.components.SegmentedRow
import com.reau.app.ui.components.SwitchRow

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

/**
 * The projection comes back by itself when the phone's system ends REau in the middle of a ride; on by default. An experiment of the debug build only (03/12/2026): its row is in the
 * section "Experimental" ([ExperimentalGroup]), in red, and a release has neither the row nor the resuming ([REauSettings.resumeAfterKillInUse]).
 */
@Composable
internal fun ResumeAfterKill(s: REauSettings, change: (REauSettings) -> Unit, mode: ExperimentalMode = ExperimentalMode.PLAIN) {
    SettingSwitch(
        R.string.resume_after_kill_title, R.string.resume_after_kill_sub, R.string.resume_after_kill, s.resumeAfterKill, "resume_after_kill", now = true,
        mode = mode,
    ) {
        change(s.copy(resumeAfterKill = it))
    }
}

/**
 * The reaction to a dash that goes quiet with its Wi-Fi joined, on by default: the video held from 2 s and the session redone only after 10 s (see [REauSettings.quietReaction]).
 * An experiment of the debug build only (04/12/2026), to compare on the rides: in the section "Experimental" ([ExperimentalGroup]), in red; a release has neither the row nor the reaction
 * ([REauSettings.quietReactionInUse]).
 */
@Composable
internal fun QuietReaction(s: REauSettings, change: (REauSettings) -> Unit, mode: ExperimentalMode = ExperimentalMode.PLAIN) {
    SettingSwitch(
        R.string.quiet_reaction_title, R.string.quiet_reaction_sub, R.string.quiet_reaction, s.quietReaction, "quiet_reaction", now = true,
        mode = mode,
    ) {
        change(s.copy(quietReaction = it))
    }
}

/**
 * "Vídeo mais forte" (R86, the owner's request of 06/12/2026): profile A at 6 fps / 512 kbps and B at 4 fps / 256 kbps instead of 400 and 200 kbps, off by default. An experiment of the debug
 * build only, to compare the drops of the two on the rides: in the section "Experimental" ([ExperimentalGroup]), in red; a release has neither the row nor the numbers
 * ([REauSettings.strongerVideoInUse]). A change counts at once, as a new stream to the dash ([com.reau.app.service.LiveTuning.Step.NEW_STREAM]), so the row has the "now" chip.
 */
@Composable
internal fun StrongerVideo(s: REauSettings, change: (REauSettings) -> Unit, mode: ExperimentalMode = ExperimentalMode.PLAIN) {
    SettingSwitch(
        R.string.stronger_video_title, R.string.stronger_video_sub, R.string.stronger_video, s.strongerVideo, "stronger_video", now = true,
        mode = mode,
    ) {
        change(s.copy(strongerVideo = it))
    }
}

/**
 * "Entrada rápida no modo mapa" (the owner's request of 09/12/2026): the pauses between the four route cards of the nav mode's entry are 100 ms each instead of 100, 500, 500 and 500, on by
 * default since 10/12/2026 (see [REauSettings.fastNavEntry]). An experiment of the debug build only: in the section "Experimental" ([ExperimentalGroup]), in red; a release has neither the row nor the short pauses
 * ([REauSettings.fastNavEntryInUse]). It is read when the nav mode opens, so a change counts from the next connection: the row has no "now" chip.
 */
@Composable
internal fun FastNavEntry(s: REauSettings, change: (REauSettings) -> Unit, mode: ExperimentalMode = ExperimentalMode.PLAIN) {
    SettingSwitch(
        R.string.fast_nav_entry_title, R.string.fast_nav_entry_sub, R.string.fast_nav_entry, s.fastNavEntry, "fast_nav_entry",
        mode = mode,
    ) {
        change(s.copy(fastNavEntry = it))
    }
}

/**
 * "Aparecer como o emulador do Google" (the owner's request of 10/12/2026): the head unit announces itself to Android Auto as Google's "Desktop Head Unit" instead of "REau", to see whether Android Auto
 * then shows the apps installed from outside the Play Store; off by default. An experiment of the debug build only: in the section "Experimental" ([ExperimentalGroup]), in red; a release has neither the
 * row nor the identity ([REauSettings.dhuIdentityInUse]). It is read when an Android Auto session begins, so a change counts from the next connection: the row has no "now" chip.
 */
@Composable
internal fun DhuIdentity(s: REauSettings, change: (REauSettings) -> Unit, mode: ExperimentalMode = ExperimentalMode.PLAIN) {
    SettingSwitch(
        R.string.dhu_identity_title, R.string.dhu_identity_sub, R.string.dhu_identity, s.dhuIdentity, "dhu_identity",
        mode = mode,
    ) {
        change(s.copy(dhuIdentity = it))
    }
}

/**
 * "Conter quadros grandes" (the owner's decision of 11/12/2026): the opening starts its keyframes small and climbing, a P frame over a ceiling lowers the bitrate for a few seconds, and any frame over it leaves its packets further
 * apart; on by default, to be tried on the rides. An experiment of the debug build only: in the section "Experimental" ([ExperimentalGroup]), in red; a release has neither the row nor the containment
 * ([REauSettings.containBigFramesInUse]). It is read when a stream starts, so a change counts from the next stream: the row has no "now" chip.
 */
@Composable
internal fun ContainBigFrames(s: REauSettings, change: (REauSettings) -> Unit, mode: ExperimentalMode = ExperimentalMode.PLAIN) {
    SettingSwitch(
        R.string.contain_big_frames_title, R.string.contain_big_frames_sub, R.string.contain_big_frames, s.containBigFrames, "contain_big_frames",
        mode = mode,
    ) {
        change(s.copy(containBigFrames = it))
    }
}

/**
 * "Reagir à saída de vídeo parada" (the owner's authorization of 15/12/2026): the video session is ended as a lost link, and made again by the app's reconnection, when the way out of the video stands still for 5 s inside one
 * send with the compositor drawing and the dash alive; on by default in the test build. An experiment of the debug build only: in the section "Experimental" ([ExperimentalGroup]), in red; a release has neither the row nor the
 * reaction ([REauSettings.stalledOutputReactionInUse]). It is read when a stream starts, so a change counts from the next stream: the row has no "now" chip.
 */
@Composable
internal fun ReactToStalledOutput(s: REauSettings, change: (REauSettings) -> Unit, mode: ExperimentalMode = ExperimentalMode.PLAIN) {
    SettingSwitch(
        R.string.react_stalled_output_title, R.string.react_stalled_output_sub, R.string.react_stalled_output, s.reactToStalledOutput, "react_stalled_output",
        mode = mode,
    ) {
        change(s.copy(reactToStalledOutput = it))
    }
}

/**
 * The choice of the video's encoder: the phone's own or Android's software one, as two segments (tags `video_encoder`, `video_encoder_PHONE`, `video_encoder_SOFTWARE`). Read when
 * the video opens, so it counts from the next stream (no "now" chip). The second row of [ScreenKeepGroup] in every build (the owner's decision of 03/12/2026: it was a test of the
 * debug build until then).
 */
@Composable
internal fun VideoEncoderChoice(s: REauSettings, change: (REauSettings) -> Unit) {
    val names = mapOf(VideoEncoder.PHONE to R.string.video_encoder_phone, VideoEncoder.SOFTWARE to R.string.video_encoder_software)
    SegmentedRow(
        stringResource(R.string.video_encoder_title),
        VideoEncoder.entries.map { stringResource(names.getValue(it)) to "video_encoder_${it.name}" },
        VideoEncoder.entries.indexOf(s.videoEncoder),
        { change(s.copy(videoEncoder = VideoEncoder.entries[it], videoEncoderMediaTekDefault = false)) },
        sub = stringResource(R.string.video_encoder_sub),
        info = Info(stringResource(R.string.video_encoder_title), stringResource(R.string.video_encoder_info)),
        tag = "video_encoder",
    )
}
