package com.reau.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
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
 * Whether the needle of the card turns and points at the bike. Off (the owner's choice of 31/12/2026): the dial is a drawing with its needle standing still, the compass of the phone is not listened to and nothing
 * is said about it. All that turns it is kept, and this alone brings it back.
 */
internal const val PARKED_ARROW_TURNS = false

/**
 * The card "Onde estacionei", drawn from [card] alone: a compass, a line of what is known, and the buttons to mark the place of now ([onUpdate]) and, with a point, to see it on a map ([onMap]). While the recorder
 * keeps the point by itself there is no map: the bike is not parked. The compass points at the bike only with [PARKED_ARROW_TURNS]; close
 * by, the bike is drawn in its place.
 */
@Composable
internal fun ParkedCardView(
    card: ParkedCard, numbers: TripNumbers, today: Long, onUpdate: () -> Unit, onMap: () -> Unit,
    modifier: Modifier = Modifier, heading: () -> Float? = { null },
) {
    val colors = MaterialTheme.colorScheme
    val shape = MaterialTheme.shapes.large
    BoxWithConstraints(
        modifier.fillMaxWidth().clip(shape).background(colors.surfaceContainer).border(1.dp, hairline(0.22f), shape)
            .padding(horizontal = 12.dp, vertical = 8.dp).testTag("parked_card"),
    ) {
        if (TripParkedLook.stacked(maxWidth.value, LocalDensity.current.fontScale)) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ParkedCompass(card, heading)
                    ParkedWords(card, numbers, today, Modifier.weight(1f))
                }
                Row(Modifier.align(Alignment.End), Arrangement.spacedBy(2.dp)) { ParkedButtons(card, onUpdate, onMap) }
            }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ParkedCompass(card, heading)
                ParkedWords(card, numbers, today, Modifier.weight(1f).padding(horizontal = 10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) { ParkedButtons(card, onUpdate, onMap) }
            }
        }
    }
}

@Composable
private fun ParkedCompass(card: ParkedCard, heading: () -> Float?) {
    when (parkedFace(card.near, PARKED_ARROW_TURNS)) {
        ParkedFace.NEAR -> ParkedNearMark(DIAL)
        ParkedFace.TURNING -> ParkedDial({ parkedArrow(card.bearing, heading()) }, DIAL)
        ParkedFace.STILL -> ParkedStillDial(DIAL)
    }
}

@Composable
private fun ParkedWords(card: ParkedCard, numbers: TripNumbers, today: Long, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    val nearby = stringResource(R.string.parked_nearby)
    val line = when (card.says) {
        ParkedSays.LOADING -> ""
        ParkedSays.LOOKING, ParkedSays.SEARCHING -> stringResource(R.string.parked_looking)
        ParkedSays.AUTO -> stringResource(R.string.parked_auto)
        ParkedSays.NOTHING -> stringResource(R.string.parked_none)
        ParkedSays.POINT -> listOfNotNull(
            if (card.near) nearby else card.meters?.let { TripParkedLook.distance(numbers, it) },
            card.point?.let { tripDayAndHour(it.atMs, it.offsetMin, today) },
        ).joinToString(" · ")
    }
    val poor = PARKED_ARROW_TURNS && card.poor
    // With the compass off, how to set it takes the line of the date, the distance kept. Its room is held whether it shows or not, with the words in the middle of it: nothing under the card moves.
    Box(modifier, Alignment.CenterStart) {
        if (PARKED_ARROW_TURNS && card.point != null) {
            Column(Modifier.alpha(0f).clearAndSetSemantics {}, Arrangement.spacedBy(2.dp)) {
                Text(stringResource(R.string.trips_parked), style = MaterialTheme.typography.titleMedium)
                Text(parkedWarning(FAR_METERS, numbers), style = MaterialTheme.typography.bodySmall)
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(stringResource(R.string.trips_parked), style = MaterialTheme.typography.titleMedium, color = colors.onSurface)
            Box {
                ParkedRoom(card.point, numbers, today)
                Text(
                    if (poor) parkedWarning(card.meters, numbers) else line, color = colors.onSurfaceVariant,
                    style = if (poor) MaterialTheme.typography.bodySmall else MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.testTag(if (poor) "parked_compass_poor" else "parked_line"),
                )
            }
        }
    }
}

/**
 * The room of the line under the name: every line it may say, unseen and unread, one over the other, so that the card is as tall as the longest of them and does not move when the line changes. The line of a point
 * is held with a long distance, and with the bike close by,
 * each with the date of [point], or of today with none.
 */
@Composable
private fun ParkedRoom(point: TripParked?, numbers: TripNumbers, today: Long) {
    val date = tripDayAndHour(point?.atMs ?: (today * TripDays.DAY_MS), point?.offsetMin ?: 0, today)
    val lines = listOf(
        stringResource(R.string.parked_looking), stringResource(R.string.parked_auto), stringResource(R.string.parked_none),
        "${TripParkedLook.distance(numbers, FAR_METERS)} · $date", "${stringResource(R.string.parked_nearby)} · $date",
    )
    for (other in lines) Text(other, Modifier.alpha(0f).clearAndSetSemantics {}, style = MaterialTheme.typography.bodyMedium)
}

@Composable
private fun parkedWarning(meters: Int?, numbers: TripNumbers): String =
    listOfNotNull(meters?.let { TripParkedLook.distance(numbers, it) }, stringResource(R.string.parked_compass_poor)).joinToString(" · ")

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

/** A distance as wide as they get, to hold the room of the lines with. */
private const val FAR_METERS = 999_000

/** What is seen of a button; what is touched is 48 dp. */
private val FACE = 40.dp
private const val DIMMED = 0.38f
