package com.reau.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.reau.app.R
import com.reau.app.bikes.BikeWatch
import com.reau.app.bikes.BikesShown
import com.reau.app.pod.PodFacts
import com.reau.app.settings.PanelType

/** What the shortcut "Dados da moto" is in the Tripper Pod mode: on or dimmed ([on]) and what it says under its name ([sub]); null in the dash mode, which has its own. */
internal data class PodDataTile(val on: Boolean, val sub: String)

/** With a Pod that never said anything the page still opens when there is any motorcycle: it is where one is chosen or deleted ([BikesDoor]). */
internal fun podDataOpens(bikes: BikesShown?): Boolean = bikes != null && bikes.all.isNotEmpty()

/** The pod mode's shortcut "Dados da moto" for what the pod said ([PodLook.dataTile]), or with the motorcycle's own name in its place ([bikeTileName]). */
@Composable
internal fun podDataTile(facts: PodFacts): PodDataTile = when (PodLook.dataTile(facts)) {
    PodLook.DataTile.SILENT -> PodDataTile(podDataOpens(BikeWatch.shown.collectAsStateWithLifecycle().value), stringResource(R.string.pod_data_tile_silent))
    PodLook.DataTile.KEPT -> PodDataTile(true, stringResource(R.string.pod_data_tile_kept))
    PodLook.DataTile.ANSWERED -> PodDataTile(true, stringResource(R.string.pod_data_tile_answered))
    PodLook.DataTile.VERSION -> PodDataTile(true, stringResource(R.string.pod_data_tile_version, facts.version.orEmpty()))
}.let { tile -> bikeTileName(PanelType.POD)?.let { tile.copy(sub = it) } ?: tile }
