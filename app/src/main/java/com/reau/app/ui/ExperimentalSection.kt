package com.reau.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.reau.app.R
import com.reau.app.settings.REauSettings
import com.reau.app.ui.components.SettingsGroup

/**
 * The rows of the section "Experimental" ([ExperimentalGroup]): every setting whose title says "(experimental)" and that is not yet the app's standard, in red
 * ([ExperimentalMark]). Only a debug build has any (the owner's decision of 03/12/2026); a release has none, so no section. Today: "Retomar sozinho" ([ResumeAfterKill]), "Reação ao painel mudo" ([QuietReaction]), "Vídeo mais forte" ([StrongerVideo]), "Entrada rápida no modo mapa" ([FastNavEntry]) "Aparecer como o emulador do Google" ([DhuIdentity]), "Conter quadros grandes" ([ContainBigFrames]) (the old switch "Tripper Pod em vez do painel" is now the choice of the panel's type, [PanelTypeGroup], above this section).
 */
internal fun experimentalRows(
    s: REauSettings, change: (REauSettings) -> Unit, debugBuild: Boolean = com.reau.app.BuildConfig.DEBUG,
): List<@Composable () -> Unit> =
    if (debugBuild) {
        listOf({ ResumeAfterKill(s, change) }, { QuietReaction(s, change) }, { StrongerVideo(s, change) }, { FastNavEntry(s, change) },
            { DhuIdentity(s, change) }, { ContainBigFrames(s, change) })
    } else emptyList()

/**
 * The section "Experimental", the first of the settings' list (above "Compatibilidade do celular"), tag `group_experimental`: it exists in a debug build only. With no
 * row (a release) nothing is drawn, not even the title.
 */
@Composable
internal fun ExperimentalGroup(s: REauSettings, change: (REauSettings) -> Unit, debugBuild: Boolean = com.reau.app.BuildConfig.DEBUG) {
    val rows = experimentalRows(s, change, debugBuild)
    if (rows.isEmpty()) return
    SettingsGroup(R.drawable.ic_ms_construction, stringResource(R.string.group_experimental), rows, tag = "group_experimental")
}
