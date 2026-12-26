package com.reau.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.reau.app.R
import com.reau.app.settings.Advanced
import com.reau.app.settings.REauSettings
import com.reau.app.ui.components.MsIcon
import com.reau.app.ui.components.hairline

/**
 * The rows of the group "Avançado" ([AdvancedGroup]), in the order the owner gave (18/12/2026): the Google head unit identity ([GoogleHeadUnit]), the kind of
 * vehicle announced ([AaVehicleChoice], 25/12/2026), "Trocar o recorte automaticamente" ([AutoCropSwitch], 22/12/2026), "Reconhecer o mapa pela barra do Android Auto" ([BarMapSwitch]), "Vídeo mais forte"
 * ([StrongerVideo]), "Conter quadros grandes" ([ContainBigFrames]), "Aumentar os limites do painel" ([RaisedDashLimits], the Dev build's alone for now), "Retomar sozinho" ([ResumeAfterKill]), "Reação ao painel mudo" ([QuietReaction]) and
 * "Reagir à saída de vídeo parada" ([ReactToStalledOutput]); then the dash's trials ([dashTrialRows]). A release shows only six ([Advanced.RELEASE_SHOWN]); the others are not
 * there, and what they do is off whatever a file stored ([REauSettings.resumeAfterKillInUse] and its two sisters). "Conter quadros grandes" keeps its "(experimental)" mark in red, in a release too
 * ([ExperimentalMark]); the identity's, the vehicle's and the crop's have none. In the pod mode ([pod]) the ones that serve both panels (the identity, the vehicle, "Retomar sozinho")
 * are as they are ("Retomar sozinho" says so in its line) and the dash's own are dimmed ([ExperimentalMode]); the identity's line is never replaced.
 */
internal fun advancedRows(
    s: REauSettings, change: (REauSettings) -> Unit, debugBuild: Boolean = com.reau.app.BuildConfig.DEBUG, pod: Boolean = false,
): List<ModeRow> {
    fun mode(serves: Serves) = if (!pod) ExperimentalMode.PLAIN else if (serves == Serves.DASH) ExperimentalMode.DASH_ONLY else ExperimentalMode.BOTH
    val rows = listOf(
        ModeRow(Advanced.GOOGLE_HEAD_UNIT, Serves.BOTH) { GoogleHeadUnit(s, change) },
        ModeRow(Advanced.VEHICLE, Serves.BOTH) { AaVehicleChoice(s, change) },
        ModeRow(Advanced.AUTO_CROP, Serves.DASH) { AutoCropSwitch(s, change, mode(Serves.DASH)) },
        ModeRow(Advanced.BAR_MAP, Serves.DASH) { BarMapSwitch(s, change, mode(Serves.DASH)) },
        ModeRow(Advanced.STRONGER_VIDEO, Serves.DASH) { StrongerVideo(s, change, mode(Serves.DASH)) },
        ModeRow(Advanced.CONTAIN_BIG_FRAMES, Serves.DASH) { ContainBigFrames(s, change, mode(Serves.DASH)) },
        ModeRow(Advanced.RAISED_LIMITS, Serves.DASH) { RaisedDashLimits(s, change, mode(Serves.DASH)) },
        ModeRow(Advanced.RESUME_AFTER_KILL, Serves.BOTH) { ResumeAfterKill(s, change, mode(Serves.BOTH)) },
        ModeRow(Advanced.QUIET_REACTION, Serves.DASH) { QuietReaction(s, change, mode(Serves.DASH)) },
        ModeRow(Advanced.REACT_STALLED_OUTPUT, Serves.DASH) { ReactToStalledOutput(s, change, mode(Serves.DASH)) },
    ) + dashTrialRows(s, change, mode(Serves.DASH))
    val shown = Advanced.shown(debugBuild)
    return rows.filter { it.tag in shown }
}

/**
 * The group "Avançado", the last before "Depuração": folded until tapped, as "Depuração" is (tag `group_advanced`, its header `advanced_toggle`), in every build. Closed it is only its title and a line;
 * open, the rows of [advancedRows] and, in the pod mode ([pod]), a line that says what the dimmed ones are (`experimental_dim_note`). Whether it is open is kept across the screen's recreation ([rememberSaveable], a rotation or the process's death), and it starts closed the first time.
 */
@Composable
internal fun AdvancedGroup(s: REauSettings, change: (REauSettings) -> Unit, debugBuild: Boolean = com.reau.app.BuildConfig.DEBUG, pod: Boolean = false) {
    var open by rememberSaveable { mutableStateOf(false) }
    val shape = MaterialTheme.shapes.large
    val card = Modifier.fillMaxWidth().clip(shape).background(MaterialTheme.colorScheme.surfaceContainer).border(1.dp, hairline(0.18f), shape)
    Column(card.testTag("group_advanced")) {
        Row(
            Modifier.fillMaxWidth().clickable(role = Role.Button) { open = !open }.padding(16.dp).testTag("advanced_toggle"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            MsIcon(R.drawable.ic_ms_tune, 24.dp, MaterialTheme.colorScheme.onSurfaceVariant)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(stringResource(R.string.group_advanced), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
                Text(stringResource(R.string.advanced_sub), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            MsIcon(
                if (open) R.drawable.ic_ms_expand_less else R.drawable.ic_ms_expand_more, 24.dp, MaterialTheme.colorScheme.onSurfaceVariant,
                description = stringResource(if (open) R.string.cd_collapse else R.string.cd_expand),
            )
        }
        if (open) {
            for (row in advancedRows(s, change, debugBuild, pod)) {
                HorizontalDivider(thickness = 1.dp, color = hairline(0.14f, 0.6f))
                row.content()
            }
            if (pod) {
                Text(
                    stringResource(R.string.experimental_dim_note), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp).testTag("experimental_dim_note"),
                )
            }
        }
    }
}
