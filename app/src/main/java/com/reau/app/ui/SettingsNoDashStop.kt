package com.reau.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.reau.app.R
import com.reau.app.dash.video.VideoEncoder
import com.reau.app.settings.Advanced
import com.reau.app.settings.REauSettings
import com.reau.app.ui.components.Info
import com.reau.app.ui.components.RowAction
import com.reau.app.ui.components.RowButton
import com.reau.app.ui.components.SegmentedRow
import com.reau.app.ui.components.SwitchRow

/** How long the projection waits for a dash (in the pod mode, a Tripper Pod) that is gone before it turns itself off (5, 10, 20 minutes, or never). */
@Composable
internal fun NoDashStop(s: REauSettings, change: (REauSettings) -> Unit, pod: Boolean = false) {
    val options = REauSettings.NO_DASH_STOP_MINUTES.map { minutes ->
        val label = if (minutes == 0) stringResource(R.string.no_dash_stop_never) else stringResource(R.string.no_dash_stop_minutes, minutes)
        label to "no_dash_stop_$minutes"
    }
    // The Tripper Pod mode has its own words: there is no dash to be without, and a Pod on its clock is given longer.
    val title = stringResource(if (pod) R.string.no_dash_stop_title_pod else R.string.no_dash_stop_title)
    val never = if (pod) R.string.no_dash_stop_sub_never_pod else R.string.no_dash_stop_sub_never
    val some = if (pod) R.string.no_dash_stop_sub_pod else R.string.no_dash_stop_sub
    val info = stringResource(if (pod) R.string.no_dash_stop_info_pod else R.string.no_dash_stop_info)
    SegmentedRow(
        title, options, REauSettings.NO_DASH_STOP_MINUTES.indexOf(s.noDashStopMinutes),
        { change(s.copy(noDashStopMinutes = REauSettings.NO_DASH_STOP_MINUTES[it])) },
        sub = stringResource(if (s.noDashStopMinutes == 0) never else some),
        now = true, info = Info(title, info), tag = "no_dash_stop",
    )
}

/**
 * The projection comes back by itself when the phone's system ends REau in the middle of a ride; on by default in the Dev build. Of the debug build only (03/12/2026): its row is in the
 * group "Avançado" ([AdvancedGroup]), in red, and a release has neither the row nor the resuming ([REauSettings.resumeAfterKillInUse]).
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
 * "Apresentar-se como Desktop Head Unit do Google" (the owner's decision of 18/12/2026): the identity REau tells Android Auto, REau's own (off, the default of a release) or Google's head unit emulator (on, the Dev build's default).
 * In every build, the first row of the group "Avançado" ([AdvancedGroup]), with no red mark: it is no experiment of the video but a choice. Android Auto is told when a session begins, so it counts from the next time
 * the rider turns on: no "now" chip. See [REauSettings.googleHeadUnit].
 */
@Composable
internal fun GoogleHeadUnit(s: REauSettings, change: (REauSettings) -> Unit) {
    SettingSwitch(
        R.string.google_head_unit_title, R.string.google_head_unit_sub, R.string.google_head_unit, s.googleHeadUnit, Advanced.GOOGLE_HEAD_UNIT,
    ) {
        change(s.copy(googleHeadUnit = it))
    }
}

/**
 * "Trocar o recorte automaticamente" (the little neural net on or off, [REauSettings.autoCrop]): on by default in every build, in the group "Avançado"
 * ([AdvancedGroup]) since 22/12/2026 (it was over the tabs of the fit), with no red mark. Off, the tab marked on the Android Auto screen is the one crop of
 * every screen ([REauSettings.fixedCrop]). A running projection takes it at once ([com.reau.app.service.LiveTuning.Step.AUTO_CROP]), so the row has the "now"
 * chip.
 */
@Composable
internal fun AutoCropSwitch(s: REauSettings, change: (REauSettings) -> Unit, mode: ExperimentalMode = ExperimentalMode.PLAIN) {
    val sub = if (s.autoCrop) R.string.auto_crop_on_sub else R.string.auto_crop_off_sub
    SettingSwitch(R.string.auto_crop_title, sub, R.string.auto_crop_info, s.autoCrop, Advanced.AUTO_CROP, now = true, mode = mode) {
        change(s.copy(autoCrop = it))
    }
}

/**
 * "Reconhecer o mapa pela barra do Android Auto" ([REauSettings.barMap]): on by default in every build, in the group "Avançado" ([AdvancedGroup]). It acts
 * only with "Trocar o recorte automaticamente" on and Android Auto 18.3 or newer. A running projection takes it from the next look, so the row has the "now" chip.
 */
@Composable
internal fun BarMapSwitch(s: REauSettings, change: (REauSettings) -> Unit, mode: ExperimentalMode = ExperimentalMode.PLAIN) {
    SettingSwitch(R.string.bar_map_title, R.string.bar_map_sub, R.string.bar_map_info, s.barMap, Advanced.BAR_MAP, now = true, mode = mode) {
        change(s.copy(barMap = it))
    }
}

/**
 * The reaction to a dash that goes quiet with its Wi-Fi joined, on by default: the video held from 2 s and the session redone only after 10 s (see [REauSettings.quietReaction]).
 * An experiment of the debug build only (04/12/2026), to compare on the rides: in the group "Avançado" ([AdvancedGroup]), in red; a release has neither the row nor the reaction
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
 * "Vídeo mais forte" (R86, the owner's request of 06/12/2026; a bitrate alone since 16/12/2026): profile A at 512 kbps and B at 256 kbps instead of 400 and 200 kbps, in either video pace, off by default in a release and on in the Dev build. In every build (the owner's decision of 18/12/2026), to compare the drops of the two on the rides:
 * in the group "Avançado" ([AdvancedGroup]), in red ("experimental"); it is the rider's choice ([REauSettings.strongerVideoInUse]) and, off, the bitrates are the ones of always. A change counts at once, as a new stream to the dash ([com.reau.app.service.LiveTuning.Step.NEW_STREAM]), so the row has the "now" chip.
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
 * "Conter quadros grandes" (the owner's decision of 11/12/2026): the opening starts its keyframes small and climbing, a P frame over a ceiling lowers the bitrate for a few seconds, and any frame over it leaves its packets further
 * apart; off by default in a release and on in the Dev build, to be tried on the rides. In every build (the owner's decision of 18/12/2026): in the group "Avançado" ([AdvancedGroup]), in red ("experimental"); it is the
 * rider's choice ([REauSettings.containBigFramesInUse]) and, off, a stream is as it always was. It is read when a stream starts, so a change counts from the next stream: the row has no "now" chip.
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
 * send with the compositor drawing and the dash alive; on by default in the Dev build. Of the debug build only: in the group "Avançado" ([AdvancedGroup]), in red; a release has neither the row nor the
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
