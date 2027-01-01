package com.reau.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.reau.app.R
import com.reau.app.bikes.BikeShown
import com.reau.app.bikes.BikeWatch
import com.reau.app.bikes.eraseMotorcycle
import com.reau.app.ui.components.NavRow
import com.reau.app.ui.components.SettingsGroup
import com.reau.app.ui.theme.REauSpace

/** What the pencil of [bike] opens, in "Dados da moto" and in "Minhas motos": its nickname, and from there the question before it is deleted. [onClose] ends it; null: nothing is open. */
@Composable
internal fun BikeDialogs(bike: BikeShown?, stopped: Boolean, onClose: () -> Unit) {
    val context = LocalContext.current
    var deleting by rememberSaveable(bike?.number) { mutableStateOf(false) }
    if (bike == null) return
    if (deleting && stopped) {
        BikeDeleteDialog(bike, onCancel = { deleting = false }) {
            onClose()
            eraseMotorcycle(context, bike.number)
        }
    } else {
        BikeRenameDialog(bike, canDelete = stopped, onDelete = { deleting = true }, onCancel = onClose) {
            onClose()
            BikeWatch.rename(context, bike.number, it)
        }
    }
}

/** The button of the nickname's box that deletes the motorcycle, in the red of every button that deletes; with the projection on, what to do first. */
@Composable
internal fun BikeDeleteButton(enabled: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(4.dp)) {
        OutlinedButton(
            onClick, Modifier.fillMaxWidth().heightIn(min = REauSpace.touch).testTag("moto_delete"), enabled = enabled,
            shape = MaterialTheme.shapes.small, border = BorderStroke(1.dp, if (enabled) colors.error else colors.outlineVariant),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = colors.error),
        ) { Text(stringResource(R.string.moto_delete)) }
        if (!enabled) Text(stringResource(R.string.moto_delete_running), Modifier.testTag("moto_delete_running"), style = MaterialTheme.typography.bodySmall)
    }
}

/** There is no way back from it, so what goes and what stays is said first. */
@Composable
internal fun BikeDeleteDialog(bike: BikeShown, onCancel: () -> Unit, onDelete: () -> Unit) = DialogTheme {
    EraseDialog(stringResource(R.string.moto_delete_ask, bikeTitle(bike)), stringResource(R.string.moto_delete_text), onCancel, onDelete)
}

/** In place of the card when the panel in use has no motorcycle yet: the way to the ones that there are, and the [note]. */
@Composable
internal fun BikesDoor(note: String?, onOpen: () -> Unit) {
    SettingsGroup(null, null, listOf({ NavRow(stringResource(R.string.moto_list), onOpen, "moto_door", icon = R.drawable.ic_ms_two_wheeler) }))
    if (note != null) {
        Text(
            note, Modifier.padding(horizontal = 4.dp).testTag("moto_note"), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
