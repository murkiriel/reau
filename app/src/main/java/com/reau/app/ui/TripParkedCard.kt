package com.reau.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import com.reau.app.R
import com.reau.app.trips.TripDays
import com.reau.app.trips.TripParked
import com.reau.app.ui.components.MsIcon
import com.reau.app.ui.components.hairline

/**
 * The card "Onde estacionei", drawn from [card] alone: a drawing ([parkedFace]: a compass that points at the bike when that can be trusted, the bike itself close by), a line of what is known, and the buttons to mark
 * the place of now ([onUpdate]) and, with a point, to see it on a map ([onMap]). While the recorder keeps the point by itself there is no map: the bike is not parked. The card is as tall with one line under the
 * name as with two, so that nothing under it moves, and the words are in the middle of it.
 */
@Composable
internal fun ParkedCardView(
    card: ParkedCard, numbers: TripNumbers, today: Long, onUpdate: () -> Unit, onMap: () -> Unit,
    modifier: Modifier = Modifier, heading: () -> Float? = { null }, moto: String? = null,
) {
    val colors = MaterialTheme.colorScheme
    val shape = MaterialTheme.shapes.large
    BoxWithConstraints(
        modifier.fillMaxWidth().clip(shape).background(colors.surfaceContainer).border(1.dp, hairline(0.22f), shape)
            .padding(horizontal = 12.dp).testTag("parked_card"),
    ) {
        if (TripParkedLook.stacked(maxWidth.value, LocalDensity.current.fontScale)) {
            Column(Modifier.padding(vertical = 8.dp), Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ParkedCompass(card, heading)
                    ParkedWords(card, numbers, today, moto, Modifier.weight(1f))
                }
                Row(Modifier.align(Alignment.End)) { ParkedButtons(card, onUpdate, onMap) }
            }
        } else {
            Row(Modifier.heightIn(min = HEIGHT).padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                ParkedCompass(card, heading)
                ParkedWords(card, numbers, today, moto, Modifier.weight(1f).padding(horizontal = 8.dp))
                Row { ParkedButtons(card, onUpdate, onMap) }
            }
        }
    }
}

@Composable
private fun ParkedCompass(card: ParkedCard, heading: () -> Float?) {
    val face = parkedFace(card)
    // The needle found by a search grows from the middle; one there from the first moment, or back from another drawing, is simply there.
    var sought by remember { mutableStateOf(false) }
    if (face != ParkedFace.TURNING) SideEffect { sought = face == ParkedFace.SEEKING }
    when (face) {
        ParkedFace.SEEKING -> ParkedSeekingDial(DIAL)
        ParkedFace.NEAR -> ParkedNearMark(DIAL)
        ParkedFace.TURNING -> ParkedDial({ parkedArrow(card.bearing, heading()) }, DIAL, grows = sought)
        ParkedFace.UNSURE -> ParkedUnsureDial(DIAL)
        ParkedFace.STILL -> ParkedStillDial(DIAL)
    }
}

@Composable
private fun ParkedWords(card: ParkedCard, numbers: TripNumbers, today: Long, moto: String?, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    val nearby = stringResource(R.string.parked_nearby)
    val line = when (card.says) {
        ParkedSays.LOADING -> ""
        ParkedSays.LOOKING, ParkedSays.SEARCHING -> stringResource(R.string.parked_looking)
        ParkedSays.AUTO -> stringResource(R.string.parked_auto)
        ParkedSays.NOTHING -> stringResource(R.string.parked_none)
        ParkedSays.POINT, ParkedSays.FINDING -> listOfNotNull(
            if (card.near) nearby else card.meters?.let { TripParkedLook.distance(numbers, it) },
            card.point?.let { tripDayAndHour(it.atMs, it.offsetMin, today) },
        ).joinToString(" · ")
    }
    // With the compass off, how to set it takes the line of the date, the distance kept. The words that show are in the middle of the room held for the longest.
    Box(modifier, Alignment.CenterStart) {
        ParkedRoom(card.point, numbers, today, moto)
        Column {
            Text(stringResource(R.string.trips_parked), style = MaterialTheme.typography.titleMedium, color = colors.onSurface)
            if (moto != null) ParkedMoto(moto, colors.onSurfaceVariant)
            Text(
                if (card.poor) parkedWarning(card.meters, numbers) else line, color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.testTag(if (card.poor) "parked_compass_poor" else "parked_line"),
            )
        }
    }
}

/**
 * The room of the words: the name over every line it may have under it, one on the other, unseen and unread, so that the card is as tall as the longest and does not move when the line changes. The line of a point
 * is held with a long distance, and with the bike close by, each with the date of [point], or of today with none; and how to set the compass, with a long distance.
 */
@Composable
private fun ParkedRoom(point: TripParked?, numbers: TripNumbers, today: Long, moto: String?) {
    val date = tripDayAndHour(point?.atMs ?: (today * TripDays.DAY_MS), point?.offsetMin ?: 0, today)
    val lines = listOf(
        stringResource(R.string.parked_looking), stringResource(R.string.parked_auto), stringResource(R.string.parked_none),
        "${TripParkedLook.distance(numbers, FAR_METERS)} · $date", "${stringResource(R.string.parked_nearby)} · $date", parkedWarning(FAR_METERS, numbers),
    )
    Column(Modifier.alpha(0f).clearAndSetSemantics {}) {
        Text(stringResource(R.string.trips_parked), style = MaterialTheme.typography.titleMedium)
        if (moto != null) ParkedMoto(moto, Color.Unspecified)
        Box { for (other in lines) Text(other, style = MaterialTheme.typography.bodyMedium) }
    }
}

@Composable
private fun parkedWarning(meters: Int?, numbers: TripNumbers): String =
    listOfNotNull(meters?.let { TripParkedLook.distance(numbers, it) }, stringResource(R.string.parked_compass_poor)).joinToString(" · ")

/** Of which motorcycle the place is, with two or more. */
@Composable
private fun ParkedMoto(moto: String, ink: Color) =
    Text(stringResource(R.string.moto_parked_of, moto), style = MaterialTheme.typography.bodySmall, color = ink, modifier = Modifier.testTag("parked_moto"))

@Composable
private fun ParkedButtons(card: ParkedCard, onUpdate: () -> Unit, onMap: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val shape = MaterialTheme.shapes.small
    val free = card.says != ParkedSays.LOADING && card.says != ParkedSays.LOOKING
    IconButton(onUpdate, Modifier.size(48.dp).testTag("parked_update"), enabled = free) {
        Box(Modifier.size(FACE).alpha(if (free) 1f else DIMMED).border(1.dp, colors.secondary, shape), Alignment.Center) {
            MsIcon(R.drawable.ic_ms_sync, 22.dp, colors.onSurface, description = stringResource(R.string.parked_update))
        }
    }
    if (card.point != null && card.says != ParkedSays.AUTO && card.says != ParkedSays.SEARCHING) {
        IconButton(onMap, Modifier.size(48.dp).testTag("parked_map")) {
            // Ouro is a fill here, and what is on it is dark in both themes.
            Box(Modifier.size(FACE).background(colors.primary, shape), Alignment.Center) {
                MsIcon(R.drawable.ic_ms_map, 22.dp, colors.onPrimary, description = stringResource(R.string.parked_map))
            }
        }
    }
}

private val DIAL = 41.dp

/** The least height of the card, which the name and one line under it have at the usual size of letters; with two lines, on a narrow screen, it grows by a little. */
private val HEIGHT = 64.dp

/** A distance as wide as they get, to hold the room of the lines with. */
private const val FAR_METERS = 999_000

/** What is seen of a button; what is touched is 48 dp. */
private val FACE = 40.dp
private const val DIMMED = 0.38f
