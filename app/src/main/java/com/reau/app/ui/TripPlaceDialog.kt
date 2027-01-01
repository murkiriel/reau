package com.reau.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.reau.app.R
import com.reau.app.trips.TripNote
import com.reau.app.trips.TripStop
import com.reau.app.ui.theme.REauSpace

/**
 * The name of one place, and the button that takes it away: [onDone] is given the name typed, or null to take the place away. A short trip that is in the list for this place alone ([keeps]) keeps it, and that is said in
 * place of the button. A tap beside it does not close it, since what was typed would go with it.
 */
@Composable
internal fun TripPlaceDialog(way: TripWayState, label: String, keeps: Boolean, onDone: (String?) -> Unit) {
    DialogTheme {
        val colors = MaterialTheme.colorScheme
        AlertDialog(
            onDismissRequest = way::close,
            modifier = Modifier.countsAsTouch(),
            title = { Text(label, style = MaterialTheme.typography.titleLarge) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(
                        way.typed, { way.typed = TripNote.typed(way.typed, it, TripNote.NAME_MOST) },
                        Modifier.fillMaxWidth().testTag("trip_place_name"), singleLine = true,
                        label = { Text(stringResource(R.string.trip_way_name)) },
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    )
                    if (keeps) {
                        Text(stringResource(R.string.trip_way_only), Modifier.testTag("trip_place_only"), style = MaterialTheme.typography.bodySmall)
                    } else {
                        OutlinedButton(
                            { onDone(null) }, Modifier.fillMaxWidth().heightIn(min = REauSpace.touch).testTag("trip_place_delete"),
                            shape = MaterialTheme.shapes.small, border = BorderStroke(1.dp, colors.error),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = colors.error),
                        ) { Text(stringResource(R.string.action_delete)) }
                    }
                }
            },
            confirmButton = {
                Button({ onDone(way.typed) }, Modifier.heightIn(min = REauSpace.touch).testTag("trip_place_save"), shape = MaterialTheme.shapes.small) {
                    Text(stringResource(R.string.wallpaper_save))
                }
            },
            dismissButton = {
                TextButton(way::close, Modifier.heightIn(min = REauSpace.touch).testTag("trip_place_cancel")) {
                    Text(stringResource(R.string.action_cancel), color = colors.onSurfaceVariant)
                }
            },
            containerColor = colors.surfaceContainer,
            shape = RoundedCornerShape(24.dp),
            properties = DialogProperties(dismissOnClickOutside = false),
        )
    }
}

/** The dialog of the place that the pencil was tapped on, when it is still there: beside the card, so that a turn of the phone, which moves the card to another column, leaves it open. */
@Composable
internal fun TripWayDialog(ui: TripUi, way: TripWayState, onPlace: (TripStop, String?) -> Unit) {
    val key = way.editing ?: return
    val stops = ui.stops
    val listed = stops.onWay + stops.off
    val index = listed.indexOfFirst { it.key == key }
    val stop = listed.getOrNull(index) ?: return
    TripPlaceDialog(way, placeLabel(index + 1), stops.keepsTrip && stop.mark != null) { name ->
        way.close()
        onPlace(stop, name)
    }
}
