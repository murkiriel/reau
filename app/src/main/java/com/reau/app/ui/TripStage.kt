package com.reau.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.reau.app.R
import com.reau.app.trips.TripPoint
import com.reau.app.trips.TripSolid
import com.reau.app.trips.TripView
import com.reau.app.ui.components.Segment
import com.reau.app.ui.theme.REauSpace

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
                    TextButton({ viewer.view = TripView() }, Modifier.heightIn(min = REauSpace.touch).testTag("trip_view_reset")) {
                        Text(stringResource(R.string.trip_view_reset))
                    }
                }
            }
            ViewButton(R.string.trip_view_flat, R.string.trip_view_flat_said, !three, "trip_view_flat") { viewer.choose(false) }
            Spacer(Modifier.width(6.dp))
            ViewButton(R.string.trip_view_solid, R.string.trip_view_solid_said, three, "trip_view_solid", enabled = solid != null) { viewer.choose(true) }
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
private fun ViewButton(label: Int, said: Int, chosen: Boolean, tag: String, enabled: Boolean = true, onClick: () -> Unit) {
    val description = stringResource(said)
    val wide = Modifier.width(64.dp).semantics { contentDescription = description }
    Segment(stringResource(label), chosen, tag, wide, enabled, onClick)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Solid(ride: TripRide, solid: TripSolid, picture: TripSketch, viewer: TripViewer, player: TripPlayer) {
    val raised = solid.taller.takeIf { it > 1 }?.let { stringResource(R.string.trip_solid_taller, it) }
    val said = listOfNotNull(stringResource(R.string.trip_solid_drawing, picture.distance, picture.hours), raised).joinToString(". ")
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        TripSolidDrawing(ride, viewer, player, picture.signs, said, (maxWidth * PROPORTION).coerceIn(LOWEST, maxOf(LOWEST, picture.highest)))
    }
    Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 14.dp), Arrangement.spacedBy(10.dp)) {
        FlowRow(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Arrangement.spacedBy(6.dp)) {
            val small = MaterialTheme.typography.bodySmall
            val color = MaterialTheme.colorScheme.onSurfaceVariant
            Text(raised.orEmpty(), Modifier.testTag("trip_solid_taller"), style = small, color = color)
            val north = stringResource(R.string.trip_north)
            Row(Modifier.clearAndSetSemantics { contentDescription = north }, Arrangement.spacedBy(4.dp)) {
                // It turns with the drawing, against the clock as the drawing does.
                Text("↑", Modifier.rotate(-viewer.view.yaw), style = small, color = color)
                Text(north, style = small, color = color)
            }
        }
        TripLegend(picture.end, gaps = ride.land.shape.hasGaps, signs = picture.signs.isNotEmpty(), flat = solid.hasFlat)
    }
}

/** How high the drawing in three dimensions is for each dp of its width, and at least. */
private const val PROPORTION = 0.8f
private val LOWEST = 200.dp
