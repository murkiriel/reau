package com.reau.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.reau.app.R
import com.reau.app.dash.DashTrial
import com.reau.app.dash.NoTimeTrial
import com.reau.app.settings.Advanced
import com.reau.app.settings.REauSettings
import com.reau.app.ui.components.Info
import com.reau.app.ui.components.SegmentedRow

/**
 * The rows of the dash's trials, the last of the group "Avançado" of the debug build: a switch for each [DashTrial] (tagged by its key) and the choice of the arrival with no time. All for the dash alone, in red
 * ("experimental"), with one text behind every (i) (the test phone's has its own). A [DashTrial.standard] one is in a release too, not in red, with a text of its own. No "NA HORA" chip: what each trial changes is read when the video, the connection or the next message comes.
 */
internal fun dashTrialRows(s: REauSettings, change: (REauSettings) -> Unit, mode: ExperimentalMode): List<ModeRow> =
    DashTrial.entries.map { trial -> ModeRow(trial.key, Serves.DASH) { DashTrialSwitch(trial, s, change, mode) } } +
        ModeRow(Advanced.NO_TIME, Serves.DASH) { NoTimeChoice(s, change, mode) }

@Composable
private fun DashTrialSwitch(trial: DashTrial, s: REauSettings, change: (REauSettings) -> Unit, mode: ExperimentalMode) {
    val (title, sub) = when (trial) {
        DashTrial.VIDEO_NUMBERS -> R.string.trial_video_numbers_title to R.string.trial_video_numbers_sub
        DashTrial.PICTURE_SOONER -> R.string.trial_picture_sooner_title to R.string.trial_picture_sooner_sub
        DashTrial.CLOSING_PICTURE -> R.string.trial_closing_picture_title to R.string.trial_closing_picture_sub
        DashTrial.DIRECT_COMMANDS -> R.string.trial_direct_commands_title to R.string.trial_direct_commands_sub
        DashTrial.SECOND_KEYFRAME -> R.string.trial_second_keyframe_title to R.string.trial_second_keyframe_sub
        DashTrial.SIGNAL_STEPS -> R.string.trial_signal_steps_title to R.string.trial_signal_steps_sub
        DashTrial.ROUTE_PLACE -> R.string.trial_route_place_title to R.string.trial_route_place_sub
        DashTrial.AA_HIGH_RES -> R.string.trial_aa_high_res_title to R.string.trial_aa_high_res_sub
        DashTrial.TEST_DASH -> R.string.trial_test_dash_title to R.string.trial_test_dash_sub
    }
    val info = when (trial) {
        DashTrial.PICTURE_SOONER -> R.string.trial_picture_sooner_info
        DashTrial.CLOSING_PICTURE -> R.string.trial_closing_picture_info
        DashTrial.TEST_DASH -> R.string.trial_test_dash_info
        else -> R.string.trial_info
    }
    SettingSwitch(title, sub, info, trial in s.dashTrials.on, trial.key, mode = mode) {
        change(s.copy(dashTrials = s.dashTrials.with(trial, it)))
    }
}

/** What the arrival says when the navigation app gives no time (tags `trial_no_time`, `trial_no_time_<key>`); dimmed in the pod mode, as the switches. */
@Composable
private fun NoTimeChoice(s: REauSettings, change: (REauSettings) -> Unit, mode: ExperimentalMode) {
    val names = NoTimeTrial.entries.map {
        val name = when (it) {
            NoTimeTrial.AS_NOW -> R.string.trial_no_time_now
            NoTimeTrial.KNOWN -> R.string.trial_no_time_known
            NoTimeTrial.DASHES -> R.string.trial_no_time_dashes
            NoTimeTrial.SPACES -> R.string.trial_no_time_spaces
        }
        stringResource(name) to "${Advanced.NO_TIME}_${it.key}"
    }
    val title = stringResource(R.string.trial_no_time_title)
    val dimmed = mode == ExperimentalMode.DASH_ONLY
    val line = stringResource(R.string.trial_no_time_sub)
    SegmentedRow(
        title, names, NoTimeTrial.entries.indexOf(s.noTimeTrial), { change(s.copy(noTimeTrial = NoTimeTrial.entries[it])) },
        sub = if (dimmed) line + "\n" + stringResource(R.string.experimental_only_dash) else line,
        info = Info(title, stringResource(R.string.trial_info)), tag = Advanced.NO_TIME, enabled = !dimmed,
    )
}
