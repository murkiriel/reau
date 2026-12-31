package com.reau.app.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.reau.app.R
import com.reau.app.trips.TripEncoder
import com.reau.app.ui.components.KpiIcon
import com.reau.app.ui.components.SettingsGroup

/** The picture as it will go, or a still of the video; while it is being made its place is kept, or the page would jump. */
@Composable
internal fun TripPreview(ui: TripShareUi, highest: Dp) {
    if (ui.nothing) {
        SettingsGroup(null, null, listOf { Said(R.string.trip_hide_nothing, "trip_hide_nothing") })
        return
    }
    val video = ui.kind == TripFile.VIDEO
    Box(Modifier.fillMaxWidth(), Alignment.Center) {
        val shape = if (video) TripEncoder.WIDE.toFloat() / TripEncoder.HIGH else TripCard.WIDE / TripCard.HIGH
        val corners = MaterialTheme.shapes.medium
        val sized = Modifier.heightIn(max = highest).aspectRatio(shape).clip(corners)
        // A light picture on a light page would have no end. The frame is the page's: the file has none.
        val place = if (ui.look.light) sized.border(1.dp, MaterialTheme.colorScheme.outlineVariant, corners) else sized
        val picture = ui.picture
        if (picture == null) {
            Box(place.background(MaterialTheme.colorScheme.surfaceContainer))
        } else {
            val image = remember(picture) { picture.image.asImageBitmap() }
            val said = stringResource(if (video) R.string.trip_video_said else R.string.trip_picture_said, picture.said)
            Image(image, said, place.testTag(if (video) "trip_video_preview" else "trip_picture_preview"))
        }
    }
}

/** What there is to say of the GPX file, which has no picture of itself: of one trip its name, its file, how far and how long; of several what they come to. */
@Composable
internal fun TripFileShown(ui: TripShareUi) {
    SettingsGroup(null, null, buildList<@Composable () -> Unit> {
        if (ui.nothing) add { Said(R.string.trip_hide_nothing, "trip_hide_nothing") }
        add {
            Column(Modifier.fillMaxWidth().padding(16.dp), Arrangement.spacedBy(14.dp)) {
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                    KpiIcon(R.drawable.ic_ms_map, filled = false)
                    Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}, Arrangement.spacedBy(3.dp)) {
                        val ink = MaterialTheme.colorScheme.onSurface
                        val soft = MaterialTheme.colorScheme.onSurfaceVariant
                        ui.several?.let {
                            Text(tripsSum(it, ui.numbers), Modifier.testTag("trips_share_sum"), style = MaterialTheme.typography.titleSmall, color = ink)
                        }
                        ui.file?.let { card ->
                            if (card.called.isNotEmpty()) Text(card.called, style = MaterialTheme.typography.titleSmall, color = ink)
                            Text(card.fileName, Modifier.testTag("trip_gpx_name"), style = MaterialTheme.typography.titleSmall, color = ink)
                            Text("${card.distance} · ${card.time}", style = MaterialTheme.typography.bodySmall, color = soft)
                        }
                    }
                }
                Text(stringResource(R.string.trip_gpx_sub), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (ui.left > 0) add { Said(pluralStringResource(R.plurals.trips_left_out, ui.left, ui.left), "trips_left_out") }
    })
}
