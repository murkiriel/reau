package com.reau.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.reau.app.R
import com.reau.app.settings.Advanced
import com.reau.app.settings.REauSettings
import com.reau.app.settings.VideoPace
import com.reau.app.ui.components.Info
import com.reau.app.ui.components.SegmentedRow

/**
 * The video's pace (plan 32, 20/11/2026): REau (profile A at 6 fps, B at 3) or Original (4 and 2), as two segments, REau first (tags `video_pace`,
 * `video_pace_REAU`, `video_pace_ORIGINAL`). A normal setting in a debug and in a release build, taken at once with the projection on.
 */
@Composable
internal fun VideoPaceChoice(s: REauSettings, change: (REauSettings) -> Unit) {
    val names = mapOf(VideoPace.REAU to R.string.video_pace_reau, VideoPace.ORIGINAL to R.string.video_pace_original)
    // With the dash's limits raised there is one profile and the pace counts for nothing: the choice is kept, not to be touched.
    val locked = s.raisedLimitsInUse()
    val said = s.saidProfiles()
    SegmentedRow(
        stringResource(R.string.video_pace_title),
        VideoPace.entries.map { stringResource(names.getValue(it)) to "video_pace_${it.name}" },
        VideoPace.entries.indexOf(s.videoPace),
        { change(s.copy(videoPace = VideoPace.entries[it])) },
        sub = stringResource(if (locked) R.string.raised_limits_locks else R.string.video_pace_sub),
        enabled = !locked,
        now = true,
        info = Info(
            stringResource(R.string.video_pace_title),
            stringResource(R.string.video_pace_info, said.fullBps / 1000, said.reducedBps / 1000),
        ),
        tag = "video_pace",
    )
}

/**
 * "Aumentar os limites do painel" (the owner's request of 25/12/2026, on trial): one profile for everything, 12 fps at 1024 kbps with a 32 kB keyframe cap; off as it comes, and in red ("experimental").
 * A change counts at once, as a new stream to the dash, so the row has the "now" chip. See [REauSettings.raisedLimits].
 */
@Composable
internal fun RaisedDashLimits(s: REauSettings, change: (REauSettings) -> Unit, mode: ExperimentalMode = ExperimentalMode.PLAIN) {
    SettingSwitch(
        R.string.raised_limits_title, R.string.raised_limits_sub, R.string.raised_limits, s.raisedLimits, Advanced.RAISED_LIMITS, now = true,
        mode = mode,
    ) {
        change(s.copy(raisedLimits = it))
    }
}
