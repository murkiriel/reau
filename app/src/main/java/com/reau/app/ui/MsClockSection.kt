package com.reau.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.reau.app.R
import com.reau.app.settings.REauSettings
import com.reau.app.ui.components.FineStepper
import com.reau.app.ui.components.GroupLabel
import com.reau.app.ui.components.Info
import com.reau.app.ui.components.SwitchRow
import com.reau.app.ui.components.hairline
import com.reau.app.video.MsClockOverlay

/**
 * The delay measurement ([com.reau.app.video.MsClock]) on the "Tela do Android Auto", with the two other texts over the dash's video and built like them: its switch
 * and, with it on, the place and the size. A debug build's only.
 */
@Composable
internal fun MsClockSection(s: REauSettings, change: (REauSettings) -> Unit, debugBuild: Boolean = com.reau.app.BuildConfig.DEBUG) {
    if (!debugBuild) return
    val shape = MaterialTheme.shapes.medium
    Column(verticalArrangement = Arrangement.spacedBy(LABEL_GAP)) {
        GroupLabel(null, stringResource(R.string.ms_clock_title))
        Column(Modifier.fillMaxWidth().clip(shape).background(MaterialTheme.colorScheme.surfaceContainer)) {
            SwitchRow(
                stringResource(R.string.ms_clock_title), s.msClock, { change(s.copy(msClock = it)) }, "ms_clock",
                info = Info(stringResource(R.string.ms_clock_title), stringResource(R.string.ms_clock)),
            )
            if (s.msClock) {
                HorizontalDivider(thickness = 1.dp, color = hairline(0.14f, 0.6f))
                MsClockSteps(s, change)
            }
        }
    }
}

/** The place and the size, with the words of the stats text's steps (they are the same). */
@Composable
private fun MsClockSteps(s: REauSettings, change: (REauSettings) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(CARD_PADDING).testTag("ms_clock_steps"), verticalArrangement = Arrangement.spacedBy(CARD_GAP)) {
        FineStepper(
            stringResource(R.string.stats_x_title), stringResource(R.string.stats_x_hint), s.msClockX, MsClockOverlay.X,
            { change(s.copy(msClockX = it)) }, "ms_clock_x", format = { "$it px" },
        )
        HorizontalDivider(thickness = 1.dp, color = hairline(0.14f, 0.6f))
        FineStepper(
            stringResource(R.string.stats_y_title), stringResource(R.string.stats_y_hint), s.msClockY, MsClockOverlay.Y,
            { change(s.copy(msClockY = it)) }, "ms_clock_y", format = { "$it px" },
        )
        HorizontalDivider(thickness = 1.dp, color = hairline(0.14f, 0.6f))
        FineStepper(
            stringResource(R.string.stats_size_title), stringResource(R.string.stats_size_hint), s.msClockSize, MsClockOverlay.SIZE,
            { change(s.copy(msClockSize = it)) }, "ms_clock_size", format = { "$it px" },
        )
    }
}
