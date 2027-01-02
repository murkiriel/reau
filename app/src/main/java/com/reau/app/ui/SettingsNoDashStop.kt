package com.reau.app.ui

import androidx.annotation.StringRes
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.reau.app.R
import com.reau.app.dash.video.VideoEncoder
import com.reau.app.settings.Advanced
import com.reau.app.settings.MediaTekPhone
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
 * "Sempre recortar o mapa" ([REauSettings.mapCropAlways]), off in every build: the map's crop on every screen of Android Auto, at once. A choice and no experiment; only the dash has a crop,
 * so it is dimmed in the pod mode.
 */
@Composable
internal fun MapCropAlways(s: REauSettings, change: (REauSettings) -> Unit, mode: ExperimentalMode = ExperimentalMode.PLAIN) {
    SettingSwitch(
        R.string.map_crop_always_title, R.string.map_crop_always_sub, R.string.map_crop_always_info, s.mapCropAlways, Advanced.MAP_CROP, now = true,
        mode = mode,
    ) {
        change(s.copy(mapCropAlways = it))
    }
}

/**
 * The reaction to a dash that goes quiet with its Wi-Fi joined, off by default: the video held from 2 s and the session redone only after 10 s (see [REauSettings.quietReaction]).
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

/** The words of the encoder's row: its line, its long text, and whether the line is a warning. */
internal data class EncoderTexts(@param:StringRes val sub: Int, @param:StringRes val info: Int, val warns: Boolean)

/**
 * The words of the row for this phone and this choice. On a MediaTek phone ([MediaTekPhone]) the long text recommends Android's software encoder (the phone's own froze the dash's
 * picture there) and, with the phone's own chosen, the line under the title is a warning. On any other phone the words are the same for both choices.
 */
internal fun encoderTexts(mediaTek: Boolean, chosen: VideoEncoder): EncoderTexts {
    val warns = mediaTek && chosen == VideoEncoder.PHONE
    return EncoderTexts(
        sub = if (warns) R.string.video_encoder_mediatek_warning else R.string.video_encoder_sub,
        info = if (mediaTek) R.string.video_encoder_info_mediatek else R.string.video_encoder_info,
        warns = warns,
    )
}

/**
 * The choice of the video's encoder: the phone's own or Android's software one, as two segments (tags `video_encoder`, `video_encoder_PHONE`, `video_encoder_SOFTWARE`). Read when
 * the video opens, so it counts from the next stream (no "now" chip). The second row of [ScreenKeepGroup] in every build (the owner's decision of 03/12/2026: it was a test of the
 * debug build until then). On a MediaTek phone the words warn about the phone's own encoder ([encoderTexts]); nothing blocks the choice and nothing changes it.
 */
@Composable
internal fun VideoEncoderChoice(
    s: REauSettings,
    change: (REauSettings) -> Unit,
    mediaTek: Boolean = MediaTekPhone.currentKept(LocalContext.current),
) {
    val texts = encoderTexts(mediaTek, s.videoEncoder)
    val names = mapOf(VideoEncoder.PHONE to R.string.video_encoder_phone, VideoEncoder.SOFTWARE to R.string.video_encoder_software)
    SegmentedRow(
        stringResource(R.string.video_encoder_title),
        VideoEncoder.entries.map { stringResource(names.getValue(it)) to "video_encoder_${it.name}" },
        VideoEncoder.entries.indexOf(s.videoEncoder),
        { change(s.copy(videoEncoder = VideoEncoder.entries[it], videoEncoderMediaTekDefault = false)) },
        sub = stringResource(texts.sub),
        subColor = if (texts.warns) MaterialTheme.colorScheme.error else null,
        info = Info(stringResource(R.string.video_encoder_title), stringResource(texts.info)),
        tag = "video_encoder",
    )
}
