package com.reau.app.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.reau.app.R
import com.reau.app.trips.TripPoint
import com.reau.app.trips.TripSolid
import com.reau.app.trips.TripView
import com.reau.app.ui.components.GhostButton

/**
 * The drawing of a path with the two buttons that choose it, on it: flat ([flat]), or in three dimensions when the trip has its altitudes; when it has not, that one cannot be chosen, and why is written. The
 * moment of the replay, and whether it plays, are the same in both ([player]).
 */
@Composable
internal fun TripStage(ride: TripRide, picture: TripSketch, viewer: TripViewer, player: TripPlayer, flat: @Composable () -> Unit) {
    val solid = ride.land.solid
    val three = viewer.solid && solid != null
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 12.dp, top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            // It has what the two buttons leave, and not the other way round: in large letters they would be squeezed out.
            Box(Modifier.weight(1f)) {
                if (three && !viewer.view.isHome) {
                    GhostButton(R.drawable.ic_ms_restart_alt, stringResource(R.string.trip_view_reset), "trip_view_reset", { viewer.view = TripView() })
                }
            }
            GoldSelector(
                listOf(
                    GoldOption(stringResource(R.string.trip_view_flat), !three, "trip_view_flat", said = stringResource(R.string.trip_view_flat_said)) {
                        viewer.choose(false)
                    },
                    GoldOption(
                        stringResource(R.string.trip_view_solid), three, "trip_view_solid", solid != null, stringResource(R.string.trip_view_solid_said),
                    ) { viewer.choose(true) },
                ),
            )
        }
        if (solid == null) {
            Text(
                stringResource(R.string.trip_view_no_height), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).testTag("trip_view_no_height"),
            )
        }
        if (three) Solid(ride, solid, picture, viewer, player) else flat()
    }
}

@Composable
private fun Solid(ride: TripRide, solid: TripSolid, picture: TripSketch, viewer: TripViewer, player: TripPlayer) {
    val raised = solid.taller.takeIf { it > 1 }?.let { stringResource(R.string.trip_solid_taller, it) }
    val ends = "${stringResource(R.string.trip_start)}, ${picture.end}"
    val said = listOfNotNull(stringResource(R.string.trip_solid_drawing, picture.distance, picture.hours), ends, raised).joinToString(". ")
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val high = (maxWidth * PROPORTION).coerceIn(LOWEST, maxOf(LOWEST, picture.highest))
        TripSolidDrawing(ride, viewer, player, picture.arrived, picture.beside, said, high)
    }
    // It turns with the drawing, against the clock as the drawing does.
    MapFoot(turn = -viewer.view.yaw, raised?.let { words -> { TallerChip(words) } })
    // Numbered, the places are named by the list under the drawing.
    val flags = picture.beside.places.isNotEmpty() && !picture.beside.numbered
    TripLegend(gaps = ride.land.shape.hasGaps, signs = picture.beside.signs.isNotEmpty(), places = flags, flat = solid.hasFlat)
}

@Composable
private fun TallerChip(words: String) {
    val colors = MaterialTheme.colorScheme
    MapChip { Text(words, Modifier.testTag("trip_solid_taller"), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant) }
}

/** How high the drawing in three dimensions is for each dp of its width, and at least. */
private const val PROPORTION = 0.8f
private val LOWEST = 200.dp
