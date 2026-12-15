package com.reau.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.reau.app.R
import com.reau.app.settings.REauSettings
import com.reau.app.ui.components.SettingsGroup

/**
 * The rows of the section "Experimental" ([ExperimentalGroup]): every setting whose title says "(experimental)" and that is not yet the app's standard, in red
 * ([ExperimentalMark]). Only a debug build has any (the owner's decision of 03/12/2026); a release has none, so no section. Today: "Retomar sozinho" ([ResumeAfterKill]), "Reação ao painel mudo" ([QuietReaction]), "Vídeo mais forte" ([StrongerVideo]), "Entrada rápida no modo mapa" ([FastNavEntry]) "Aparecer como o emulador do Google" ([DhuIdentity]), "Conter quadros grandes" ([ContainBigFrames]), "Reagir à saída de vídeo parada" ([ReactToStalledOutput]) (the old switch "Tripper Pod em vez do painel" is now the choice of the panel's type, [PanelTypeGroup], above this section).
 * All of them are in the pod mode too ([pod]), none hidden: the ones that serve both panels ("Retomar sozinho", the Google emulator's identity) as they are, the dash's four dimmed ([ExperimentalMode]).
 */
internal fun experimentalRows(
    s: REauSettings, change: (REauSettings) -> Unit, debugBuild: Boolean = com.reau.app.BuildConfig.DEBUG, pod: Boolean = false,
): List<ModeRow> =
    if (debugBuild) {
        fun mode(serves: Serves) = if (!pod) ExperimentalMode.PLAIN else if (serves == Serves.DASH) ExperimentalMode.DASH_ONLY else ExperimentalMode.BOTH
        listOf(
            ModeRow("resume_after_kill", Serves.BOTH) { ResumeAfterKill(s, change, mode(Serves.BOTH)) },
            ModeRow("quiet_reaction", Serves.DASH) { QuietReaction(s, change, mode(Serves.DASH)) },
            ModeRow("stronger_video", Serves.DASH) { StrongerVideo(s, change, mode(Serves.DASH)) },
            ModeRow("fast_nav_entry", Serves.DASH) { FastNavEntry(s, change, mode(Serves.DASH)) },
            ModeRow("dhu_identity", Serves.BOTH) { DhuIdentity(s, change, mode(Serves.BOTH)) },
            ModeRow("contain_big_frames", Serves.DASH) { ContainBigFrames(s, change, mode(Serves.DASH)) },
            ModeRow("react_stalled_output", Serves.DASH) { ReactToStalledOutput(s, change, mode(Serves.DASH)) },
        )
    } else emptyList()

/**
 * The section "Experimental", the first of the settings' list (above "Compatibilidade do celular"), tag `group_experimental`: it exists in a debug build only. With no
 * row (a release) nothing is drawn, not even the title. In the pod mode ([pod]) the lines that do not serve it are dimmed, and a line under the group says what the dimmed ones are.
 */
@Composable
internal fun ExperimentalGroup(s: REauSettings, change: (REauSettings) -> Unit, debugBuild: Boolean = com.reau.app.BuildConfig.DEBUG, pod: Boolean = false) {
    val rows = experimentalRows(s, change, debugBuild, pod)
    if (rows.isEmpty()) return
    val group = rows.map { it.content }
    if (!pod) {
        SettingsGroup(R.drawable.ic_ms_construction, stringResource(R.string.group_experimental), group, tag = "group_experimental")
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SettingsGroup(R.drawable.ic_ms_construction, stringResource(R.string.group_experimental), group, tag = "group_experimental")
        Text(
            stringResource(R.string.experimental_dim_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 4.dp).testTag("experimental_dim_note"),
        )
    }
}
