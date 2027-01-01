package com.reau.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.TextButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.reau.app.R
import com.reau.app.bikes.BikesShown
import com.reau.app.dash.DashSighting
import com.reau.app.dash.DashWifiSuggestions
import com.reau.app.settings.REauSettings
import com.reau.app.ui.components.ActionsRow
import com.reau.app.ui.components.ButtonRow
import com.reau.app.ui.components.CardAction
import com.reau.app.ui.components.FieldRow
import com.reau.app.ui.components.Info
import com.reau.app.ui.components.REauTopBar
import com.reau.app.ui.components.RowAction
import com.reau.app.ui.components.SettingsGroup
import com.reau.app.ui.components.SupportButton
import com.reau.app.ui.components.SwitchRow
import com.reau.app.ui.components.hairline
import com.reau.app.ui.theme.REauSpace

/**
 * The bike's Wi-Fi on a screen of its own ("Dados da moto", with everything the dash says: [BikeDataGroups]), from the
 * main screen's shortcut and from Ajustes: the dash known (and "Esquecer"), the beginning of its name, its password and
 * joining by itself. [onBack] leaves it; the rest goes through [actions], as in the settings. In the Tripper Pod mode ([pod] given, from [PodLook.podSide]) it is the pod's
 * instead: its version and serial and "Esquecer o Pod" ([PodDataGroups]); with [pod] null (the dash mode, always) it is what it always was.
 */
@Composable
internal fun WifiScreen(
    settings: REauSettings, pairing: PairingUi, actions: SettingsActions, scanAllowed: Boolean = true, projectionRunning: Boolean = false,
    wifiRadioOff: Boolean = false, onOpenWifiPanel: () -> Unit = {}, pod: com.reau.app.pod.PodFacts? = null,
    podBack: com.reau.app.pod.PodBackRow = com.reau.app.pod.PodBackRow.HIDDEN, locationOff: Boolean = false, motos: BikeOnData? = null, onBack: () -> Unit,
) {
    AppTheme {
        Column(Modifier.fillMaxSize()) {
            REauTopBar(stringResource(R.string.tile_wifi), onBack, titleTag = "wifi_title")
            Column(
                Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).navigationBarsPadding()
                    .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                val bike = motos?.bikes?.shown
                if (bike != null) {
                    val alone = motos.bikes.all.size == 1
                    BikeCard(bike, motos.bikes.several, motos.note, motos.onRename, motos.onChange, motos.add, alone, motos.toList)
                } else if (motos != null) {
                    BikesDoor(motos.note, motos.onChange)
                }
                val other = motos?.bikes?.let { it.several && it.live != it.current } == true
                // What can be forgotten or paired is of the panel's mode, and is never under the card of a motorcycle with the other panel: it may be so while the mode waits for the projection to stop.
                when (bikeGroups(bike?.type, podMode = pod != null)) {
                    // The Tripper Pod mode ([PodLook.podSide]): what the pod said, in place of the dash's groups.
                    BikeGroups.POD -> if (pod != null) {
                        PodDataGroups(podOf(pod, motos?.bikes), actions.onForgetPod, podBack, actions.onAllowPodBack, forgetPodShown(motos?.bikes))
                    }
                    BikeGroups.POD_KEPT -> bike?.let { PodBikeGroup(it) }
                    BikeGroups.DASH -> {
                        val canForget = forgetDashShown(motos?.bikes)
                        WifiGroup(settings, pairing, actions, scanAllowed, projectionRunning, wifiRadioOff, onOpenWifiPanel, locationOff, canForget)
                        // Everything the dash says goes on this screen.
                        BikeDataGroups(other)
                    }
                    BikeGroups.DASH_KEPT -> BikeDataGroups(other)
                }
            }
        }
    }
}

/**
 * The dash known, or not yet: then (as after a clean install) how REau finds it, while it cannot see the Wi-Fi list
 * ([scanAllowed] false), with the way to allow the location (only for that list), and a field for the name; with the permission but the
 * phone's Location off ([locationOff]), how to switch it on, and the same field ([DashFindingLook]). Without [canForget] the dash known is another motorcycle's: it is neither shown nor forgotten from here.
 */
@Composable
private fun WifiGroup(
    s: REauSettings, pairing: PairingUi, actions: SettingsActions, scanAllowed: Boolean, projectionRunning: Boolean,
    wifiRadioOff: Boolean, onOpenWifiPanel: () -> Unit, locationOff: Boolean, canForget: Boolean,
) {
    val known = pairing.ssid.isNotBlank()
    // Forgetting the dash with the projection on cuts it mid-reconnection: it asks first.
    var confirmForget by rememberSaveable { mutableStateOf(false) }
    // What the rider types stays on screen while they type (the name is known from the first letter on), and goes with the dash: left in the field, it looked still kept.
    var typed by rememberSaveable { mutableStateOf("") }
    val forget = { typed = ""; actions.onForgetDash() }
    // The connection may have gone to another motorcycle with the question open.
    if (confirmForget && canForget) ForgetDashDialog({ confirmForget = false }) { confirmForget = false; forget() }
    // The name hidden until the rider asks to see it.
    var shown by rememberSaveable { mutableStateOf(false) }
    val look = DashFindingLook.of(known, scanAllowed, locationOff, wifiRadioOff)
    SuggestWhenLeft { typed.isNotBlank() }
    EnterNameWhenScreenLeft { typed.trim() }
    val search: (@Composable () -> Unit)? = look.help?.let { { FindingHelp(it, actions, onOpenWifiPanel) } }
    val finding = listOfNotNull<@Composable () -> Unit>(
        if (!look.fieldWhenEmpty && typed.isEmpty()) {
            search
        } else {
            {
                // One row of the group with the field, not two: the search goes at the first letter typed, and a field that changed its place in the list was made anew, without the keyboard.
                if (search != null) {
                    search()
                    HorizontalDivider(thickness = 1.dp, color = hairline(0.14f, 0.6f))
                }
                FieldRow(
                    stringResource(R.string.label_ssid_full), typed, { typed = it; actions.onPairing(pairing.copy(ssid = it.trim())) }, "ssid_full",
                    sub = stringResource(R.string.ssid_full_sub),
                    onDone = { DashSighting.nameEntered(typed.trim()) },
                )
            }
        },
    )
    SettingsGroup(R.drawable.ic_ms_wifi, stringResource(R.string.bike_group_wifi), finding + listOfNotNull(
        // The name known is not shown under the card of another motorcycle either.
        if (known && !canForget) null else ({
            if (known) {
                val show = RowAction(
                    stringResource(if (shown) R.string.action_hide_name else R.string.action_show_name), "show_ssid",
                    if (shown) R.drawable.ic_ms_visibility_off else R.drawable.ic_ms_visibility,
                ) { shown = !shown }
                ActionsRow(
                    stringResource(R.string.pairing_known_title),
                    listOf(
                        show,
                        RowAction(stringResource(R.string.action_forget), "forget_dash") {
                            if (projectionRunning) confirmForget = true else forget()
                        },
                    ),
                    sub = if (shown) pairing.ssid else SsidMask.of(pairing.ssid), tag = "ssid_known",
                    info = Info(stringResource(R.string.pairing_known_title), stringResource(R.string.pairing_known_info)),
                )
            } else {
                ButtonRow(stringResource(R.string.pairing_unknown_title), stringResource(R.string.pairing_unknown_sub), "ssid_known", null)
            }
        }),
        {
            // On by default; the switch makes Android suggest the bike's Wi-Fi to join by itself.
            SwitchRow(
                stringResource(R.string.auto_join_title), s.autoJoinWifi, { actions.onSettings(s.copy(autoJoinWifi = it).sanitized()) }, "auto_join_wifi",
                info = Info(stringResource(R.string.auto_join_title), stringResource(R.string.auto_join_wifi)),
            )
        },
    ), tag = "group_wifi")
}

/**
 * A name typed by hand reaches the join by itself (Android's suggestion) once the rider leaves it, the screen or the app: not at each letter, when it is not whole yet.
 */
@Composable
private fun SuggestWhenLeft(typedSomething: () -> Boolean) {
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
private fun EnterNameWhenScreenLeft(typed: () -> String) {
    DisposableEffect(Unit) { onDispose { DashSighting.nameEntered(typed()) } }
}

/** What stands for the search while the dash is not known ([DashFindingLook]). */
@Composable
private fun FindingHelp(help: DashFindingLook.Help, actions: SettingsActions, onOpenWifiPanel: () -> Unit) {
    when (help) {
        DashFindingLook.Help.RADIO_OFF -> RadioOff(onOpenWifiPanel)
        // REau finds and fills in the Wi-Fi by itself (DashFinder).
        DashFindingLook.Help.SEARCHING -> Searching()
        DashFindingLook.Help.ALLOW_LIST -> FindDashHelp(actions.onAskWifiList)
        DashFindingLook.Help.LOCATION_OFF -> LocationOff()
    }
}

/** Searching by itself: the name fills in on its own once the dash's Wi-Fi is in the list. */
@Composable
private fun Searching() {
    Text(
        stringResource(R.string.dash_searching), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.fillMaxWidth().padding(16.dp).testTag("dash_searching"),
    )
}

/** The phone's Wi-Fi is off, so the dash cannot be found: says so, with the button that opens Android's Wi-Fi panel. */
@Composable
private fun RadioOff(onOpenWifiPanel: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            stringResource(R.string.wifi_off_warning), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.testTag("wifi_radio_off"),
        )
        SupportButton(CardAction(stringResource(R.string.action_wifi_on), "turn_on_wifi", onOpenWifiPanel))
    }
}

/** Why the dash is not found yet and the way to the location, asked only for the Wi-Fi list. */
@Composable
private fun FindDashHelp(onAskWifiList: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            stringResource(R.string.find_dash_help), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.testTag("find_dash_help"),
        )
        SupportButton(CardAction(stringResource(R.string.action_allow_wifi_list), "allow_wifi_list", onAskWifiList))
    }
}

/** The permission is given but the phone's Location is off, so the list comes empty: says so, and where to switch it on. */
@Composable
private fun LocationOff() {
    Text(
        stringResource(R.string.warn_location), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.fillMaxWidth().padding(16.dp).testTag("find_dash_location_off"),
    )
}

/** Asks before forgetting the dash while the projection runs: the projection is switched off first and Android's approval is asked again. */
@Composable
private fun ForgetDashDialog(onCancel: () -> Unit, onForget: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    AlertDialog(
        onDismissRequest = onCancel,
        modifier = Modifier.countsAsTouch(),
        title = { Text(stringResource(R.string.forget_dash_running_title), style = MaterialTheme.typography.titleLarge) },
        text = { Text(stringResource(R.string.forget_dash_running_text)) },
        confirmButton = {
            OutlinedButton(
                onForget, Modifier.heightIn(min = REauSpace.touch).testTag("forget_confirm"), shape = MaterialTheme.shapes.small,
                border = BorderStroke(1.dp, colors.error), colors = ButtonDefaults.outlinedButtonColors(contentColor = colors.error),
            ) { Text(stringResource(R.string.action_forget)) }
        },
        dismissButton = {
            TextButton(onCancel, Modifier.heightIn(min = REauSpace.touch).testTag("forget_cancel")) {
                Text(stringResource(R.string.action_cancel), color = colors.onSurfaceVariant)
            }
        },
        containerColor = colors.surfaceContainer,
        shape = RoundedCornerShape(24.dp),
    )
}
