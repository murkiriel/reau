package com.reau.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.reau.app.R
import com.reau.app.trips.TripDays
import com.reau.app.trips.TripEntry
import com.reau.app.trips.TripWatch
import com.reau.app.trips.homeTrip
import com.reau.app.ui.components.GroupLabel
import com.reau.app.ui.components.MsIcon
import com.reau.app.ui.components.hairline
import com.reau.app.ui.season.rememberToday
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** What was read for the card: the trip chosen, or that there is none after all. */
private class HomeRead(val trip: TripEntry?)

/** Over the shortcuts: the one trip that the rider put on this screen, when there is one, and their name. */
@Composable
internal fun ShortcutsHead(state: MainUiState, extras: MainExtras) {
    TripHomeCard(state, extras.onOpenHomeTrip)
    GroupLabel(null, stringResource(R.string.shortcuts_label))
}

/** The card of the main screen, in the units of the panel in use; there is none where the trips' shortcut is not drawn. */
@Composable
private fun TripHomeCard(state: MainUiState, onOpen: (Long) -> Unit) {
    if (state.tripsOn == null) return
    HomeCard(rememberTripNumbers(state.podDistanceUnit, PodLook.podSide(state.projection, state.podInUse)), onOpen)
}

/**
 * The trip that the rider put on the main screen: its name, and under it its day, how far and how long; a tap opens its page. It is read off the main thread. While it is, a card as high as it will be holds its
 * place, so that nothing under it moves when it arrives: only whether there is one to wait for is asked beforehand.
 */
@Composable
private fun HomeCard(numbers: TripNumbers, onOpen: (Long) -> Unit) {
    val context = LocalContext.current
    val status by TripWatch.status.collectAsStateWithLifecycle()
    val store = remember { TripWatch.store(context) }
    val waiting = remember(status.changes) { store.choices.hasHome }
    val read by produceState<HomeRead?>(null, status.changes) { value = withContext(Dispatchers.IO) { HomeRead(store.homeTrip()) } }
    val there = read
    val trip = there?.trip
    if (if (there == null) !waiting else trip == null) return
    val today = rememberToday().toEpochDay()
    // Each of the three is one line, whatever it says: the card is as high with nothing in it yet.
    val name = trip?.note?.name.orEmpty()
    val day = trip?.let { tripDay(TripDays.dayOf(it.id, it.startOffsetMin), today) }.orEmpty()
    val numbered = trip?.let { "${numbers.distance(it.totals.meters.toLong())} · ${tripTime(it.totals.totalMs.toLong())}" }.orEmpty()
    val colors = MaterialTheme.colorScheme
    val shape = MaterialTheme.shapes.medium
    Row(
        Modifier.fillMaxWidth().heightIn(min = 64.dp).clip(shape).background(colors.surfaceContainer).border(1.dp, hairline(0.22f), shape)
            .clickable(enabled = trip != null, role = Role.Button) { trip?.let { onOpen(it.id) } }.padding(12.dp).testTag("home_trip"),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        MsIcon(R.drawable.ic_ms_map, 28.dp, colors.onSurfaceVariant)
        Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
            Text(name, style = MaterialTheme.typography.titleMedium, color = colors.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            for (line in listOf(day, numbered)) {
                Text(line, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
