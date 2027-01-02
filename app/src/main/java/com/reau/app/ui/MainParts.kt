package com.reau.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.reau.app.R
import com.reau.app.settings.PanelType
import com.reau.app.ui.MainLook.Warning
import com.reau.app.ui.components.CardAction
import com.reau.app.ui.components.StatusKind
import com.reau.app.ui.components.WarningCard

// The main screen's warnings and shortcuts, apart from its frame in MainScreen.kt.

/** One warning above the bridge, with its way out. */
@Composable
internal fun Warning(warning: Warning, state: MainUiState, onOpenAndroidAutoSettings: () -> Unit, extras: MainExtras) {
    val warn = StatusKind.CONNECTING
    // The pod side ([PodLook.podSide], from the state the screen already has): the warnings that speak of the dash have the pod's words there ([PodCardsLook]); the dash mode's are what they were.
    val pod = PodLook.podSide(state.projection, state.podInUse)
    when (warning) {
        Warning.SERVER_OFF -> ServerWarning(state.androidAutoInstalled, state.aaUpdatedServerOff, onOpenAndroidAutoSettings)
        Warning.REPAIR -> RepairWarning(state.androidAutoInstalled, onOpenAndroidAutoSettings)
        Warning.UNRESPONSIVE -> UnresponsiveWarning(PodLook.podSide(state.projection, state.podInUse), state.androidAutoInstalled, onOpenAndroidAutoSettings)
        Warning.CLOSING_PREVIOUS -> WarningCard(
            warn, R.drawable.ic_ms_error, stringResource(R.string.warn_closing_previous_title),
            stringResource(R.string.aa_closing_previous_warning), null, null, tag = "aa_closing_previous_warning",
        )
        Warning.NOT_CALLING -> WarningCard(
            StatusKind.ERROR, R.drawable.ic_ms_error, stringResource(R.string.warn_not_calling_title),
            stringResource(R.string.aa_not_calling_warning),
            null, CardAction(aaButtonLabel(state.androidAutoInstalled), "open_aa_settings", onOpenAndroidAutoSettings),
            tag = "aa_not_calling_warning",
        )
        Warning.NO_VIDEO -> WarningCard(
            StatusKind.ERROR, R.drawable.ic_ms_error, stringResource(R.string.warn_no_video_title),
            stringResource(R.string.aa_no_video_warning), null, null, tag = "aa_no_video_warning",
        )
        Warning.POD_NO_VIDEO -> PodNoVideoWarning()
        Warning.BATTERY_EXEMPTION -> WarningCard(
            warn, R.drawable.ic_ms_battery_alert, stringResource(R.string.warn_battery_exemption_title), stringResource(R.string.battery_not_exempt),
            null, CardAction(stringResource(R.string.action_battery_exemption), "ask_battery_exemption", extras.onAskBatteryExemption),
            tag = "battery_exemption",
        )
        Warning.BATTERY_SAVER -> BatterySaverWarning(pod, extras.onOpenBatterySaver)
        Warning.WIFI_OFF -> WarningCard(
            StatusKind.ERROR, R.drawable.ic_ms_wifi_off, stringResource(R.string.warn_wifi_off_title), stringResource(R.string.wifi_off_warning),
            null, CardAction(stringResource(R.string.action_wifi_on), "turn_on_wifi", extras.onOpenWifiPanel),
            tag = "wifi_off_warning",
        )
        Warning.DASH_TAKEN -> WarningCard(
            StatusKind.ERROR, R.drawable.ic_ms_error, stringResource(R.string.warn_taken_title), stringResource(R.string.dash_taken_warning),
            null, null, tag = "dash_taken_warning",
        )
        Warning.VPN -> WarningCard(
            warn, R.drawable.ic_ms_error, stringResource(R.string.warn_vpn_title), stringResource(R.string.warn_vpn), null, null, tag = "vpn_warning",
        )
        Warning.LOCATION_OFF -> LocationWarning(pod)
        Warning.ALERTS_MUTED, Warning.ALERTS_BLOCKED -> AlertWarning(warning, state.alertRoute, pod, extras.onOpenAlertSettings)
        Warning.HEADSET_PERMISSION -> HeadsetPermissionWarning(extras)
        Warning.SYSTEM_CLOSED -> SystemClosedWarning(state.systemClosedAtMs, pod, extras)
        Warning.KEEP_ALIVE_ADVICE -> KeepAliveAdviceWarning(extras)
        Warning.WALLPAPER -> state.wallpaperProblem?.let { WallpaperWarning(it, extras) }
        Warning.POD_PIN -> PodPinWarning(state.podPinTriesLeft, extras.onPodPin)
        Warning.POD_PERMISSION -> PodPermissionWarning(extras.onAllowPodPermission)
        Warning.POD_BLUETOOTH_OFF -> WarningCard(
            StatusKind.ERROR, R.drawable.ic_ms_error, stringResource(R.string.warn_pod_bluetooth_title), stringResource(R.string.pod_bluetooth_warning),
            null, CardAction(stringResource(R.string.action_bluetooth_on), "turn_on_bluetooth", extras.onTurnOnBluetooth), tag = "pod_bluetooth_warning",
        )
        Warning.NAME_NEEDED -> WarningCard(
            StatusKind.ERROR, R.drawable.ic_ms_error, stringResource(R.string.warn_name_title), stringResource(R.string.dash_name_warning),
            null, CardAction(stringResource(R.string.action_open_bike_data_short), "name_open_settings", extras.onOpenWifi),
            tag = "dash_name_warning",
        )
    }
}

/** The card for the wallpaper's picture that was not taken or not drawn, in words, with "Entendi". */
@Composable
private fun WallpaperWarning(problem: com.reau.app.card.WallpaperProblem, extras: MainExtras) {
    WarningCard(
        StatusKind.CONNECTING, R.drawable.ic_ms_image, stringResource(R.string.warn_wallpaper_title), stringResource(WallpaperProblemText.of(problem)),
        null, CardAction(stringResource(R.string.action_understood), "dismiss_wallpaper", extras.onDismissWallpaper), tag = "wallpaper_warning",
    )
}

/** The card for the alert channel muted or blocked in Android, with the way out: Android's window for the permission, or the page of the app or of the channel. */
@Composable
private fun AlertWarning(warning: Warning, route: AlertRoute.Route, pod: Boolean, onOpenAlertSettings: () -> Unit) {
    val muted = warning == Warning.ALERTS_MUTED
    val (title, text) = PodCardsLook.alerts(pod, muted)
    WarningCard(
        StatusKind.CONNECTING, R.drawable.ic_ms_error, stringResource(title), stringResource(text),
        null, CardAction(stringResource(alertActionLabel(route)), "open_alert_settings", onOpenAlertSettings),
        tag = if (muted) "alerts_muted_warning" else "alerts_blocked_warning",
    )
}

/** "Permitir os avisos" when the button asks for the permission; the settings' words when it opens a page. */
internal fun alertActionLabel(route: AlertRoute.Route): Int =
    if (route == AlertRoute.Route.ASK_PERMISSION) R.string.action_allow_alerts else R.string.action_open_alert_settings

/** The guided repair's card: what to tap in Android Auto's own menu after a USB change left its server mute, with the way to its settings. */
@Composable
private fun RepairWarning(aaInstalled: Boolean, onOpenAndroidAutoSettings: () -> Unit) {
    WarningCard(
        StatusKind.ERROR, R.drawable.ic_ms_error, stringResource(R.string.warn_aa_repair_title), stringResource(R.string.aa_repair_warning),
        null, CardAction(aaButtonLabel(aaInstalled), "open_aa_settings", onOpenAndroidAutoSettings), tag = "aa_repair_warning",
    )
}

/**
 * The "Android Auto does not answer" card: how to restart its server, in Android Auto's own menu. The dash mode's card is what it always was (no button, its words); in the pod mode
 * ([pod]) the card has the way to Android Auto's settings (the button of the guided repair's card and the server's, [aaButtonLabel]) and says to tap it.
 */
@Composable
private fun UnresponsiveWarning(pod: Boolean, aaInstalled: Boolean, onOpenAndroidAutoSettings: () -> Unit) {
    WarningCard(
        StatusKind.ERROR, R.drawable.ic_ms_error, stringResource(R.string.warn_unresponsive_title),
        stringResource(if (pod) R.string.aa_unresponsive_warning_pod else R.string.aa_unresponsive_warning), null,
        if (pod) CardAction(aaButtonLabel(aaInstalled), "open_aa_settings", onOpenAndroidAutoSettings) else null,
        tag = "aa_unresponsive_warning",
    )
}

/** While Android Auto's head unit server is off: how to switch it on by hand, with the way to Android Auto's settings (and, after an update of Android Auto, why it is off). */
@Composable
private fun ServerWarning(aaInstalled: Boolean, aaUpdated: Boolean, onOpenAndroidAutoSettings: () -> Unit) {
    // Without Android Auto the card says so first: its settings button is the way to the store. After an update of Android Auto, it says why the server is off.
    val missing = if (aaInstalled) null else stringResource(R.string.aa_missing_note)
    val updated = if (aaUpdated) stringResource(R.string.aa_updated_note) else null
    val more = listOfNotNull(missing?.let { it to "aa_missing_note" }, updated?.let { it to "aa_updated_note" })
    WarningCard(
        StatusKind.ERROR, R.drawable.ic_ms_error, stringResource(R.string.warn_server_title), stringResource(R.string.server_warning),
        null, CardAction(aaButtonLabel(aaInstalled), "open_aa_settings", onOpenAndroidAutoSettings), tag = "server_warning", more = more,
    )
}

/** The shortcuts, two to a line; the Android Auto screen says why when it cannot open ([say], a Snackbar). */
@Composable
internal fun Shortcuts(state: MainUiState, onOpenAndroidAutoSettings: () -> Unit, onOpenSettings: () -> Unit, extras: MainExtras, say: (String) -> Unit) {
    val unavailable = MainLook.screenUnavailable(state.projection)?.let { stringResource(it) }
    val screenTitle = stringResource(R.string.tile_aa_screen)
    val permissions = if (state.permissionsMissing == 0) {
        stringResource(R.string.tile_permissions_all)
    } else {
        pluralStringResource(R.plurals.tile_permissions_missing, state.permissionsMissing, state.permissionsMissing)
    }
    // In the Tripper Pod mode the shortcut "Dados da moto" is the pod's (its version, or dimmed while the pod has said nothing); in the dash mode it is the dash's name. Either gives way to the motorcycle's own name ([bikeTileName]).
    val podData = if (PodLook.podSide(state.projection, state.podInUse)) podDataTile(state.podFacts) else null
    val wifi = podData?.sub ?: bikeTileName(PanelType.DASH) ?: SsidMask.of(state.dashName).ifEmpty { stringResource(R.string.tile_wifi_none) }
    val nickname = bikeTileNickname(if (podData == null) PanelType.DASH else PanelType.POD)
    val aaSub = stringResource(if (state.androidAutoInstalled) R.string.tile_aa_sub else R.string.tile_aa_sub_missing)
    val weather = weatherSub(state.weatherOn)
    // The wallpaper's shortcut is the dash's only, so its words count only there.
    val wallpaper = if (podData == null) listOf(stringResource(R.string.group_card) to stringResource(R.string.tile_card_sub)) else emptyList()
    val trips = state.tripsOn?.let { tripsSub(it) }
    val ofTrips = if (trips == null) emptyList() else listOf(stringResource(R.string.trips_title) to trips)
    val titles = listOf(
        screenTitle, stringResource(R.string.tile_wifi), stringResource(R.string.tile_aa), stringResource(R.string.action_settings),
        stringResource(R.string.tile_permissions), stringResource(R.string.tile_data), stringResource(R.string.tile_weather),
    ) + wallpaper.map { it.first } + ofTrips.map { it.first }
    val subtitles = listOf(
        stringResource(if (podData != null) R.string.tile_aa_screen_sub_pod else R.string.tile_aa_screen_sub), unavailable ?: "", wifi, aaSub,
        stringResource(if (podData != null) R.string.tile_settings_sub_pod else R.string.tile_settings_sub), permissions,
        stringResource(R.string.tile_data_sub), weather,
    ) + wallpaper.map { it.second } + ofTrips.map { it.second } + listOfNotNull(bikeAddingTile()?.sub)
    // Two to a line while the longest word, measured as the tiles draw it, fits in a tile's room; else one to a line, so no word is broken in the middle.
    BoxWithConstraints {
        val density = LocalDensity.current
        val single = MainLook.tilesInOneColumn(
            ShortcutWords.longestPx(titles, ShortcutWords.measured(subtitles, nickname)), (MainLook.twoColumnTextDp(maxWidth.value) * density.density).toInt(),
        )
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            ShortcutRows(
                single, extras, say, onOpenAndroidAutoSettings, onOpenSettings, unavailable, screenTitle, permissions, wifi, aaSub, weather, podData, trips,
            )
        }
    }
}

/** What the weather shortcut says under its name: off, or the temperature and the condition now, in the units the dash says. */
@Composable
private fun weatherSub(on: Boolean): String {
    if (!on) return stringResource(R.string.tile_weather_off)
    val kept by com.reau.app.weather.WeatherKeeper.snapshot.collectAsStateWithLifecycle()
    val dash by com.reau.app.dash.DashReadings.settings.collectAsStateWithLifecycle()
    val why by com.reau.app.weather.WeatherKeeper.why.collectAsStateWithLifecycle()
    // No fresh weather (none, or the one an earlier day left): say why in a few words, the same reason the weather screen gives, instead of "fetching" forever.
    val now = kept?.currentNow(System.currentTimeMillis()) ?: return stringResource(
        when (why) {
            com.reau.app.weather.WeatherKeeper.Why.NO_PLACE -> R.string.tile_weather_no_place
            com.reau.app.weather.WeatherKeeper.Why.NO_NETWORK -> R.string.tile_weather_no_network
            com.reau.app.weather.WeatherKeeper.Why.FAILED -> R.string.tile_weather_failed
            com.reau.app.weather.WeatherKeeper.Why.NONE -> R.string.tile_weather_waiting
        },
    )
    return "${com.reau.app.weather.WeatherUnits.of(dash).temp(now.temperatureC)} · ${conditionName(now.weatherCode)}"
}

/** The label of the Android Auto button: its settings when it is installed, else the way to get it. */
@Composable
private fun aaButtonLabel(installed: Boolean): String =
    stringResource(if (installed) R.string.action_open_aa_settings else R.string.action_get_aa)
