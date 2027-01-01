package com.reau.app.ui

import com.reau.app.card.WallpaperParams
import com.reau.app.card.motion.MotionCut
import com.reau.app.service.Projection
import com.reau.app.settings.AppLanguage
import com.reau.app.settings.REauSettings

/** What the main screen shows. [cardName] is the picture the card mode sends; null is the legibility card. */
data class MainUiState(
    val projection: Projection = Projection(),
    val androidAutoVersion: String? = null,
    val cardName: String? = null,
    /** What the main screen shows of the servers (the network server's icon). */
    val server: ServerUi = ServerUi(),
    /** Battery saver and REau's battery-optimization exemption. */
    val battery: BatteryUi = BatteryUi(),
    /** When the projection started (SystemClock.elapsedRealtime), for the time on Desligar; null while stopped. */
    val startedAtMs: Long? = null,
    /** The dash's full Wi-Fi name as learned, for the Wi-Fi shortcut; empty while none is known. */
    val dashName: String = "",
    /** How many of the permissions page's rows are still missing, for its shortcut. */
    val permissionsMissing: Int = 0,
    /** REau's traffic goes into a VPN, which keeps it off the bike's Wi-Fi. */
    val vpnHoldsREau: Boolean = false,
    /** Android's Location switch is off although REau has the permission. */
    val locationOff: Boolean = false,
    /** The phone's Wi-Fi radio is off (as read when the screen came back and as the broadcast told it since): the card says so with the projection stopped too. */
    val wifiRadioOff: Boolean = false,
    /** The phone's Bluetooth is off ([com.reau.app.pod.PodBluetooth]): the pod side's card says so, the pod mode's only. */
    val podBluetoothOff: Boolean = false,
    /** The nearby devices permission of the pod mode is not given ([com.reau.app.settings.PodNearbyAsk.cardWanted]): the pod side's card says so, and the headline's line asks for it. The pod mode's only. */
    val podPermissionMissing: Boolean = false,
    /** Whether the alert channel (stuck dash, refused network, hot phone) would be heard, or is muted or blocked in Android. */
    val alertLevel: com.reau.app.service.AlertChannelState.Level = com.reau.app.service.AlertChannelState.Level.LOUD,
    /** What the alert card's button does ([AlertRoute]): asking for the notification permission changes its words. */
    val alertRoute: AlertRoute.Route = AlertRoute.Route.NONE,
    /** A Bluetooth headset needs the nearby devices permission to be heard, and the rider has not dismissed the notice ([com.reau.app.settings.HeadsetPermission.noticeDue]). */
    val headsetNotice: Boolean = false,
    /** REau's own version, under Android Auto's at the foot. */
    val reauVersion: String = com.reau.app.BuildConfig.VERSION_NAME,
    /** The switch "Clima no painel", which the weather section of the main screen shows. */
    val weatherOn: Boolean = false,
    /** The switch "Gravar os trajetos", for the trips' shortcut; null draws none, as in a preview. */
    val tripsOn: Boolean? = null,
    /** The card "Onde estacionei" has its place on the main screen ([com.reau.app.settings.REauSettings.keepsParked]). */
    val parkedOn: Boolean = false,
    /** The switch "Usar a localização": with it off, the card "Onde estacionei" reads no place. */
    val useLocation: Boolean = true,
    /** The unit of distance chosen for the Pod, which what the main screen says of a trip goes by in the pod mode. */
    val podDistanceUnit: com.reau.app.settings.PodDistanceUnit = com.reau.app.settings.PodDistanceUnit.AUTO,
    /** The head unit server is off because Android Auto was updated since it last worked ([com.reau.app.aa.AaUpdatedServerOff]): the card of the server says so. */
    val aaUpdatedServerOff: Boolean = false,
    /** When the system closed REau during the last ride, until the rider dismisses the notice ([com.reau.app.data.SystemClosedRide]); null with none to tell. */
    val systemClosedAtMs: Long? = null,
    /** The one notice before the first ride, on a Xiaomi or realme phone, is due ([com.reau.app.data.KeepAliveNotice]). */
    val keepAliveDue: Boolean = false,
    /** The switch "Modo de bloqueio do REau (teste)": it shows the button "Bloquear a tela" (with the dash ready). */
    val lockModeOn: Boolean = false,
    /** The problem with the wallpaper's picture the rider has not seen yet ([com.reau.app.card.WallpaperNotice]); null with none to tell. */
    val wallpaperProblem: com.reau.app.card.WallpaperProblem? = null,
    /** The Tripper Pod is the chosen panel ([REauSettings.tripperPodInUse], [com.reau.app.settings.PanelChoice]): the second side is the pod's, with the projection stopped too. */
    val podInUse: Boolean = false,
    /** While the pod waits for its PIN: how many refusals remain before the session gives up (fewer than [com.reau.app.pod.PodSession.MAX_PIN_TRIES] says the last one was refused); null when it does not ask. */
    val podPinTriesLeft: Int? = null,
    /** What the pod said (its version and serial) and whether one is kept, for the screen "Dados da moto" of the pod mode; nothing in the dash mode. */
    val podFacts: com.reau.app.pod.PodFacts = com.reau.app.pod.PodFacts(),
) {
    /** Whether Android Auto is installed; when not, its buttons lead to the store instead of to its settings. */
    val androidAutoInstalled: Boolean get() = androidAutoVersion != null
}

/**
 * Battery saver and REau's exemption from battery optimization, as the main screen shows them: both matter, since
 * battery optimization can kill a long-running projection.
 */
data class BatteryUi(val saverOn: Boolean = false, val exempt: Boolean = true) {
    /** The cards to show, in order: the exemption first (the one the rider fixes once), then battery saver. */
    val notices: List<BatteryNotice> get() = listOfNotNull(BatteryNotice.NOT_EXEMPT.takeIf { !exempt }, BatteryNotice.SAVER_ON.takeIf { saverOn })
}

enum class BatteryNotice { NOT_EXEMPT, SAVER_ON }

/** The state with the network server's flag set (the icon of the main screen and the server screen read it). */
fun MainUiState.withNetwork(on: Boolean): MainUiState = copy(server = server.copy(networkOn = on))

/**
 * The state with the Tripper Pod's: whether the debug build's switch is in force, how many PIN tries remain while the pod waits for one (null otherwise), and what the pod said
 * ([facts], for the screen "Dados da moto").
 */
fun MainUiState.withPod(inUse: Boolean, triesLeft: Int?, facts: com.reau.app.pod.PodFacts = com.reau.app.pod.PodFacts()): MainUiState =
    copy(podInUse = inUse, podPinTriesLeft = triesLeft, podFacts = facts)

/** The state with the time of the exit the system caused, for the notice on the main screen. */
fun MainUiState.withSystemClosed(atMs: Long?): MainUiState = copy(systemClosedAtMs = atMs)

/** The state with the problem of the wallpaper's picture, for the warning on the main screen. */
fun MainUiState.withWallpaperProblem(problem: com.reau.app.card.WallpaperProblem?): MainUiState = copy(wallpaperProblem = problem)

/** The state with whether the one notice before the first ride on a Xiaomi or realme phone is due. */
fun MainUiState.withKeepAliveDue(due: Boolean): MainUiState = copy(keepAliveDue = due)

/** What the main screen shows of the servers. */
data class ServerUi(
    /** The network server (the browser's, "Ver no navegador") is up: the icon beside Android Auto's side blinks. */
    val networkOn: Boolean = false,
)

/** The main screen's actions beyond start/stop and the settings: the card mode, the shortcuts, the warnings. */
data class MainExtras(
    val onCard: () -> Unit = {},
    /** "Try again" on the card, once REau has stopped asking Android for the dash's network ([askAgainShown]). */
    val onAskDashAgain: () -> Unit = com.reau.app.dash.DashAskAgain::tapped,
    val onShowAndroidAuto: () -> Unit = {},
    /** Android's dialog to leave REau out of battery optimization, and battery saver's settings. */
    val onAskBatteryExemption: () -> Unit = {},
    val onOpenBatterySaver: () -> Unit = {},
    /** Android's settings page of the alert channel (or of the app's notifications), when the alerts are muted or blocked. */
    val onOpenAlertSettings: () -> Unit = {},
    /** Android's Wi-Fi panel, to switch the phone's Wi-Fi on (the app cannot do it since Android 10). */
    val onOpenWifiPanel: () -> Unit = {},
    /** Android's window to turn the phone's Bluetooth on, for the pod side's card. */
    val onTurnOnBluetooth: () -> Unit = {},
    /** Android's window for the nearby devices permission (or the app's page in Android when it will not ask any more), for the pod side's card. */
    val onAllowPodPermission: () -> Unit = {},
    /** The permissions page and "O REau e os seus dados", from the main screen. */
    val onOpenPermissions: () -> Unit = {},
    val onOpenAboutData: () -> Unit = {},
    /** The "Wi-Fi da moto" shortcut opens the Wi-Fi's own screen. */
    val onOpenWifi: () -> Unit = {},
    /** The weather's own screen, from its shortcut. */
    val onOpenWeather: () -> Unit = {},
    /** The trips' own screen, from its shortcut. */
    val onOpenTrips: () -> Unit = {},
    /** Android's question for the location, asked from the card "Onde estacionei" and only at a tap on it. */
    val onAskLocation: () -> Unit = {},
    /** The wallpaper's own screen, from its shortcut (the dash mode's only). */
    val onOpenWallpaper: () -> Unit = {},
    /** The network server's screen, from its icon. */
    val onOpenServer: () -> Unit = {},
    /** The Help page, from the lightbulb in the main screen's bar. */
    val onOpenHelp: () -> Unit = {},
    /** Something is over the main screen, which stays composed but is not seen (the lock mode's dark screen, [ScreenLockMode]): what only moves to be seen, the donation heart's beat, stops. */
    val screenCovered: Boolean = false,
    /** The "First steps" card is drawn ([com.reau.app.settings.FirstSteps.shown]), and "Dismiss" on it: it never comes back. */
    val firstStepsShown: Boolean = false,
    val onDismissFirstSteps: () -> Unit = {},
    /** The "What's new" card ([com.reau.app.settings.WhatsNew.shown]) with its "See" and "Dismiss", and its sheet (open after "See", closed by [onCloseWhatsNew]). */
    val whatsNewShown: Boolean = false,
    val whatsNewSheet: Boolean = false,
    val onSeeWhatsNew: () -> Unit = {},
    val onDismissWhatsNew: () -> Unit = {},
    val onCloseWhatsNew: () -> Unit = {},
    /** The "New version" card ([com.reau.app.update.UpdateCard.shown]): what it is about, null while it is not shown, and "Dismiss" on it (for that version). */
    val updateCard: com.reau.app.update.UpdateCardInfo? = null,
    val onDismissUpdate: () -> Unit = {},
    /** The guide of what keeps REau from being closed by the system, and the dismissing of the notice that the system closed it. */
    val onOpenKeepAlive: () -> Unit = {},
    val onDismissSystemClosed: () -> Unit = {},
    /** The one notice before the first ride: "Entendi" (the other button, "Ver os passos", is [onOpenKeepAlive]). */
    val onDismissKeepAliveAdvice: () -> Unit = {},
    /** "Entendi" on the warning about the wallpaper's picture. */
    val onDismissWallpaper: () -> Unit = {},
    val onDismissHeadset: () -> Unit = {},
    /** "Bloquear a tela" (0.3.93 test build): REau's own dark screen in front, the screen kept lit by the window at the minimum; only shown with the projection on. */
    val onLockScreen: () -> Unit = {},
    /** "Recuperar imagem do painel" (a debug build's tool, [com.reau.app.dash.PanelRecovery]): the button is only shown in a debug build, with the projection streaming. */
    val onRecoverPicture: () -> Unit = {},
    /** The PIN the rider typed for the Tripper Pod (the debug build's switch): true when it was taken, false when it is not 1 to 6 digits or nothing asks for one. */
    val onPodPin: (String) -> Boolean = com.reau.app.pod.PodPinDesk.shared::submit,
)

/** What the settings screen shows of the dash pairing. */
data class PairingUi(val ssid: String = "", val ssidPrefix: String = "RE_", val password: String = "")

/**
 * What the settings screen does: hands over a changed setting or pairing, forgets the dash, goes back, asks for a
 * picture for the card mode.
 */
@Suppress("LongParameterList") // one callback per thing the screen hands back, each with its default
class SettingsActions(
    val onSettings: (REauSettings) -> Unit,
    val onPairing: (PairingUi) -> Unit,
    val onForgetDash: () -> Unit,
    val onBack: () -> Unit,
    val onPickCardImage: () -> Unit = {},
    /** The same choice through the system's file picker, for a video the photo picker does not show. */
    val onPickCardFile: () -> Unit = {},
    /** The "Recortar o vídeo" screen: the piece and the framing chosen for the moving picture that waits, and the going back from it. */
    val onCutConfirm: (MotionCut, WallpaperParams) -> Unit = { _, _ -> },
    val onCutDiscard: () -> Unit = {},
    /** "Ajustar o vídeo" (or the GIF): the moving picture of the gallery is cut again from its original. */
    val onAdjustVideo: (entry: String) -> Unit = {},
    /** "Voltar ao padrão" of the wallpaper: no picture of the gallery is marked (they stay in it). */
    val onCardReset: () -> Unit = {},
    /** "Ajustar a imagem": the wallpaper's editor, full screen, on the picture of the gallery being looked at. */
    val onAdjustCard: () -> Unit = {},
    /** The rider touched a picture of the gallery (the rider's own or an example): the preview and the editor are for it from now on. */
    val onGalleryLook: (entry: String) -> Unit = {},
    /** The rider marked a picture of the gallery to be shown, or took its mark off: one marked is the wallpaper, two or more are the slides. */
    val onGalleryMark: (entry: String) -> Unit = {},
    /** The rider removed a picture of his own from the gallery. */
    val onGalleryDelete: (entry: String) -> Unit = {},
    /** The interval of the slides, chosen. */
    val onSlideInterval: (com.reau.app.card.SlideInterval) -> Unit = {},
    /** Share the logs (with the recordings when true). */
    val onShareLogs: (withRecordings: Boolean) -> Unit = {},
    /** The language of the app's texts, chosen on the settings (the screens are redrawn in it). */
    val onLanguage: (AppLanguage) -> Unit = {},
    /** "Ver o registro": the logs, inside the app. */
    val onViewLogs: () -> Unit = {},
    /**
     * Delete the logs (and the recordings when true), after a confirmation; [done] gets how many files and KB
     * went, for the Snackbar.
     */
    val onDeleteLogs: (withRecordings: Boolean, done: (files: Int, kb: Long) -> Unit) -> Unit = { _, _ -> },
    /** Ask Android for the location, only for the Wi-Fi list (the dash's name). */
    val onAskWifiList: () -> Unit = {},
    /** "Esquecer o Pod" of the screen "Dados da moto" in the pod mode (after its confirmation): the pod kept and what it said go; the dash's pairing stays. */
    val onForgetPod: () -> Unit = {},
    /** "Permitir" of the row "Voltar sozinho ao REau" (Dados da moto, pod mode): opens the system's window that associates REau with the pod, so Android lets it come back to the front by itself. */
    val onAllowPodBack: () -> Unit = {},
)

/** Where the permissions page sends the rider. */
data class PermissionsActions(
    val onBack: () -> Unit = {},
    val onOpenAppSettings: () -> Unit = {},
    /** Ask for one row's permission ([com.reau.app.settings.AppPermissions.ask]). */
    val onAsk: (com.reau.app.settings.AppPermissions.Ask) -> Unit = {},
    /** "Pedir as que faltam": the runtime permissions still missing, in one dialog. */
    val onAskAll: (List<String>) -> Unit = {},
    /** The guide of what keeps REau from being closed by the system, from the special access group (near the battery line). */
    val onOpenKeepAlive: () -> Unit = {},
)
