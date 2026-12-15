package com.reau.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.reau.app.R
import com.reau.app.pod.PodFacts

/** What the shortcut "Dados da moto" is in the Tripper Pod mode: on or dimmed ([on]) and what it says under its name ([sub]); null in the dash mode, which has its own. */
internal data class PodDataTile(val on: Boolean, val sub: String)

/** The pod mode's shortcut "Dados da moto" for what the pod said ([PodLook.dataTile]). */
@Composable
internal fun podDataTile(facts: PodFacts): PodDataTile = when (PodLook.dataTile(facts)) {
    PodLook.DataTile.SILENT -> PodDataTile(false, stringResource(R.string.pod_data_tile_silent))
    PodLook.DataTile.KEPT -> PodDataTile(true, stringResource(R.string.pod_data_tile_kept))
    PodLook.DataTile.ANSWERED -> PodDataTile(true, stringResource(R.string.pod_data_tile_answered))
    PodLook.DataTile.VERSION -> PodDataTile(true, stringResource(R.string.pod_data_tile_version, facts.version.orEmpty()))
}
