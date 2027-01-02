package com.reau.app

import androidx.compose.runtime.Composable
import com.reau.app.settings.PanelType
import com.reau.app.ui.DashFindingLook
import com.reau.app.ui.FindingHelp
import com.reau.app.ui.MainExtras
import com.reau.app.ui.MainLook
import com.reau.app.ui.MainUiState
import com.reau.app.ui.PodLook
import com.reau.app.ui.Warning

/** The main screen's warnings that say what keeps a motorcycle from connecting. */
private val KEEPS_FROM_CONNECTING = setOf(
    MainLook.Warning.SERVER_OFF, MainLook.Warning.WIFI_OFF, MainLook.Warning.POD_PERMISSION, MainLook.Warning.POD_BLUETOOTH_OFF, MainLook.Warning.DASH_TAKEN,
    MainLook.Warning.VPN,
)

/** Those of [state] that "Adicionar moto" shows, in the main screen's order. */
internal fun addTroubles(state: MainUiState): List<MainLook.Warning> {
    val p = state.projection
    val all = PodLook.permissionWarnings(p, state.podInUse, state.podPermissionMissing) + PodLook.bluetoothWarnings(p, state.podInUse, state.podBluetoothOff) +
        MainLook.warnings(p, state.battery, vpn = state.vpnHoldsREau, wifiRadioOff = state.wifiRadioOff, podInUse = state.podInUse)
    return all.filter { it in KEEPS_FROM_CONNECTING }
}

/**
 * What the page of the motorcycle being added says of why it may not connect: the main screen's own cards and, for a Dash not [found] yet, the Wi-Fi screen's help for the location.
 */
@Composable
internal fun BikeAddTroubles(live: Live, type: PanelType, found: Boolean) {
    val state = live.state()
    val openWifi = { com.reau.app.service.WifiPanel.open(live.activity) }
    val extras = MainExtras(
        onOpenWifiPanel = openWifi, onTurnOnBluetooth = live.activity.podBackHost.bluetooth::turnOn, onAllowPodPermission = live.activity.podBackHost.bluetooth::allowNearby,
    )
    for (warning in addTroubles(state)) Warning(warning, state, { live.activity.openAndroidAutoSettings() }, extras)
    if (type != PanelType.DASH || found) return
    val help = DashFindingLook.of(false, live.scanAllowed(), locationOffSeen(live.activity, state.locationOff), live.wifiRadioOff()).help
    if (help == DashFindingLook.Help.ALLOW_LIST || help == DashFindingLook.Help.LOCATION_OFF) FindingHelp(help, live.actions, openWifi)
}
