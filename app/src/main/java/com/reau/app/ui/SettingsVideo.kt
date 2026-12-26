package com.reau.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.reau.app.R
import com.reau.app.settings.REauSettings
import com.reau.app.settings.VideoProfiles
import com.reau.app.ui.components.Info
import com.reau.app.ui.components.LockedRow

// The stream's rate, bitrate, picture, mode and keyframe are fixed, in two profiles: the rows of the video group of SettingsScreen.kt are only shown, none is a choice
// (the pace is [VideoPaceChoice]'s). The first three used to be choices of a debug build.

/** The two video profiles by name and one short line each, and nothing else: the line carries the profile's bitrate, no other number. */
@Composable
internal fun ProfileNameRow(titleRes: Int, subRes: Int, bps: Int, tag: String) {
    LockedRow(stringResource(titleRes), stringResource(R.string.profile_fixed), tag, sub = stringResource(subRes, bps / 1000))
}

/**
 * The profiles whose bitrates the screen's words say: the video's own rule ([VideoProfiles.of]) with the rider's "Vídeo mais forte". The dash's raised limits are left out on purpose:
 * the two profiles then count for nothing, which the pace's row says, and their words stay theirs.
 */
internal fun REauSettings.saidProfiles(): VideoProfiles = VideoProfiles.of(videoPace, strongerVideoInUse())

/**
 * The stream's rate control, locked and always in sight at the end of the video group (the owner's decision of 02/12/2026; it was behind a "Detalhes" row that is gone, with a
 * line of the pace, the bitrate and the picture of each profile that is gone too: the subtitles of the two profiles say the bitrates). The dash showed why the values are
 * not choices (it does not stretch a smaller picture, it freezes when the size changes with the video running, it ignores the buttons at 12 fps and flickers the reserve icon at 8).
 */
@Composable
internal fun BitrateModeRow() {
    LockedRow(stringResource(R.string.bitrate_mode_title), stringResource(R.string.bitrate_cbr), "bitrate_mode")
}

/** The keyframe's interval of the settings (1 s), locked and in sight, after [BitrateModeRow]. */
@Composable
internal fun KeyframeRow(s: REauSettings) {
    LockedRow(stringResource(R.string.keyframe_title), "${s.keyframeSec} s", "keyframe")
}

/**
 * Fixed (REauSettings.sanitized): the profile by maneuver and the profile by speed are always on and, when they
 * disagree, the pessimistic one (profile B, the reduced) wins (fixed too, with no row). Shown, not to be touched.
 */
@Composable
internal fun ManeuverProfileRow() {
    LockedRow(
        stringResource(R.string.maneuver_fps_title), stringResource(R.string.profiles_on), "maneuver_fps_profile",
        info = Info(stringResource(R.string.maneuver_fps_title), stringResource(R.string.maneuver_profile_info)),
    )
}

/** The profile by speed, a row of its own after [ManeuverProfileRow], so the group draws its divider between the two. */
@Composable
internal fun SpeedProfileRow() {
    LockedRow(
        stringResource(R.string.speed_fps_title), stringResource(R.string.profiles_on), "speed_fps_profile",
        info = Info(stringResource(R.string.speed_fps_title), stringResource(R.string.speed_profile_info)),
    )
}
