package com.reau.app.ui

import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.reau.app.R
import com.reau.app.dash.DashSighting
import com.reau.app.dash.DashWifiSuggestions
import com.reau.app.ui.components.FieldRow
import com.reau.app.ui.theme.REauSpace

// The dash's Wi-Fi name typed by hand: the field of the Wi-Fi screen, what is told of it, and the dialog of "Adicionar moto".

/** The field for the dash's full Wi-Fi name, typed by hand: on this screen and in "Adicionar moto" ([DashNameDialog]). */
@Composable
internal fun DashNameField(typed: String, onType: (String) -> Unit, onDone: () -> Unit) {
    FieldRow(stringResource(R.string.label_ssid_full), typed, onType, "ssid_full", sub = stringResource(R.string.ssid_full_sub), onDone = onDone)
}

/**
 * [DashNameField] over another page: nothing is written until it is saved (also by the keyboard's done), and then it is told as a name typed on this screen is once left. Cancelled, nothing of it is kept.
 */
@Composable
internal fun DashNameDialog(onSave: (String) -> Unit, onCancel: () -> Unit) {
    var typed by rememberSaveable { mutableStateOf("") }
    var given by remember { mutableStateOf("") }
    SuggestWhenLeft { given.isNotEmpty() }
    EnterNameWhenScreenLeft { given }
    val save = {
        given = typed.trim()
        if (given.isNotEmpty()) onSave(given)
    }
    val colors = MaterialTheme.colorScheme
    AlertDialog(
        onDismissRequest = onCancel,
        modifier = Modifier.countsAsTouch(),
        text = { DashNameField(typed, { typed = it }, onDone = save) },
        confirmButton = {
            TextButton(save, Modifier.heightIn(min = REauSpace.touch).testTag("dash_name_save"), enabled = typed.isNotBlank()) {
                Text(stringResource(android.R.string.ok), color = if (typed.isBlank()) colors.onSurfaceVariant else colors.onSurface)
            }
        },
        dismissButton = {
            TextButton(onCancel, Modifier.heightIn(min = REauSpace.touch).testTag("dash_name_cancel")) {
                Text(stringResource(R.string.action_cancel), color = colors.onSurfaceVariant)
            }
        },
        containerColor = colors.surfaceContainer,
        shape = RoundedCornerShape(24.dp),
    )
}

/**
 * A name typed by hand reaches the join by itself (Android's suggestion) once the rider leaves it, the screen or the app: not at each letter, when it is not whole yet.
 */
@Composable
internal fun SuggestWhenLeft(typedSomething: () -> Boolean) {
    val context = LocalContext.current.applicationContext
    val suggest = { if (typedSomething()) DashWifiSuggestions.syncSoon(context) }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { suggest() }
    DisposableEffect(Unit) { onDispose { suggest() } }
}

/**
 * A name typed by hand is also told as done when its screen is left, for the projection to try it at once. Not when only the app is left: the rider may be away
 * to copy the name, with half of it typed, and Android's window would open over what they went to see.
 */
@Composable
internal fun EnterNameWhenScreenLeft(typed: () -> String) {
    DisposableEffect(Unit) { onDispose { DashSighting.nameEntered(typed()) } }
}
