package com.reau.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.reau.app.R
import com.reau.app.bikes.BikeShown
import com.reau.app.bikes.NICKNAME_MOST
import com.reau.app.ui.theme.LocalREauNight
import com.reau.app.ui.theme.REauSpace
import com.reau.app.ui.theme.REauTheme

/**
 * The theme for a dialog of these screens, which may be opened from outside a themed page: without it the dialog comes in Material's own colours and letters. Not [AppTheme], whose surface fills the screen and would
 * cover the page behind.
 */
@Composable
internal fun DialogTheme(content: @Composable () -> Unit) = REauTheme(dark = LocalREauNight.current, content = content)

/** Asks the nickname of [bike]; an empty one takes it away. Under it, the button that deletes the motorcycle: what [onDelete] does first is to ask. With the projection on ([canDelete] false) it says to turn that off. */
@Composable
internal fun BikeRenameDialog(bike: BikeShown, canDelete: Boolean, onDelete: () -> Unit, onCancel: () -> Unit, onSave: (String) -> Unit) {
    DialogTheme {
        var typed by rememberSaveable(bike.number) { mutableStateOf(bike.nickname) }
        val colors = MaterialTheme.colorScheme
        AlertDialog(
            onDismissRequest = onCancel,
            modifier = Modifier.countsAsTouch(),
            title = { Text(stringResource(R.string.moto_rename_title), style = MaterialTheme.typography.titleLarge) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(
                        typed, { typed = it.take(NICKNAME_MOST) }, Modifier.fillMaxWidth().testTag("moto_nickname"), singleLine = true,
                        label = { Text(stringResource(R.string.moto_nickname)) },
                    )
                    BikeDeleteButton(canDelete, onDelete)
                }
            },
            confirmButton = {
                Button({ onSave(typed) }, Modifier.heightIn(min = REauSpace.touch).testTag("moto_nickname_save"), shape = MaterialTheme.shapes.small) {
                    Text(stringResource(R.string.wallpaper_save))
                }
            },
            dismissButton = {
                TextButton(onCancel, Modifier.heightIn(min = REauSpace.touch)) { Text(stringResource(R.string.action_cancel), color = colors.onSurfaceVariant) }
            },
            containerColor = colors.surfaceContainer,
            shape = RoundedCornerShape(24.dp),
        )
    }
}
