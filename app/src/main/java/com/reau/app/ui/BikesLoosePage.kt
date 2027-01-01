package com.reau.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.reau.app.R
import com.reau.app.bikes.BikeShown
import com.reau.app.trips.TripEntry
import com.reau.app.ui.components.REauTopBar
import com.reau.app.ui.theme.REauSpace

/** What "Trajetos sem moto" shows: the [trips] of none, the ones [picked] and the motorcycles that they may be said to be of. */
internal data class BikesLooseUi(
    /** Null until the folder has been read: nothing is said of there being none. */
    val trips: List<TripEntry>?,
    val picked: Set<Long>,
    val bikes: List<BikeShown>,
    val today: Long,
    val numbers: TripNumbers,
)

internal class BikesLooseActions(
    val onBack: () -> Unit = {},
    val onOpen: (Long) -> Unit = {},
    val onPick: (Set<Long>) -> Unit = {},
    /** The picked ones are of this motorcycle. */
    val onAssign: (Int) -> Unit = {},
)

/** The trips of no motorcycle: a tap on one opens it, its box picks it, and under the list the rider says of which the picked ones are. */
@Composable
internal fun BikesLoosePage(ui: BikesLooseUi, actions: BikesLooseActions, snackbar: SnackbarHostState = remember { SnackbarHostState() }) {
    var asking by rememberSaveable { mutableStateOf(false) }
    AppTheme {
        Column(Modifier.fillMaxSize().navigationBarsPadding()) {
            REauTopBar(stringResource(R.string.moto_loose), actions.onBack, titleTag = "moto_loose_title")
            Box(Modifier.fillMaxWidth().weight(1f)) {
                LazyColumn(Modifier.fillMaxSize().testTag("moto_loose_list"), contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)) {
                    if (ui.trips?.isEmpty() == true) {
                        item { Text(stringResource(R.string.moto_loose_none), Modifier.padding(16.dp).testTag("moto_loose_none")) }
                    }
                    items(ui.trips.orEmpty(), key = { it.id }) { trip ->
                        LooseRow(trip, ui, { actions.onOpen(trip.id) }) { actions.onPick(if (it) ui.picked + trip.id else ui.picked - trip.id) }
                    }
                }
                TripSnackbar(snackbar)
            }
            if (!ui.trips.isNullOrEmpty()) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    val all = { actions.onPick(ui.trips.orEmpty().mapTo(HashSet()) { it.id }) }
                    TextButton(all, Modifier.heightIn(min = REauSpace.touch).testTag("moto_loose_all")) {
                        Text(stringResource(R.string.moto_loose_all), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Button(
                        { asking = true }, Modifier.fillMaxWidth().heightIn(min = REauSpace.touch).testTag("moto_loose_assign"),
                        enabled = ui.picked.isNotEmpty(), shape = MaterialTheme.shapes.small,
                    ) { Text(stringResource(R.string.moto_loose_assign, ui.picked.size)) }
                }
            }
        }
        if (asking) {
            WhichBike(ui.bikes, { asking = false }) {
                asking = false
                actions.onAssign(it)
            }
        }
    }
}

@Composable
private fun LooseRow(trip: TripEntry, ui: BikesLooseUi, onOpen: () -> Unit, onPick: (Boolean) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val hours = tripDayAndHour(trip.id, trip.startOffsetMin, ui.today)
    val title = trip.note.name.ifEmpty { hours }
    val far = ui.numbers.distance(trip.totals.meters.toLong())
    val under = if (!trip.readable) stringResource(R.string.trip_newer) else listOfNotNull(hours.takeIf { title != hours }, far).joinToString(" · ")
    val pick = stringResource(R.string.moto_loose_pick, title)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Checkbox(trip.id in ui.picked, onPick, Modifier.testTag("moto_pick_${trip.id}").semantics { contentDescription = pick })
        Column(Modifier.weight(1f).heightIn(min = REauSpace.touch).clickable(role = Role.Button, onClick = onOpen).padding(8.dp).testTag("moto_loose_trip")) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = colors.onSurface)
            Text(under, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
    }
}

@Composable
internal fun WhichBike(bikes: List<BikeShown>, onCancel: () -> Unit, onPicked: (Int) -> Unit) {
    DialogTheme {
        val colors = MaterialTheme.colorScheme
        AlertDialog(
            onDismissRequest = onCancel,
            modifier = Modifier.countsAsTouch(),
            title = { Text(stringResource(R.string.moto_loose_which), style = MaterialTheme.typography.titleLarge) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    for (bike in bikes) {
                        Column(
                            Modifier.fillMaxWidth().heightIn(min = REauSpace.touch).clickable(role = Role.Button) { onPicked(bike.number) }
                                .padding(vertical = 10.dp).testTag("moto_which_${bike.number}"),
                        ) {
                            Text(bikeTitle(bike), style = MaterialTheme.typography.titleMedium, color = colors.onSurface)
                            Text(bikeSub(bike), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onCancel, Modifier.heightIn(min = REauSpace.touch)) { Text(stringResource(R.string.action_cancel), color = colors.onSurfaceVariant) }
            },
            containerColor = colors.surfaceContainer,
            shape = RoundedCornerShape(24.dp),
        )
    }
}
