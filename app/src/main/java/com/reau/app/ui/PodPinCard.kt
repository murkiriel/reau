package com.reau.app.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import com.reau.app.R
import com.reau.app.pod.PodProtocol
import com.reau.app.pod.PodSession
import com.reau.app.ui.components.CardAction
import com.reau.app.ui.components.StatusKind
import com.reau.app.ui.components.WarningCard

/** What the rider typed for the pod's PIN, kept to digits and to the PIN's length. */
internal fun podPinOf(typed: String): String = typed.filter { it in '0'..'9' }.take(PodProtocol.PIN_MAX)

/** Whether the pod's last PIN was refused: the session asks again with fewer tries than it began with. */
internal fun podPinWasRefused(triesLeft: Int?): Boolean = triesLeft != null && triesLeft < PodSession.MAX_PIN_TRIES

/**
 * The card for the pod's PIN (the precedent is the dash's Wi-Fi name that is asked for, `NAME_NEEDED`): the pod shows a PIN on its screen and waits; the rider types it here
 * and [onSend] hands it to the session, which writes it to the pod. A PIN the pod refused says so above the field.
 */
@Composable
internal fun PodPinWarning(triesLeft: Int?, onSend: (String) -> Boolean) {
    var typed by remember { mutableStateOf("") }
    val refused = podPinWasRefused(triesLeft)
    WarningCard(
        StatusKind.ERROR, R.drawable.ic_ms_error, stringResource(R.string.warn_pod_pin_title), stringResource(R.string.pod_pin_warning),
        CardAction(stringResource(R.string.pod_pin_send), "pod_pin_send") { if (onSend(typed)) typed = "" },
        null, tag = "pod_pin_warning",
        more = if (refused) listOf(stringResource(R.string.pod_pin_wrong) to "pod_pin_wrong") else emptyList(),
        extra = {
            OutlinedTextField(
                typed, { typed = podPinOf(it) }, Modifier.fillMaxWidth().testTag("pod_pin_field"), singleLine = true,
                label = { Text(stringResource(R.string.pod_pin_field)) }, textStyle = MaterialTheme.typography.titleMedium,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
            )
        },
    )
}
