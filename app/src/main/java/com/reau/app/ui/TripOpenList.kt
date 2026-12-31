package com.reau.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.reau.app.R
import com.reau.app.trips.TripFrame
import com.reau.app.trips.TripOffer
import com.reau.app.trips.TripShape
import com.reau.app.ui.components.MsIcon
import com.reau.app.ui.components.SettingsGroup
import com.reau.app.ui.components.hairline

/** The trips of a file that has several: each with its box, ticked unless it is in [left] ([onMark]), a small drawing, and a tap on it shows it ([onLook]). */
@Composable
internal fun TripOpenList(ui: TripOpenUi, left: Set<TripOffer>, onMark: (TripOffer) -> Unit, onLook: (TripOffer) -> Unit) {
    val offers = ui.opened?.offers.orEmpty()
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(
            pluralStringResource(R.plurals.trip_open_many, offers.size, offers.size), Modifier.testTag("trip_open_count"),
            style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.onSurface,
        )
        Text(stringResource(R.string.trip_open_many_sub), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    for (offer in offers) OfferRow(offer, ui.numbers, offer !in left, { onMark(offer) }) { onLook(offer) }
}

@Composable
private fun OfferRow(offer: TripOffer, numbers: TripNumbers, marked: Boolean, onMark: () -> Unit, onLook: () -> Unit) {
    val trip = offer.entry
    val name = trip.note.name.ifEmpty { stringResource(R.string.trip_open_no_name) }
    val far = numbers.distance(trip.totals.meters.toLong())
    val said = if (trip.untimed) {
        "${stringResource(R.string.trip_untimed)} · $far"
    } else {
        "${tripShortDate(trip.id, trip.startOffsetMin)} · $far · ${tripTime(trip.totals.totalMs.toLong())}"
    }
    SettingsGroup(null, null, listOf {
        Row(
            Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onLook).padding(horizontal = 8.dp, vertical = 10.dp).testTag("trip_open_row"),
            Arrangement.spacedBy(10.dp), Alignment.CenterVertically,
        ) {
            Checkbox(marked, { onMark() }, Modifier.semantics { contentDescription = name }.testTag("trip_open_mark"))
            offer.shape?.let { MiniPath(it) }
            Column(Modifier.weight(1f), Arrangement.spacedBy(3.dp)) {
                Text(name, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                Text(said, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            MsIcon(R.drawable.ic_ms_chevron_right, 24.dp, MaterialTheme.colorScheme.onSurfaceVariant)
        }
    })
}

/** The path alone, as small as a row has room for; a way that was not seen is left out. */
@Composable
private fun MiniPath(shape: TripShape) {
    val gold = MaterialTheme.colorScheme.primary
    val frame = MaterialTheme.shapes.small
    Canvas(Modifier.size(64.dp, 52.dp).background(MaterialTheme.colorScheme.surface, frame).border(1.dp, hairline(0.18f), frame).padding(7.dp)) {
        val fit = TripFrame(shape, size.width, size.height)
        for (line in shape.lines.filter { it.known }) {
            for ((from, to) in line.places.zipWithNext()) {
                drawLine(gold, Offset(fit.x(from), fit.y(from)), Offset(fit.x(to), fit.y(to)), 3.dp.toPx(), StrokeCap.Round)
            }
        }
    }
}
