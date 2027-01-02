package com.reau.app

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import com.reau.app.service.Projection
import com.reau.app.settings.REauSettings
import com.reau.app.settings.SettingsStore
import com.reau.app.ui.MainUiState
import com.reau.app.ui.PairingUi
import com.reau.app.ui.SettingsActions
import com.reau.app.ui.SettingsScreen

// The screens of [MainActivity] that need nothing private of it (out of its onCreate, 10/12/2026): which one is open, the navigation between them, and the pages of the settings.
// What they read and ask for is given in [Live]; the main screen, which needs what the activity keeps, is given by it to [Screens].

/**
 * The pages over the settings that hold no setting, and the bike's Wi-Fi (from the settings or the main screen; [BIKES] is that page opened on "Minhas motos", from the motorcycle's line of the settings). The
 * permissions page shows the rows read at the last onResume, read again whenever REau comes back to the front.
 */
internal enum class SettingsPage {
    NONE, PERMISSIONS, ABOUT_DATA, CREDITS, TERMS, LOGS, WIFI, BIKES, WEATHER, TRIPS, SERVER, HELP, KEEP_ALIVE, WALLPAPER, WALLPAPER_EDITOR, BACKUP
}

/** The keys under which the main screen and the settings keep their place while another screen is over them. */
private const val MAIN_SCREEN = "main"
private const val SETTINGS_SCREEN = "settings"
private const val WALLPAPER_SCREEN = "wallpaper"

/** What the screens read of the projection and the stores, and what they ask the activity to do with it (one value of each, as of one composition). */
internal data class Live(
    val projection: Projection,
    val startedAt: Long?,
    val networkOn: Boolean,
    val settings: REauSettings,
    val pairing: PairingUi,
    val store: SettingsStore,
    val saveSettings: (REauSettings) -> Unit,
    val actions: SettingsActions,
    /** The settings and the pairing read again from their stores. */
    val reload: () -> Unit,
    // What follows is given as readers, called by the screen that needs it: read in the activity's composition, every change of the battery, the Wi-Fi radio or the
    // permissions would compose again whatever screen is open over the main one.
    /** What the main screen shows, with the network server's state: the server's own screen shows it too. */
    val state: () -> MainUiState,
    /** Whether REau may read the Wi-Fi list now, and whether the phone's Wi-Fi radio is off: the Wi-Fi screen's. */
    val scanAllowed: () -> Boolean,
    val wifiRadioOff: () -> Boolean,
    /** Ligar, or Desligar with the projection on: what the main screen's button does. */
    val toggle: () -> Unit,
    val permissionRows: () -> List<com.reau.app.settings.AppPermissions.Row>,
    val activity: MainActivity,
)

/** Which screen is open over the main one; each is kept over a rotation (a [rememberSaveable]), the page is the one of the settings' own pages ([SettingsPage]). */
internal class Nav(
    settingsState: androidx.compose.runtime.MutableState<Boolean>,
    androidAutoState: androidx.compose.runtime.MutableState<Boolean>,
    joystickState: androidx.compose.runtime.MutableState<Boolean>,
    pageState: androidx.compose.runtime.MutableState<SettingsPage>,
    /** Each screen under another keeps its place (its scroll) until it is left. */
    val kept: androidx.compose.runtime.saveable.SaveableStateHolder,
) {
    var inSettings by settingsState
    var inAndroidAuto by androidAutoState
    var inJoystick by joystickState
    var page by pageState

    /** Leaves the settings and forgets where they were scrolled to. */
    fun leaveSettings() {
        inSettings = false
        kept.removeState(SETTINGS_SCREEN)
    }

    /** Leaves the wallpaper's screen and forgets where it was scrolled to (its editor, over it, keeps it). */
    fun leaveWallpaper() {
        page = SettingsPage.NONE
        kept.removeState(WALLPAPER_SCREEN)
    }
}

@androidx.compose.runtime.Composable
internal fun rememberNav() = Nav(
    rememberSaveable { mutableStateOf(false) },
    rememberSaveable { mutableStateOf(false) },
    rememberSaveable { mutableStateOf(false) },
    rememberSaveable { mutableStateOf(SettingsPage.NONE) },
    rememberSaveableStateHolder(),
)

/** The screen that is open ([nav]), the main one ([main], which the activity draws) when none is: the terms of use come before it, in the activity. */
@androidx.compose.runtime.Composable
internal fun Screens(nav: Nav, live: Live, main: @androidx.compose.runtime.Composable () -> Unit) {
    // Here, and not with the main screen alone: what brings the notice of the trips back after the rider left it (a projection, another opening) is seen from any screen.
    com.reau.app.ui.BikePanelWaits(live.reload)
    val tripNotice = com.reau.app.ui.rememberTripNotice(live.projection)
    if (nav.inAndroidAuto) {
        AndroidAutoFromSettings(
            live.settings, live.saveSettings, live.store, com.reau.app.ui.PodLook.podSide(live.projection, live.settings.tripperPodInUse()),
        ) { nav.inAndroidAuto = false }
    } else if (nav.page != SettingsPage.NONE) {
        PageScreen(nav, live)
    } else if (nav.inJoystick) {
        // The joystick page, over the settings.
        BackHandler { nav.inJoystick = false }
        com.reau.app.ui.JoystickScreen(live.settings, live.saveSettings) { nav.inJoystick = false }
    } else if (nav.inSettings) {
        BackHandler(onBack = nav::leaveSettings)
        nav.kept.SaveableStateProvider(SETTINGS_SCREEN) {
            SettingsScreen(
                live.settings, live.actions, { nav.inJoystick = true }, projectionOn = live.projection.phase != com.reau.app.service.Phase.STOPPED,
                pod = com.reau.app.ui.PodLook.podSide(live.projection, live.settings.tripperPodInUse()),
                moto = com.reau.app.ui.panelBike { nav.page = SettingsPage.BIKES },
                onOpenBackup = { nav.page = SettingsPage.BACKUP },
            )
        }
    } else {
        // The donation sheet opens by itself only over the main screen (DonateAutoOpen).
        live.activity.donateAuto.OnMainScreen()
        nav.kept.SaveableStateProvider(MAIN_SCREEN) { main() }
        com.reau.app.ui.TripNoticeOnMain(tripNotice, live)
    }
}

/**
 * Android's Location switch for the Wi-Fi screen, read again when the window gets the focus back too: switched on in the quick settings, REau is never
 * paused, and [atResume] (what the activity read at its last return) would stay as it was.
 */
@androidx.compose.runtime.Composable
internal fun locationOffSeen(activity: MainActivity, atResume: Boolean): Boolean {
    val focused = androidx.compose.ui.platform.LocalWindowInfo.current.isWindowFocused
    return androidx.compose.runtime.remember(atResume, focused) { com.reau.app.ui.LocationSwitch.read(activity) }
}

/** A page open over the rest ([SettingsPage] is not NONE): the Wi-Fi, the weather, the server's screen, the wallpaper's, or one of the others. */
@androidx.compose.runtime.Composable
private fun PageScreen(nav: Nav, live: Live) {
    val page = nav.page
    val settings = live.settings
    if (page == SettingsPage.WIFI || page == SettingsPage.BIKES) {
        BackHandler { nav.page = SettingsPage.NONE }
        BikeData(nav, live)
    } else if (page == SettingsPage.WEATHER) {
        BackHandler { nav.page = SettingsPage.NONE }
        com.reau.app.ui.WeatherScreen(
            settings.dashWeather, { live.saveSettings(settings.copy(dashWeather = it)) },
            com.reau.app.ui.PodLook.podSide(live.projection, settings.tripperPodInUse()),
        ) { nav.page = SettingsPage.NONE }
    } else if (page == SettingsPage.TRIPS) {
        BackHandler { nav.page = SettingsPage.NONE }
        com.reau.app.ui.TripsScreen(
            settings, live.saveSettings, com.reau.app.ui.PodLook.podSide(live.projection, settings.tripperPodInUse()),
            onAskPrecise = { live.activity.askRuntime(com.reau.app.settings.StartAsks.LOCATION) },
            onShareLogs = { com.reau.app.util.DiagnosticsExport.shareFrom(live.activity, withRecordings = false) },
        ) { nav.page = SettingsPage.NONE }
    } else if (page == SettingsPage.WALLPAPER) {
        BackHandler(onBack = nav::leaveWallpaper)
        nav.kept.SaveableStateProvider(WALLPAPER_SCREEN) { com.reau.app.ui.WallpaperScreen(settings, live.actions, nav::leaveWallpaper) }
    } else if (page == SettingsPage.BACKUP) {
        com.reau.app.ui.BackupPage(live) { nav.page = SettingsPage.NONE }
    } else if (page == SettingsPage.SERVER) {
        // The server's screen, from its icon on the main screen.
        BackHandler { nav.page = SettingsPage.NONE }
        com.reau.app.ui.ServerScreen(live.state(), settings, { live.saveSettings(it.sanitized()) }) { nav.page = SettingsPage.NONE }
    } else {
        SettingsPageFromSettings(
            live.activity, page, live.permissionRows(), settings.useLocation, com.reau.app.settings.AppPermissions.functionsOf(settings),
            com.reau.app.ui.PodLook.podSide(live.projection, live.state().podInUse), { nav.page = it },
        ) { nav.page = SettingsPage.NONE }
    }
}

/** "Dados da moto", from the main screen's shortcut and from Ajustes, with the motorcycles ([com.reau.app.ui.BikeDataScreen]). */
@androidx.compose.runtime.Composable
private fun BikeData(nav: Nav, live: Live) {
    val settings = live.settings
    com.reau.app.ui.BikeDataScreen(
        settings, live.saveSettings, stopped = live.projection.phase == com.reau.app.service.Phase.STOPPED && !live.projection.stopping,
        pod = com.reau.app.ui.PodLook.podSide(live.projection, settings.tripperPodInUse()),
        onShareLogs = { com.reau.app.util.DiagnosticsExport.shareFrom(live.activity, withRecordings = false) },
        leaveList = { nav.page = SettingsPage.NONE }.takeIf { nav.page == SettingsPage.BIKES },
        host = com.reau.app.ui.BikeAddHost(
            com.reau.app.ui.AddDashName(live.pairing.ssid) { live.actions.onPairing(live.pairing.copy(ssid = it)) },
            live.projection, live.state().podPinTriesLeft, live.toggle,
            troubles = { type, found -> BikeAddTroubles(live, type, found) },
        ) { nav.page = SettingsPage.NONE },
    ) { motos ->
        com.reau.app.ui.WifiScreen(
            settings, live.pairing, live.actions, live.scanAllowed(),
            projectionRunning = live.projection.phase != com.reau.app.service.Phase.STOPPED,
            wifiRadioOff = live.wifiRadioOff(), onOpenWifiPanel = { com.reau.app.service.WifiPanel.open(live.activity) },
            pod = live.state().let { if (com.reau.app.ui.PodLook.podSide(it.projection, it.podInUse)) it.podFacts else null },
            podBack = live.state().let { podBackOf(live.activity, it) },
            locationOff = locationOffSeen(live.activity, live.state().locationOff), motos = motos,
        ) { nav.page = SettingsPage.NONE }
    }
}

/**
 * The Tripper Pod's screen opens by itself, once for each Ligar, when the pod is ready and REau is free for it: REau in front (its activity RESUMED), the main screen on show with nothing over it, no
 * question of the first Ligar, no notice of the lock mode and no dialog or sheet of REau open ([com.reau.app.ui.PodAutoOpen.free]). Not by the window's focus: the phone may leave it to nobody with REau in front
 * (Android Auto's virtual screen holds the top resumed activity of another display), and the screen would wait for a touch. What is not free is waited for, up to two minutes; the log says why when it does not open.
 */
@androidx.compose.runtime.Composable
internal fun PodAutoOpenFor(projection: com.reau.app.service.Projection, nav: Nav) {
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    val main = { !nav.inAndroidAuto && !nav.inSettings && !nav.inJoystick && nav.page == SettingsPage.NONE }
    val resumed = { lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED) }
    val overlay = { com.reau.app.ui.OpenWindows.any }
    val last = androidx.compose.runtime.remember { arrayOf("") }
    com.reau.app.ui.PodAutoOpenEffect(
        projection,
        free = {
            // REau in front and with no window of its own open is waited for first, and the screens are read AFTER the wait: what the rider did meanwhile counts.
            com.reau.app.ui.PodAutoOpen.waitFor(
                com.reau.app.ui.PodAutoOpen.FOCUS_WAIT_MS, com.reau.app.ui.PodAutoOpen.FOCUS_STEP_MS,
            ) { resumed() && !overlay() }
            val asking = com.reau.app.ui.PanelAsk.asking.value
            val notice = com.reau.app.data.LockModeNotice.pending.value != null
            last[0] = com.reau.app.ui.PodAutoOpen.blockers(main(), asking, notice, overlay(), resumed()).joinToString(", ")
            com.reau.app.ui.PodAutoOpen.free(main(), asking, notice, overlay(), resumed())
        },
        whyNot = { last[0] },
    ) { nav.inAndroidAuto = true }
}

/**
 * The row "Voltar sozinho ao REau" of the pod's data screen for [state]: in the dash mode nothing is asked of anything (no [PodBackAsk], no service, no file), the row is simply hidden.
 */
@androidx.compose.runtime.Composable
private fun podBackOf(activity: MainActivity, state: com.reau.app.ui.MainUiState): com.reau.app.pod.PodBackRow {
    if (!com.reau.app.ui.PodLook.podSide(state.projection, state.podInUse)) return com.reau.app.pod.PodBackRow.HIDDEN
    return com.reau.app.ui.rememberPodBack(activity.podBackHost.ask, true, state.podFacts.saved, state.projection.phase != com.reau.app.service.Phase.STOPPED)
}
