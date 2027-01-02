package com.reau.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.first
import com.reau.app.phone.PhoneCalls
import com.reau.app.aa.AndroidAuto
import com.reau.app.card.CardName
import com.reau.app.dash.DashName
import com.reau.app.dash.DashPairing
import com.reau.app.bikes.BikeLinks
import com.reau.app.bikes.forgets
import com.reau.app.dash.DashWifiManager
import com.reau.app.dash.DashWifiSuggestions
import com.reau.app.data.DetailedLog
import com.reau.app.data.RideDiagnostics
import com.reau.app.service.AaDialNow
import com.reau.app.service.LiveTuning
import com.reau.app.service.Phase
import com.reau.app.service.Projection
import com.reau.app.service.ProjectionService
import com.reau.app.service.QuickStart
import com.reau.app.service.SidesChoice
import com.reau.app.settings.MicrophoneAsk
import com.reau.app.settings.PhoneAsk
import com.reau.app.settings.PodNearbyAsk
import com.reau.app.settings.REauSettings
import com.reau.app.settings.SettingsStore
import com.reau.app.settings.StartAsks
import com.reau.app.ui.AaScreenMask
import com.reau.app.ui.AndroidAutoScreen
import com.reau.app.ui.MainExtras
import com.reau.app.ui.MainScreen
import com.reau.app.ui.MainUiState
import com.reau.app.ui.PairingUi
import com.reau.app.ui.ServerUi
import com.reau.app.ui.riderTouched
import com.reau.app.ui.withKeepAliveDue
import com.reau.app.ui.withNetwork
import com.reau.app.ui.withPod
import com.reau.app.ui.withSystemClosed
import com.reau.app.ui.withWallpaperProblem
import com.reau.app.ui.SettingsActions
import com.reau.app.util.DiagnosticsExport
import kotlin.concurrent.thread

/**
 * The app's one activity: the main screen and the settings screen. The projection itself lives in
 * [ProjectionService]; this only switches it on and off and shows where it stands.
 */
@Suppress("TooManyFunctions") // one small function per case; splitting them would only scatter the same thing
class MainActivity : ComponentActivity() {
    private var androidAutoVersion by mutableStateOf<String?>(null)

    // The server is off because an update of Android Auto turned it off (AaUpdatedServerOff): the card of the server says so.
    private var aaUpdatedServerOff by mutableStateOf(false)

    // Whether REau is on screen (between onResume and onPause), for what opens Android Auto's settings by itself.
    private var onScreen by mutableStateOf(false)

    private var permissionRows by mutableStateOf(emptyList<com.reau.app.settings.AppPermissions.Row>())
    // When the page's window was launched, to tell a window the rider answered from one Android never showed (AppPermissions.openAppPageAfter).
    private var askedPermissionsAtMs = 0L
    // The permissions page asks for what is missing; the rows are read again after.
    private val askPermissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { answers ->
        notificationsAsked(answers)
        permissionRows = PermissionRows.read(this)
        permissionsAnswered(answers)
    }
    internal val askRuntime: (List<String>) -> Unit = {
        askedPermissionsAtMs = com.reau.app.util.MonotonicClock.nowMs()
        askPermissions.launch(it.toTypedArray())
    }

    /** Something asked is still refused and no window can have been shown (Android refuses by itself after two refusals): the app's page in Android opens. */
    private fun permissionsAnswered(answers: Map<String, Boolean>) {
        val elapsed = com.reau.app.util.MonotonicClock.nowMs() - askedPermissionsAtMs
        if (!com.reau.app.settings.AppPermissions.openAppPageAfter(answers, elapsed)) return
        val refused = answers.count { !it.value }
        RideDiagnostics.log("ui", "the permissions page asked, Android refused with no window ($refused of ${answers.size}): the app's page opened")
        PermissionRows.openAppSettings(this)
    }

    // Battery saver and the exemption, read again at each return to the screen and when battery saver flips.
    private var battery by mutableStateOf(com.reau.app.ui.BatteryUi())

    // Settings changed by picking a card picture, for the screen to read again.
    private var settingsVersion by mutableIntStateOf(0)

    // Which start waits for Android's questions: the projection or the card.
    private var startingCard = false

    // Whether REau may read the Wi-Fi list now (to learn the dash's full name), for the Wi-Fi screen.
    private var scanAllowed by mutableStateOf(true)

    // The location (only for the Wi-Fi list) answered: said in the log, and the dash's name learned now if it opened.
    private val wifiListAnswered: (Boolean) -> Unit = { granted ->
        RideDiagnostics.log("ui", PodNearbyAsk.locationLine(granted, PodNearbyAsk.wantedBy(false) { SettingsStore.open(this).load() }))
        permissionRows = PermissionRows.read(this)
        learnDashName()
    }

    // Android 13+ asks before the projection's notification may show and, while the dash's whole name is not known,
    // for the location, only for the Wi-Fi list (StartAsks); the projection starts either way.
    private val askBeforeStart = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { answers ->
        notificationsAsked(answers)
        answers[StartAsks.FINE_LOCATION]?.let { wifiListAnswered(it) }
        answers[StartAsks.MICROPHONE]?.let { if (!MicrophoneAsk.answeredAtStart(SettingsStore.open(this), it)) settingsVersion++ }
        if (PhoneAsk.answeredAtStart(SettingsStore.open(this), answers)) settingsVersion++
        podBackHost.bluetooth.startAnswered(answers)
        if (startingCard) ProjectionService.startCard(this) else ProjectionService.start(this)
        startAnswered(answers)
    }

    // When Ligar's window was launched, to tell a window the rider answered from one Android never showed (StartAsks.openAppPageAfter).
    private var askedStartAtMs = 0L

    /** The projection already started: a refusal with no window opens the app's page, once (the mark is erased when Ligar has nothing to ask). */
    private fun startAnswered(answers: Map<String, Boolean>) {
        val elapsed = com.reau.app.util.MonotonicClock.nowMs() - askedStartAtMs
        if (StartAsks.appPageOpened(SettingsStore.open(this), answers, elapsed)) PermissionRows.openAppSettings(this)
    }

    // The Wi-Fi screen's "Permitir a localização" (only for the Wi-Fi list).
    private val askWifiList = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { answers ->
        wifiListAnswered(answers[StartAsks.FINE_LOCATION] == true)
    }

    // Whether REau's own traffic goes into a VPN (read at each return to the screen), for the main screen's card.
    private var vpnHoldsREau by mutableStateOf(false)
    private var locationOff by mutableStateOf(false)

    /** The phone's Wi-Fi radio is off ([com.reau.app.service.WifiRadio.radioOn]: read at each return, then followed while the screen is started). */
    private var wifiRadioOff by mutableStateOf(false)

    // Whether the alert channel would be heard (read at each return to the screen): muted or blocked in Android, the main screen says so.
    private var alertLevel by mutableStateOf(com.reau.app.service.AlertChannelState.Level.LOUD)
    private var alertRoute by mutableStateOf(com.reau.app.ui.AlertRoute.Route.NONE)

    // The alert card's "Permitir os avisos": Android's window for the notification permission (13+); when it was launched, to tell a window
    // the rider answered from one Android never showed (AlertRoute.openAppPageAfter).
    private var askedNotificationsAtMs = 0L
    private val askNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        com.reau.app.ui.AlertSettings.answered(this, granted, askedNotificationsAtMs)
        readAlertLevel()
        permissionRows = PermissionRows.read(this)
    }

    /** The notification permission was among what Android just asked: REau has asked, and a blocked app is a refusal now (AlertRoute). */
    private fun notificationsAsked(answers: Map<String, Boolean>) {
        if (StartAsks.NOTIFICATIONS in answers) SettingsStore.open(this).notificationsAskedNow()
        readAlertLevel()
    }

    // The pairing read again by the screens once a search learned the dash's name.
    private var pairingVersion by mutableIntStateOf(0)

    // Asked once a run as REau opens with the dash's name unknown (DashFinder); the Wi-Fi screen offers it again.
    private var wifiListAsked = false

    // The dash's Wi-Fi found and filled in by itself: searched for while REau is on screen.
    // Whether the name is known is read off the main thread (the pairing is under a Keystore key: its first read decrypts), the decision is taken on it.
    private val dashSearch = DashSearch(
        this,
        DashSearch.Offload(lifecycleScope, kotlinx.coroutines.Dispatchers.IO),
        known = { DashName.isDashName(DashPairing.open(this).ssid) },
        decide = { known -> com.reau.app.dash.DashFinder.step(known, scanAllowed, wifiListAsked, termsAccepted = termsAcceptedNow()) },
        ask = { wifiListAsked = true; askWifiList.launch(StartAsks.LOCATION.toTypedArray()) },
        learn = { learnDashName() },
    ).also { it.searchOff = { SidesChoice.podModeOf(this) || com.reau.app.ui.PanelAsk.searchWaits(this) } }

    /** The phone is in use and unlocked (no lock screen showing); when `KeyguardManager` cannot be had it counts as locked. */
    internal fun phoneUnlocked(): Boolean = (getSystemService(KEYGUARD_SERVICE) as? android.app.KeyguardManager)?.isKeyguardLocked == false

    // The terms of use come before every question of Android's (the location, for the Wi-Fi list, is one).
    private fun termsAcceptedNow() = !com.reau.app.settings.Terms.needsAcceptance(com.reau.app.settings.TermsStore.open(this).accepted())

    // Answering calls by the joystick: without both permissions the switch goes back off.
    private val askForCalls = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { granted ->
        if (granted.values.all { it }) return@registerForActivityResult
        val store = SettingsStore.open(this)
        store.save(store.load().copy(answerCalls = false))
        RideDiagnostics.log("ui", "the phone permissions were refused: answering by the joystick stays off")
        settingsVersion++
    }

    // Gemini by the joystick (and the pod's Voice group, the same switch): without the microphone the switch goes back off.
    private val askForMicrophone = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) return@registerForActivityResult
        val store = SettingsStore.open(this)
        store.save(MicrophoneAsk.afterRefusal(store.load()))
        RideDiagnostics.log("ui", "the microphone permission was refused: Gemini by the joystick stays off")
        settingsVersion++
    }

    // The association with the Tripper Pod ("Voltar sozinho ao REau" of Dados da moto, pod mode): the system's window is started from here ([PodBackHost]).
    internal val podBackHost = com.reau.app.ui.PodBackHost(this)

    // The system's own picker. What it answers is only good for as long as the app lives (the access it grants is temporary), so the picture is copied at once, off the main
    // thread, into the app's own folder (WallpaperIntake): nothing that follows depends on the address, the permission or the provider.
    private val wallpaperIntake by lazy {
        com.reau.app.card.WallpaperIntake(applicationContext, wallpaperScope) { runOnUiThread { settingsVersion++ } }
    }
    private val cardPickers = com.reau.app.ui.WallpaperPickers(this) { wallpaperIntake.pick(it) }

    // Before Android 13 the chosen language is put on the context here (from 13 the system holds it).
    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(com.reau.app.settings.AppLanguages.wrap(newBase))
    }

    private var resumedAtMs = 0L

    /** The phone is a Xiaomi or a realme (a family with steps of its own): the only phones the one notice before the first ride is for. */
    private val keepAliveEligible: Boolean get() = com.reau.app.ui.KeepAliveGuide.hasNotice(com.reau.app.ui.KeepAliveGuide.current())
    // "Mostrar o REau sobre o bloqueio" (0.3.90 test build): this activity is shown over the lock screen (LockOverHost), with the lock mode's own screen on it.
    private val lockOver = com.reau.app.ui.LockOverHost(this)

    // "Bloquear a tela" (0.3.93 test build): REau's own dark screen in front, the screen kept lit by the window itself (ScreenLockMode).
    private val keepOn = com.reau.app.ui.KeepScreenOn(this)
    internal val lockMode = com.reau.app.ui.ScreenLockMode(this, keepOn, lockOver)

    // The idle count of the 0.3.97 test build: REau in front, the dash ready and the switch on, the screen does not go off by itself, it goes into the lock (IdleLockWatch).
    private val idleWatch = com.reau.app.ui.IdleLockWatch(this, lockMode, keepOn)

    // A backup may put other settings in place while this screen is open.
    private val backup = com.reau.app.backup.BackupFollower()

    // The donation sheet's opening by itself (DonatePrompt).
    internal val donateAuto = com.reau.app.ui.donateAutoOf(this, starting = { quickStartPending }, locked = { !phoneUnlocked() || lockMode.active })

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        lifecycle.addObserver(donateAuto.created(savedInstanceState == null))
        com.reau.app.util.FrameJank.watch(this, com.reau.app.util.MonotonicClock.nowMs()) { resumedAtMs }
        lifecycle.addObserver(dashSearch)
        lifecycleScope.launch {
            repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) {
                com.reau.app.service.WifiRadio.radioOn.collect { wifiRadioOff = it == false }
            }
        }
        // A picture chosen for the wallpaper in an earlier version is carried over to the copy the app keeps now, once (or the default one is back, and the rider told).
        wallpaperIntake.migrate()
        // The shortcut's request lives until its start has run: a recreation that cut that start short (a rotation while the pairing was being read) asks again here.
        val fromHistory = (intent?.flags ?: 0) and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0
        val action = QuickStart.actionAtCreate(savedInstanceState == null, intent?.action, savedInstanceState?.getString(QuickStart.PENDING_KEY), fromHistory)
        quickStart(intent, action)
        openSettingsFromNotice(intent, recreated = savedInstanceState != null, fromHistory)
        // A GPX file that was opened or shared, now or while REau is up. No sheet of the donation over it.
        com.reau.app.ui.watchForGpx(this, savedInstanceState == null, donateAuto::shortcut)
        // What the last opening found about the system closing REau during a ride, still not dismissed (the opening's thread may add to it: SystemClosedRide.note).
        // Off the main thread: the first read of the kept preference is the disk (review of the plan 34, B3, 26/11/2026; the notice shows a moment later, as the Android Auto one does).
        // The one notice before the first ride on a Xiaomi or realme phone (KeepAliveNotice): due or not, as of now; read again at each return to the screen. It reads the SAME
        // file (SystemClosedRide.lastNotedAt), so it goes in the same IO coroutine, after the load: on the main thread it would take the disk back (review of 26/11/2026, C4).
        lifecycleScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            runCatching { com.reau.app.data.SystemClosedRide.load(applicationContext) }
            // The one notice of REau's lock mode, due or not as the app opens (once for a process): how it works on a phone of the makers' list, or the suggestion to turn it on.
            runCatching {
                val lockModeOn = SettingsStore.open(applicationContext).load().lockMode
                com.reau.app.data.LockModeNotice.opened(applicationContext, com.reau.app.ui.KeepAliveGuide.lockListed(), lockModeOn)
            }
            runCatching { com.reau.app.data.KeepAliveNotice.refresh(applicationContext, keepAliveEligible) }
        }
        setContent { AppContent() }
    }

    /**
     * The whole screen (out of [onCreate], 10/12/2026): what is read from the projection and the stores, what follows them behind the screen, the terms of use that
     * come first, and then the screen that is open ([Screens]). The state is kept here; the screens under it get what they draw and what they do as parameters.
     */
    @androidx.compose.runtime.Composable
    private fun AppContent() {
        val projection by ProjectionService.projection.collectAsStateWithLifecycle()
        val startedAt by ProjectionService.startedAt.collectAsStateWithLifecycle()
        // The network server is up when it has published its address and PIN (the icon of the main screen blinks for it).
        val networkOn = com.reau.app.web.WebAccess.state.collectAsStateWithLifecycle().value != null
        // The system closed REau during the last ride, until the rider dismisses the notice (SystemClosedRide, told at the opening).
        val systemClosedAt = com.reau.app.data.SystemClosedRide.pendingAt.collectAsStateWithLifecycle().value
        val keepAliveDue = com.reau.app.data.KeepAliveNotice.isDue.collectAsStateWithLifecycle().value
        // The picture of the wallpaper that was not taken, or not drawn (WallpaperNotice), until the rider says he understood.
        val wallpaperProblem = com.reau.app.card.WallpaperNotice.problem.collectAsStateWithLifecycle().value
        // The pod's PIN is asked for on the main screen while the Tripper Pod mode's session waits for it (the debug build's switch).
        val podPinTriesLeft = com.reau.app.pod.PodPinDesk.shared.asking.collectAsStateWithLifecycle().value
        val nav = rememberNav()
        androidx.compose.runtime.SideEffect { com.reau.app.util.FrameJank.settingsOpen = nav.inSettings || nav.page != SettingsPage.NONE }
        val store = remember { SettingsStore.open(this) }
        // The pairing (the Keystore's preferences) and the home cards' store are opened, and the first steps' state read, off the main thread (B4, HomeLoad): nothing is drawn until they are in.
        val home = com.reau.app.ui.rememberHomeLoad(this) ?: return
        val pairingStore = home.pairingStore
        var settings by remember(settingsVersion) { mutableStateOf(store.load()) }
        var pairing by remember(pairingVersion) { mutableStateOf(pairingStore.toUi()) }
        val homeUi = rememberHomeUi(home, projection, nav, systemClosedAt, keepAliveDue, wallpaperProblem)
        FollowBehindTheScreen(projection, startedAt, pairingStore, { pairing = pairingStore.toUi() }) { store.load().also { settings = it } }
        val saveSettings: (REauSettings) -> Unit = { settings = saved(store, settings, it) }
        val podFacts = com.reau.app.ui.rememberPodFacts(this, settings.tripperPodInUse())
        // The Bluetooth's watch of the Pod mode runs only with the Pod chosen (a rider with the Dash has none of it).
        androidx.compose.runtime.SideEffect { podBackHost.bluetooth.podChosen = settings.tripperPodInUse() }
        val live = Live(
            projection, startedAt, networkOn, settings, pairing, store, saveSettings,
            actions = settingsActions(saveSettings, pairingStore, { pairing = it }, nav::leaveSettings) { nav.page = it },
            reload = { settings = store.load(); pairing = pairingStore.toUi() },
            state = { mainState(projection, settings, startedAt, pairing.ssid).withNetwork(networkOn)
                .withPod(settings.tripperPodInUse(), podPinTriesLeft, podFacts) },
            scanAllowed = { scanAllowed }, wifiRadioOff = { wifiRadioOff },
            permissionRows = { permissionRows }, activity = this, toggle = { toggle(projection) },
        )
        // Nothing of the app is reachable until the rider has accepted the current terms of use.
        val termsStore = remember { com.reau.app.settings.TermsStore.open(this) }
        var termsAccepted by remember { mutableStateOf(!com.reau.app.settings.Terms.needsAcceptance(termsStore.accepted())) }
        // A touch inside a dialog or a sheet (a window of its own, it never reaches onUserInteraction) restarts the idle count too (countsAsTouch).
        androidx.compose.runtime.CompositionLocalProvider(
            com.reau.app.ui.theme.LocalREauNight provides rememberNight(this, settings),
            com.reau.app.ui.LocalUserTouch provides idleWatch::riderTouched, com.reau.app.ui.components.LocalScreenCovered provides lockMode.active,
        ) {
            // "How it works" of the lock mode on a phone of the makers' list: only with the state that shows the "Bloquear a tela" button (ScreenLock.buttonShown).
            FollowLockHow(com.reau.app.service.ScreenLock.buttonShown(settings.lockMode, projection.phase, projection.dash), termsAccepted, settings.lockMode)
            // The one notice of REau's lock mode, over whatever screen is open (never before the terms are accepted).
            LockNoticeHost(termsAccepted, { saveSettings(settings.copy(lockMode = true)) }) { nav.page = SettingsPage.KEEP_ALIVE }
            if (!termsAccepted) {
                com.reau.app.ui.TermsScreen(
                    gate = true, onBack = {},
                    onAccept = {
                        // The terms are kept and the question of the opening, when due, goes up in this very frame (the main screen is not drawn in between, see below): see [PanelDirect.accept].
                        com.reau.app.ui.PanelDirect.accept(termsStore)
                        termsAccepted = true; settingsVersion++; com.reau.app.ui.tripsFromTerms(this)
                        // The Wi-Fi search waits for the question of the opening when there is one ([PanelAsk.searchWaits]); it goes on when it is answered or closed.
                        dashSearch.onResume(this)
                        RideDiagnostics.log("ui", "the rider accepted the terms of use, version ${com.reau.app.settings.Terms.VERSION}")
                    },
                    onDecline = {
                        RideDiagnostics.log("ui", "the rider did not accept the terms of use")
                        finish()
                    },
                )
            } else if (!com.reau.app.ui.PanelDirect.coversScreen(termsAccepted)) {
                // Not while the question that came right after the terms is the screen's content (PanelAskHost, below): the rider goes from the terms to the question, and the main screen shows after it.
                // A GPX file that was opened takes the screen, once read, with the terms accepted and REau off.
                // While a backup is being put in place it is all there is on the screen.
                com.reau.app.ui.BackupOver(live, nav.page == SettingsPage.BACKUP, { permissionRows = PermissionRows.read(this) }) {
                    com.reau.app.ui.TripOpenOver(termsAccepted, projection, settings, nav, ::finish) { Screens(nav, live) { MainRoute(nav, live, homeUi) } }
                }
            }
            // The question of the panel's type (Dev build only), after the terms of a clean install or at the first Ligar; the Wi-Fi search, held back meanwhile, goes on when it is answered or closed.
            com.reau.app.ui.PanelAskHost(termsAccepted) { startLigar -> settingsVersion++; if (startLigar) start(card = false) else dashSearch.onResume(this) }
        }
    }

    /** The main screen's cards: the first steps, what is new and the update, each with its own state kept (HomeCardsStore) and followed. */
    @androidx.compose.runtime.Composable
    private fun rememberHomeUi(
        home: com.reau.app.ui.HomeLoad,
        projection: Projection,
        nav: Nav,
        systemClosedAt: Long?,
        keepAliveDue: Boolean,
        wallpaperProblem: com.reau.app.card.WallpaperProblem?,
    ): HomeUi {
        // The "First steps" card of the main screen: its state is kept (HomeCardsStore) and follows the projection (FirstSteps.next: done at the first Android Auto active with the dash ready).
        val homeCards = home.homeCards
        var firstSteps by remember { mutableStateOf(home.firstSteps) }
        com.reau.app.ui.FollowFirstSteps(projection, home.pairingStore, homeCards, firstSteps) { firstSteps = it }
        val firstStepsShown = com.reau.app.settings.FirstSteps.shown(firstSteps, home.pairingStore.joinedSsid.isNotEmpty())
        val whatsNew = com.reau.app.ui.rememberWhatsNew(homeCards, firstStepsShown)
        val (updateCard, dismissUpdate) = com.reau.app.ui.rememberUpdateCard(homeCards, listOf(onScreen, nav.inSettings, nav.page))
        return HomeUi(
            systemClosedAt, keepAliveDue, wallpaperProblem, firstStepsShown, whatsNew, updateCard, dismissUpdate,
            onDismissFirstSteps = {
                RideDiagnostics.log("ui", "the rider dismissed the first steps card")
                homeCards.setFirstSteps(com.reau.app.settings.FirstSteps.State.DONE)
                firstSteps = com.reau.app.settings.FirstSteps.State.DONE
            },
        )
    }

    /**
     * What follows what changes behind the screen's back: the pairing written by the service, the battery, Android Auto's settings opened by themselves, the server
     * switched off by an update of Android Auto, the lock mode turned on by itself, the projection that ended. [pairingChanged] and [settingsReloaded] (which gives what it read) read them again.
     */
    @androidx.compose.runtime.Composable
    private fun FollowBehindTheScreen(
        projection: Projection,
        startedAt: Long?,
        pairingStore: DashPairing,
        pairingChanged: () -> Unit,
        settingsReloaded: () -> REauSettings,
    ) {
        // The pairing is also written behind the screen's back: the projection's service remembers the dash's name and the join when it connects (DashLinkUp.report), with this
        // screen open. The card "Dados da moto" followed only the search of the activity itself and the settings' reload, and read "Nenhum painel conhecido" with the dash ready.
        androidx.compose.runtime.DisposableEffect(pairingStore, pairingVersion) {
            val watch = pairingStore.watch { runOnUiThread { pairingChanged() } }
            onDispose { watch.close() }
        }
        // Another motorcycle's pairing is in use, or none for the one being added: what is on the screen looks for the dash again, as after it was forgotten.
        com.reau.app.ui.FollowBikeSwaps { dashSearch.again() }; com.reau.app.ui.BatteryWatch.Follow(this) { battery = it }
        // The server is switched on by hand, so Android Auto's settings open by themselves, once for each projection.
        var aaSettingsOpened by remember(startedAt) { mutableStateOf(false) }
        androidx.compose.runtime.LaunchedEffect(projection.androidAuto, startedAt, onScreen, androidAutoVersion) {
            if (AndroidAuto.opensSettingsByItself(projection.androidAuto, aaSettingsOpened, onScreen, androidAutoVersion != null)) {
                aaSettingsOpened = true
                RideDiagnostics.log("aa-server", "the head unit server is off: Android Auto's settings open by themselves")
                openAndroidAutoSettings()
            }
        }

        androidx.compose.runtime.LaunchedEffect(projection.androidAuto, androidAutoVersion) { aaUpdatedServerOff = readAaUpdated(projection.androidAuto) }

        // The lock mode turned on by itself after the system closed REau (LockModeNotice.autoOn writes the store behind the screen): the settings are read again,
        // so the screen shows the switch on and a later save does not write it off again.
        FollowLockAutoOn { idleWatch.setSwitch(settingsReloaded().lockMode) }
        // The browser switch goes off with the projection (the service writes it): the screen follows when it ends.
        androidx.compose.runtime.LaunchedEffect(startedAt == null) { if (startedAt == null) settingsReloaded() }
        // A backup put other settings in place: a later save of this screen's would put back the ones of before.
        backup.Follow { idleWatch.setSwitch(settingsReloaded().lockMode) }
    }

    /** The main screen with its cards and the way to every other screen. */
    @androidx.compose.runtime.Composable
    private fun MainRoute(nav: Nav, live: Live, home: HomeUi) {
        MainScreen(
            live.state().withSystemClosed(home.systemClosedAt)
                .withWallpaperProblem(home.wallpaperProblem)
                .withKeepAliveDue(home.keepAliveDue),
            onToggle = { toggle(live.projection) },
            onOpenAndroidAutoSettings = { openAndroidAutoSettings() },
            onOpenSettings = { live.reload(); nav.inSettings = true },
            mainExtras {
                nav.inAndroidAuto = true.also { RideDiagnostics.log("ui", "the rider opened the Android Auto screen") }
                // By hand while a run of the pod goes on: the screen never opens again by itself in this run after he leaves it.
                com.reau.app.ui.PodAutoOpen.openedByHand(live.projection.podMode, live.projection.phase)
            }.copy(
                onOpenPermissions = { nav.page = SettingsPage.PERMISSIONS }, onOpenAboutData = { nav.page = SettingsPage.ABOUT_DATA },
                onOpenWifi = { live.reload(); nav.page = SettingsPage.WIFI },
                onOpenWeather = { nav.page = SettingsPage.WEATHER }, onOpenTrips = { nav.page = SettingsPage.TRIPS },
                onOpenWallpaper = { live.reload(); nav.page = SettingsPage.WALLPAPER }, onAskLocation = { askRuntime(StartAsks.LOCATION) },
                onOpenServer = { nav.page = SettingsPage.SERVER },
                // The lock mode's screen goes over this one in another view while this one stays composed: the heart's beat waits for it to leave.
                onOpenHelp = { nav.page = SettingsPage.HELP }, screenCovered = lockMode.active,
                firstStepsShown = home.firstStepsShown,
                whatsNewShown = home.whatsNew.cardShown, whatsNewSheet = home.whatsNew.sheetOpen,
                onSeeWhatsNew = home.whatsNew.onSee, onDismissWhatsNew = home.whatsNew.onDismiss, onCloseWhatsNew = home.whatsNew.onCloseSheet,
                updateCard = home.updateCard, onDismissUpdate = home.dismissUpdate,
                onDismissFirstSteps = home.onDismissFirstSteps,
            ).withKeepAliveTaps(home.systemClosedAt) { nav.page = SettingsPage.KEEP_ALIVE },
        )
    }

    /** The screen after the dash was forgotten: no onResume follows, so the search for the next one's name starts here. */
    private fun forgotten(setPairing: (PairingUi) -> Unit, cleared: PairingUi) = setPairing(cleared).also { dashSearch.again() }

    /** What the settings and the Wi-Fi screen do; [onBack] leaves the settings, [open] a page over them (the Wi-Fi's too). */
    private fun settingsActions(
        saveSettings: (REauSettings) -> Unit,
        pairingStore: DashPairing,
        setPairing: (PairingUi) -> Unit,
        onBack: () -> Unit,
        open: (SettingsPage) -> Unit,
    ) = SettingsActions(
        onSettings = saveSettings,
        onPairing = { typed -> setPairing(savePairing(pairingStore, typed).also { dashSearch.afterName(it.ssid) }) },
        // With the projection on, it is switched off first: the pairing is not cleared in the middle of a reconnection.
        onForgetDash = {
            val on = ProjectionService.projection.value.phase != Phase.STOPPED
            // A motorcycle chosen meanwhile waits for the forgetting: it is this one's dash that goes.
            BikeLinks.of(this).holdForForget()
            if (on) ProjectionService.stop(this)
            // The app's own scope, not the screen's, and off the main thread (the pairing is under a Keystore key): the rider confirmed, and turning the phone or leaving
            // the app during the wait must not cancel the forgetting (the projection would be off and the dash still paired).
            val app = applicationContext
            forgetScope.launch {
                if (on) kotlinx.coroutines.withTimeoutOrNull(FORGET_WAIT_STOP_MS) { ProjectionService.projection.first { it.phase == Phase.STOPPED } }
                val cleared = forgetDash(app, pairingStore).toUi()
                runOnUiThread { if (!isDestroyed) forgotten(setPairing, cleared) }
            }
        },
        // onForgetPod: the rider confirmed (Dados da moto, pod mode): the pod kept and what it said go; the dash's pairing is not touched.
        onBack = onBack, onForgetPod = { com.reau.app.service.PodForgetAction.run(this) }, onAllowPodBack = podBackHost::allow,
        onPickCardImage = cardPickers::photo,
        onPickCardFile = cardPickers::file,
        onCutConfirm = wallpaperIntake::confirmCut,
        onCutDiscard = wallpaperIntake::discardCut, onAdjustVideo = wallpaperIntake::recut,
        onCardReset = wallpaperIntake::reset,
        onAdjustCard = { open(SettingsPage.WALLPAPER_EDITOR) },
        onGalleryLook = wallpaperIntake::focus,
        onGalleryMark = wallpaperIntake::toggle,
        onGalleryDelete = wallpaperIntake::delete,
        onSlideInterval = wallpaperIntake::interval,
        onShareLogs = { DiagnosticsExport.shareFrom(this, withRecordings = it) },
        onLanguage = { com.reau.app.settings.AppLanguages.set(this, it).also { ProjectionService.relabel(this) } },
        onViewLogs = { open(SettingsPage.LOGS) },
        onAskWifiList = { askWifiList.launch(StartAsks.LOCATION.toTypedArray()) },
        onDeleteLogs = { withRecordings, done -> deleteLogs(this, withRecordings, done) },
    )

    /**
     * What the cards about the system closing REau and the one-time notice do with the rider's taps (26/11/2026; in a function of its own so onCreate stays simple):
     * "Ver os passos" goes to the page with [open], and dismisses the card of the closing when there is one ([systemClosedAt]); "Entendi" on either card answers the
     * one-time notice, so it does not come on top of a closing just told.
     */
    private fun MainExtras.withKeepAliveTaps(systemClosedAt: Long?, open: () -> Unit): MainExtras = copy(
        onOpenKeepAlive = {
            // The card of the system closing REau goes away with it; the one-time notice has no such card to dismiss (the page answers it).
            if (systemClosedAt != null) com.reau.app.data.SystemClosedRide.dismiss(this@MainActivity)
            open()
        },
        onDismissWallpaper = com.reau.app.card.WallpaperNotice::clear, onDismissHeadset = { permissionRows = PermissionRows.dismissHeadset(this@MainActivity) },
        onDismissSystemClosed = {
            com.reau.app.data.SystemClosedRide.dismiss(this@MainActivity)
            com.reau.app.data.KeepAliveNotice.answered(this@MainActivity, keepAliveEligible, "understood, after the system closed REau")
        },
        onDismissKeepAliveAdvice = { com.reau.app.data.KeepAliveNotice.answered(this@MainActivity, keepAliveEligible, "understood") },
    )

    /** What the main screen shows: the projection, its start, the card's picture, the server, battery, dash and permissions. */
    private fun mainState(projection: com.reau.app.service.Projection, settings: REauSettings, startedAt: Long?, dashName: String) =
        MainUiState(
            projection, androidAutoVersion, settings.cardImage?.let { CardName.ownOrShown(this, it) },
            ServerUi(),
            battery,
            startedAtMs = startedAt, dashName = dashName, permissionsMissing = permissionsMissing(settings), vpnHoldsREau = vpnHoldsREau,
            locationOff = locationOff,
            wifiRadioOff = wifiRadioOff,
            alertLevel = alertLevel,
            alertRoute = alertRoute, headsetNotice = PermissionRows.headsetNotice(permissionRows, settings.gemini),
            weatherOn = settings.dashWeather, tripsOn = settings.recordsTrips, parkedOn = settings.keepsParked, podDistanceUnit = settings.podDistanceUnit,
            aaUpdatedServerOff = aaUpdatedServerOff,
            lockModeOn = settings.lockMode, useLocation = settings.useLocation,
            podBluetoothOff = podBackHost.bluetooth.off, podPermissionMissing = podBackHost.bluetooth.permissionMissing,
        )

    /**
     * Whether the server being off may be the work of an update of Android Auto; the ride log says it once for each time it becomes so.
     * The package query (a binder call) and the first read of the kept preference (the disk) run off the main thread (review of 26/11/2026, A5).
     */
    private suspend fun readAaUpdated(link: com.reau.app.aa.AaLinkState): Boolean {
        val updated = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            com.reau.app.aa.AaUpdatedServerOff.now(this@MainActivity, link)
        }
        if (updated && !aaUpdatedServerOff) RideDiagnostics.log("aa-server", com.reau.app.aa.AaUpdatedServerOff.LOG_LINE)
        return updated
    }

    /**
     * The phone's Wi-Fi radio, as Android says it now ([android.net.wifi.WifiManager.getWifiState], enabled or still enabling counts as on; no permission beyond the one held): switching it off in the quick
     * settings does not pause this screen, so the flow of [com.reau.app.service.WifiRadio] (fed by the broadcast that [com.reau.app.service.SystemEvents] hears) carries the changes after this read.
     */
    private fun readWifiRadio() {
        runCatching { applicationContext.getSystemService(android.net.wifi.WifiManager::class.java).wifiState }
            .onSuccess { com.reau.app.service.WifiRadio.read(com.reau.app.service.WifiRadio.readOn(it)) }
    }

    /** Reads whether the alert channel would be heard; the ride log says it when it changes (and the main screen's card follows [alertLevel]). */
    private fun readAlertLevel() {
        val read = com.reau.app.service.AlertChannelState.read(this)
        val route = com.reau.app.ui.AlertSettings.routeNow(this, read)
        // On a clean install, before REau asked for the permission, the card waits: nobody has refused anything (AlertRoute).
        val level = if (route == com.reau.app.ui.AlertRoute.Route.NONE) com.reau.app.service.AlertChannelState.Level.LOUD else read
        alertRoute = route
        if (level != alertLevel) {
            val line = com.reau.app.service.AlertChannelState.line(level)
            if (line != null) RideDiagnostics.warn("ui", line) else RideDiagnostics.log("ui", "alerts: the alert channel would be heard again")
        }
        alertLevel = level
    }

    /** "Faltam N": only what the functions switched on need (the others are optional on the permissions page). */
    private fun permissionsMissing(settings: REauSettings) = com.reau.app.settings.AppPermissions.missing(
        permissionRows, Build.VERSION.SDK_INT, settings.useLocation, com.reau.app.settings.AppPermissions.functionsOf(settings),
    )

    /** The main screen's other actions: the card mode, the Android Auto screen ([onShowAndroidAuto]), the server. */
    private fun mainExtras(onShowAndroidAuto: () -> Unit) = MainExtras(
        onCard = { start(card = true) }, onShowAndroidAuto = onShowAndroidAuto,
        onAskBatteryExemption = { com.reau.app.ui.BatteryWatch.askExemption(this) }, onOpenBatterySaver = { com.reau.app.ui.BatteryWatch.openSaver(this) },
        onOpenAlertSettings = {
            com.reau.app.ui.AlertSettings.open(this) {
                askedNotificationsAtMs = com.reau.app.util.MonotonicClock.nowMs()
                askNotifications.launch(StartAsks.NOTIFICATIONS)
            }
        },
        onOpenWifiPanel = { com.reau.app.service.WifiPanel.open(this) }, onLockScreen = { lockMode.enter() }, onRecoverPicture = { recoverPicture() },
        onTurnOnBluetooth = podBackHost.bluetooth::turnOn, onAllowPodPermission = podBackHost.bluetooth::allowNearby,
    )

    /** The debug build's "Recover the dash's picture": the service runs the sequence (a release has no button, and the service ignores the command too). */
    private fun recoverPicture() {
        if (!com.reau.app.BuildConfig.DEBUG) return
        val recover = Intent(this, com.reau.app.service.ProjectionService::class.java).setAction(com.reau.app.service.ProjectionService.ACTION_RECOVER)
        runCatching { startService(recover) }
            .onFailure { com.reau.app.data.RideDiagnostics.log("recover", "the press did not reach the service: ${it.message}") }
    }

    /** Runs [reload] each time the lock mode was turned on behind the screen ([com.reau.app.data.LockModeNotice.settingsTouched]): the settings are read again. */
    @androidx.compose.runtime.Composable
    private fun FollowLockAutoOn(reload: () -> Unit) {
        val touched by com.reau.app.data.LockModeNotice.settingsTouched.collectAsStateWithLifecycle()
        androidx.compose.runtime.LaunchedEffect(touched) { if (touched > 0) reload() }
    }

    /**
     * Asks the lock mode's notice for "how it works" ([com.reau.app.data.LockModeNotice.panelReady]) when the "Bloquear a tela" button is shown ([lockButtonShown]: the
     * switch on, the projection running, the dash ready), REau is in front and the terms are accepted. A dash that connected with REau in the background is seen when
     * REau comes back to the front: [onScreen] is a key of the effect. Off the main thread: the first read of the kept preference is the disk.
     */
    @androidx.compose.runtime.Composable
    private fun FollowLockHow(lockButtonShown: Boolean, termsAccepted: Boolean, lockMode: Boolean) {
        androidx.compose.runtime.LaunchedEffect(lockButtonShown, onScreen, termsAccepted) {
            if (lockButtonShown && onScreen && termsAccepted) {
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    runCatching { com.reau.app.data.LockModeNotice.panelReady(applicationContext, com.reau.app.ui.KeepAliveGuide.lockListed(), lockMode) }
                }
            }
        }
    }

    /** The one notice of REau's lock mode as a dialog, when one is due and the terms are accepted ([shown]); [turnOn] and [openSteps] are what its buttons ask for. */
    @androidx.compose.runtime.Composable
    private fun LockNoticeHost(shown: Boolean, turnOn: () -> Unit, openSteps: () -> Unit) {
        // No early return here either (see ScreenLockScreen): the dialog is one branch of an `if`, composed or not.
        val pending by com.reau.app.data.LockModeNotice.pending.collectAsStateWithLifecycle()
        val kind = pending.takeUnless { com.reau.app.ui.LigarHold.asks() }
        // A notice on the screen holds the idle count (30/11/2026): were it to run out under the dialog, REau's lock would take the screen and the dialog would stay over the black.
        val open = shown && kind != null
        androidx.compose.runtime.DisposableEffect(open) {
            idleWatch.noticeUp(open)
            onDispose { idleWatch.noticeUp(false) }
        }
        if (shown && kind != null) {
            val listed = remember { com.reau.app.ui.KeepAliveGuide.lockListed() }
            com.reau.app.ui.LockModeNoticeDialog(kind, listed) { action -> lockNoticeAnswered(kind, action, turnOn, openSteps) }
        }
    }

    /**
     * The rider answered the lock mode's notice [kind] with [action]: kept first ([com.reau.app.data.LockModeNotice.answered]), so that the switch going on by "Turn on
     * now" ([turnOn]) does not show the same words again, and the maker's steps opened when asked ([openSteps]).
     */
    private fun lockNoticeAnswered(
        kind: com.reau.app.data.LockModeNotice.Kind, action: com.reau.app.ui.LockModeNoticeLook.Action, turnOn: () -> Unit, openSteps: () -> Unit,
    ) {
        val on = action == com.reau.app.ui.LockModeNoticeLook.Action.TURN_ON
        com.reau.app.data.LockModeNotice.answered(this, kind, turnOn = on)
        if (on) turnOn()
        if (action == com.reau.app.ui.LockModeNoticeLook.Action.STEPS) openSteps()
    }

    /** What follows a change in the settings: the log, the Wi-Fi suggestion, a running refit. */
    @Suppress("CyclomaticComplexMethod") // one branch per field or case of the format it reads or writes
    private fun settingsChanged(before: REauSettings, after: REauSettings) {
        before.changesTo(after).forEach { RideDiagnostics.log("ui", "setting $it") }
        // The bike Wi-Fi suggestion follows the switch.
        // Back to the Tripper Dash from the Pod (the Pod mode leaves the suggestion alone): it is put in step again.
        if (after.autoJoinWifi != before.autoJoinWifi || (before.tripperPodInUse() && !after.tripperPodInUse())) DashWifiSuggestions.syncSoon(this)
        if (after.answerCalls && !before.answerCalls && !PhoneCalls(this).permitted()) askForCalls.launch(PhoneCalls.PERMISSIONS)
        if (MicrophoneAsk.needed(before, after, this)) askForMicrophone.launch(Manifest.permission.RECORD_AUDIO)
        // The detailed log follows its switch at once.
        DetailedLog.enabled = after.detailedLog
        // So do the ride log and the logcat copy.
        if (after.rideLog != before.rideLog) switchRideLog(after.rideLog)
        if (after.logKeepDays != before.logKeepDays) thread(name = "log-age") { RideDiagnostics.applyKeepDays(after.logKeepDays) }
        // A running projection takes a new fit at once, to adjust it looking at the dash; so does every video
        // setting (LiveTuning).
        val refit = LiveTuning.reachesProjection(before, after)
        idleWatch.setSwitch(after.lockMode)
        // The lock mode's notice follows the switch: how it works the first time it is turned on, and a turning off after the automatic turning on is kept.
        runCatching { com.reau.app.data.LockModeNotice.switched(this, before.lockMode, after.lockMode, com.reau.app.ui.KeepAliveGuide.lockListed()) }
        if (after.useLocation != before.useLocation) {
            // The place is learned here, on the screen (the service cannot read it); the refit goes after, so the dash's day or night uses it, and then the weather:
            // of the place just learned, or, with the location off, only the word that there is no place.
            learnSunPlace(this, thenWeather = true, then = { if (refit) ProjectionService.refit(this) })
        } else if (refit) {
            ProjectionService.refit(this)
        }
    }

    /** Saves [after], reads it back and lets everything that follows a change know; the settings now. */
    private fun saved(store: SettingsStore, before: com.reau.app.settings.REauSettings, after: com.reau.app.settings.REauSettings) =
        // Not while a backup is being put in place, nor over the ones of one put since this screen read its own: it is given those, to show.
        if (com.reau.app.backup.Backups.busy.value) store.load() else backup.unlessPut(store::load) {
            store.run {
                save(com.reau.app.ui.keepPodOrientation(before, after, ProjectionService.projection.value.phase != Phase.STOPPED))
                load().also { com.reau.app.bikes.BikeWatch.panelChosen(this@MainActivity, before, it) }
            }.also { settingsChanged(before, it); dashSearch.afterSettings(before, it); com.reau.app.trips.TripWatch.follow(this, it) }
        }

    private fun toggle(p: Projection) {
        // The button is disabled meanwhile; this is the second guard against a start that would queue behind the stop.
        if (p.stopping) {
            RideDiagnostics.log("ui", "the rider tapped while the projection was turning off: nothing done")
            return
        }
        val phase = p.phase
        RideDiagnostics.log("ui", if (phase == Phase.STOPPED) "the rider switched the projection on" else "the rider switched the projection off")
        if (phase == Phase.STOPPED) { quickStartPending = true; start(card = false) { quickStartPending = false } } else ProjectionService.stop(this)
    }

    // The launcher shortcut and the Quick Settings tile (QuickStart) arrive here: REau opens and, if it is off, switches on.
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        quickStart(intent)
        openSettingsFromNotice(intent)
    }

    /**
     * The tap on the notice of the guided repair ([ProjectionNotification.showAaRepair], or the ongoing one with that headline) opens the app with an extra that asks for
     * Android Auto's settings: opened here, by the same way as the button of the card, so the rider's way back is noted and the receiver dials at once when he is back.
     * Once for each tap: [recreated] and [fromHistory] tell an intent given back, extra and all, after the process died or from the recent apps
     * ([com.reau.app.service.ProjectionNotification.takesAaSettingsTap]).
     */
    private fun openSettingsFromNotice(intent: Intent?, recreated: Boolean = false, fromHistory: Boolean = false) {
        if (!com.reau.app.service.ProjectionNotification.takesAaSettingsTap(intent, recreated, fromHistory)) return
        RideDiagnostics.log("ui", "the rider tapped the notice of the guided repair: Android Auto's settings are opened")
        openAndroidAutoSettings()
    }

    private fun quickStart(intent: Intent?, action: String? = intent?.action) {
        // A request is already waiting for its start: a second intent of the same kind does not start it twice.
        if (quickStartPending) return
        // An opening by the shortcut or the tile never has the donation sheet over it, whether or not it switches on.
        if (action == com.reau.app.service.QuickStart.ACTION) donateAuto.shortcut()
        val projection = ProjectionService.projection.value
        val unlocked = phoneUnlocked()
        if (action == com.reau.app.service.QuickStart.ACTION && !unlocked) {
            // Opened over a lock screen: the app opens, nothing is switched on, and the action is not kept for when the phone is unlocked later.
            intent?.action = null
            RideDiagnostics.log("ui", "the shortcut or the tile was used with the phone locked: the app opened, the projection was not switched on")
            return
        }
        if (!com.reau.app.service.QuickStart.switchesOn(action, projection, termsAcceptedNow(), unlocked)) return
        RideDiagnostics.log("ui", "the rider switched the projection on from the shortcut or the tile")
        // Handled once, but only when the start has run (the pairing is read off the main thread first, and a rotation in that moment cancels the start with the activity's scope):
        // the action is taken off the intent then, so a recreation that came before it asks again and one that came after does not switch it on twice.
        quickStartPending = true
        start(card = false) {
            intent?.action = null
            quickStartPending = false
        }
    }

    // The shortcut's or the tile's request taken (the start is being prepared off the main thread) and not yet carried out; saved with this process's token, so a recreation of the same process asks again (QuickStart.actionAtCreate).
    internal var quickStartPending = false

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(QuickStart.PENDING_KEY, QuickStart.savedPending(quickStartPending))
    }

    // When the rider left for Android Auto's settings (elapsed realtime), 0 if not: only for the log.
    private var leftForAaSettingsAtMs = 0L

    internal fun openAndroidAutoSettings() {
        // Without Android Auto the button leads to its page in the store; whatever fails says so, never in silence.
        val installed = AndroidAuto.installedVersion(this) != null
        val opened = com.reau.app.aa.AndroidAutoStore.open(this, say = { RideDiagnostics.log("aa-server", it) })
        RideDiagnostics.log("aa-server", "rider opened Android Auto settings (installed: $installed) → $opened")
        if (opened != AndroidAuto.Opened.NOTHING) {
            leftForAaSettingsAtMs = android.os.SystemClock.elapsedRealtime()
        } else {
            android.widget.Toast.makeText(
                this, if (installed) R.string.aa_settings_failed else R.string.aa_store_none, android.widget.Toast.LENGTH_LONG,
            ).show()
        }
    }

    // After onCreate's setContent: the layer of the lock screen is added on top of the screens (ScreenLockMode).
    override fun onPostCreate(savedInstanceState: Bundle?) {
        super.onPostCreate(savedInstanceState)
        lockOver.attach(lockMode)
        lockMode.attach()
        idleWatch.attach()
    }

    override fun onPause() {
        onScreen = false
        lockOver.paused()
        idleWatch.resumed(false)
        lockMode.paused()
        super.onPause()
    }

    // The window losing or getting the focus while the lock mode is on (the notification shade, a system dialog, a call) goes to the log.
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        lockMode.focusChanged(hasFocus)
        lockOver.focusChanged(hasFocus)
    }

    // Any touch of the rider on the window restarts the idle count.
    override fun onUserInteraction() {
        super.onUserInteraction()
        idleWatch.riderTouched()
        donateAuto.touched()
    }

    // The app leaving the front (Home, another app, the screen going off) ends the lock mode.
    override fun onStop() {
        lockMode.stopped()
        super.onStop()
    }

    override fun onResume() = com.reau.app.util.StartupTiming.timed("MainActivity.onResume") {
        super.onResume()
        resume()
    }

    private fun resume() {
        onScreen = true
        lockOver.resumed()
        idleWatch.resumed(true)
        lockMode.resumed()
        resumedAtMs = com.reau.app.util.MonotonicClock.nowMs()
        if (leftForAaSettingsAtMs != 0L) {
            val away = (android.os.SystemClock.elapsedRealtime() - leftForAaSettingsAtMs) / 1_000
            RideDiagnostics.log("aa-server", "rider back from Android Auto settings after $away s")
            leftForAaSettingsAtMs = 0L
            // The server may have been switched on there: dial now, not at the end of the wait (a refused dial costs nothing).
            AaDialNow.now()
        }
        // Read again each time: the rider may have just installed or updated Android Auto.
        androidAutoVersion = AndroidAuto.installedVersion(this)
        battery = com.reau.app.ui.BatteryWatch.read(this)
        vpnHoldsREau = com.reau.app.dash.NetworkBlock.vpnHolds(this)
        locationOff = com.reau.app.ui.LocationSwitch.read(this)
        readAlertLevel()
        permissionRows = PermissionRows.read(this)
        readWifiRadio()
        // The phone may have joined the dash for the first time while REau was behind another app: the notice before the first ride is due from then (KeepAliveNotice).
        // Off the main thread like the one at the opening: on a Xiaomi or realme phone `refresh` reads the keystore-backed pairing and the kept file, the disk (review of 26/11/2026, D1).
        val context = applicationContext
        lifecycleScope.launch(kotlinx.coroutines.Dispatchers.IO) { runCatching { com.reau.app.data.KeepAliveNotice.refresh(context, keepAliveEligible) } }
        learnDashName()
        learnSunPlace(this, thenWeather = true)
        forgetRemovalFromRecents()
    }

    /**
     * The rider is back in the app: that the rider took it off the recent apps earlier in this ride no longer says the rider wants it closed, so the resume after
     * a kill is allowed again (25/11/2026: the mark kept "removed" for the rest of the ride and the resume stayed off with no word). Off the main thread.
     */
    private fun forgetRemovalFromRecents() {
        val context = applicationContext
        lifecycleScope.launch(kotlinx.coroutines.Dispatchers.IO) { runCatching { com.reau.app.service.ProjectionResumeBook.open(context).reopened() } }
    }



    /**
     * Android lets REau read the Wi-Fi scan only while it is on screen, and a projection usually starts in
     * the background, when Android Auto connects. So the dash's full name is learned here, whenever the rider opens
     * REau near the bike, and is already known by then. Off the main thread: it reads the system's last scan.
     */
    private fun learnDashName() {
        // By the location permission alone, whatever the rider's switch "Usar a localização" says (LocationUse).
        scanAllowed = com.reau.app.service.PhonePlace.mayScan(this)
        if (!scanAllowed) return
        val wifi = DashWifiManager(this, lifecycleScope)
        thread(name = "dash-name") {
            // The Tripper Pod mode (a debug build's switch) has no dash: its Wi-Fi is not looked for.
            if (SidesChoice.podModeOf(this)) return@thread
            // Opened here, not on the main thread: it reads the keystore-backed preferences.
            val pairing = DashPairing.open(this)
            DashName.Learner({ pairing.ssid }, { pairing.ssidPrefix }, wifi::findDashSsid, { BikeLinks.of(this).learned(pairing, it) }).learn()?.let {
                RideDiagnostics.log("wifi", "the dash's whole name found by the search on screen")
                DashWifiSuggestions.sync(this)
                runOnUiThread { pairingVersion++ }
            }
        }
    }

    /** Switches the projection (or the card) on; whether the dash's name is known is read off the main thread first (the pairing is under a Keystore key), the rest follows on it. */
    private fun start(card: Boolean, ran: () -> Unit = {}) =
        if (com.reau.app.ui.LigarHold.now()) ran() else com.reau.app.ui.PanelAsk.start(this, lifecycleScope, card, ran) { nameKnown -> start(card, nameKnown) }

    private fun start(card: Boolean, nameKnown: Boolean) {
        fun granted(permission: String) = checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
        val needed = StartAsks.permissions(
            Build.VERSION.SDK_INT, card, granted(StartAsks.NOTIFICATIONS), granted(StartAsks.FINE_LOCATION), nameKnown,
            podVoice = MicrophoneAsk.podVoiceWantedBy { SettingsStore.open(this).load() }, microphoneGranted = granted(StartAsks.MICROPHONE),
            phoneCalls = PhoneAsk.wantedBy(card) { SettingsStore.open(this).load() }, phoneGranted = StartAsks.PHONE.all(::granted),
            podNearby = PodNearbyAsk.toAsk(PodNearbyAsk.wantedBy(card) { SettingsStore.open(this).load() }, Build.VERSION.SDK_INT, ::granted),
        )
        // The rider may have left the app (Home) while the pairing was being read: Android's questions have no screen to show on then, but what the rider tapped still holds.
        val asks = StartAsks.askable(needed, lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED))
        startingCard = card
        if (card) RideDiagnostics.log("ui", "the rider switched the card mode on")
        // Nothing to ask (all allowed or not needed): a later refusal opens the app's page once again.
        if (needed.none { it !in StartAsks.PHONE }) SettingsStore.open(this).startAppPageForget()
        if (needed.isNotEmpty() && asks.isEmpty()) {
            RideDiagnostics.log("ui", "Ligar ran with REau off screen: Android's ${needed.size} question(s) were left out, the projection starts without them")
        }
        if (asks.isNotEmpty()) {
            askedStartAtMs = com.reau.app.util.MonotonicClock.nowMs()
            askBeforeStart.launch(asks.toTypedArray())
        } else {
            begin(card)
        }
    }

    /** Starts the service. Android 12+ may refuse a foreground service started by an app that has just left the screen: it is told in the log, never thrown at the rider. */
    private fun begin(card: Boolean) {
        runCatching { if (card) ProjectionService.startCard(this) else ProjectionService.start(this) }
            .onFailure { RideDiagnostics.warn("ui", "the projection could not be started: ${com.reau.app.util.FailureText.of(it)}") }
    }

}

/** The pairing as the settings screen shows it. */
private fun DashPairing.toUi() = PairingUi(ssid = ssid, ssidPrefix = ssidPrefix, password = password)

/** The ride log and the logcat copy switched on or off from the screen. */
private fun switchRideLog(on: Boolean) {
    if (on) {
        RideDiagnostics.switchOn("the rider switched the log on")
        com.reau.app.data.OwnLogcat.resume()
    } else {
        com.reau.app.data.OwnLogcat.pause()
        RideDiagnostics.switchOff("the rider switched it off")
    }
}

/** Ajustes' delete buttons: off the main thread, then how much went, for the screen's Snackbar. */
private fun deleteLogs(activity: MainActivity, withRecordings: Boolean, done: (files: Int, kb: Long) -> Unit) {
    thread(name = "delete-logs") {
        val cleared = com.reau.app.data.LogsCleanup.run(activity, withRecordings)
        activity.runOnUiThread { done(cleared.files, cleared.bytes / KB) }
    }
}

private const val KB = 1024

/** How often the screens' theme asks the sun again. */

/** The dash's name and password as the rider typed them; the pairing now. */
internal fun savePairing(pairingStore: DashPairing, typed: PairingUi): PairingUi {
    // Only what changed: each write is a round of the Keystore on this thread, and this runs at every letter typed in the name.
    if (typed.ssidPrefix != pairingStore.ssidPrefix) pairingStore.ssidPrefix = typed.ssidPrefix
    if (typed.password != pairingStore.password) pairingStore.password = typed.password
    // On a clean install the whole name may be typed when REau cannot see the Wi-Fi list.
    if (typed.ssid != pairingStore.ssid) pairingStore.ssid = typed.ssid
    return typed
}

/** The credits page's tap: the project's address to the clipboard (REau opens no browser). */
private fun copyAddress(context: android.content.Context, url: String) {
    val clipboard = context.getSystemService(android.content.ClipboardManager::class.java) ?: return
    clipboard.setPrimaryClip(android.content.ClipData.newPlainText("REau", url))
}

/** The rider forgot the dash: the pairing goes, and the bike Wi-Fi suggestion with it (off the main thread). */
private fun forgetDash(context: android.content.Context, pairingStore: DashPairing): DashPairing {
    RideDiagnostics.log("ui", "the rider forgot the dash")
    BikeLinks.of(context).forgets(com.reau.app.settings.PanelType.DASH)
    val name = pairingStore.ssid
    pairingStore.forget()
    // What that dash said (its identity among it) goes too, that motorcycle's alone: it is not the next dash's.
    com.reau.app.bikes.BikeWatch.forgetDash(context, name)
    DashWifiSuggestions.syncSoon(context)
    return pairingStore
}

private val forgetScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Default)

/** The wallpaper picture's copy and its decoding: the app's own scope, for a screen turned (the activity made again) in the middle of it must not cancel the copy of the photo. */
private val wallpaperScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO)

/** How long "Esquecer o painel" waits for the projection it switched off to stop before it clears the pairing anyway. */
private const val FORGET_WAIT_STOP_MS = 5_000L

/** What only the main screen's cards need: the notices, the "What's new" and update cards and the first steps. */
private data class HomeUi(
    val systemClosedAt: Long?,
    val keepAliveDue: Boolean,
    val wallpaperProblem: com.reau.app.card.WallpaperProblem?,
    val firstStepsShown: Boolean,
    val whatsNew: com.reau.app.ui.WhatsNewState,
    val updateCard: com.reau.app.update.UpdateCardInfo?,
    val dismissUpdate: () -> Unit,
    val onDismissFirstSteps: () -> Unit,
)

@androidx.compose.runtime.Composable
internal fun SettingsPageFromSettings(
    activity: MainActivity,
    page: SettingsPage,
    rows: List<com.reau.app.settings.AppPermissions.Row>,
    locationAllowed: Boolean,
    functions: com.reau.app.settings.AppPermissions.Functions,
    pod: Boolean,
    goTo: (SettingsPage) -> Unit,
    onBack: () -> Unit,
) {
    // The credits and the terms are opened from "O REau e os seus dados": back goes to it, not to the main screen.
    // The wallpaper's editor is opened from the wallpaper's screen: back goes to it.
    val back = when (page) {
        SettingsPage.CREDITS, SettingsPage.TERMS -> ({ goTo(SettingsPage.ABOUT_DATA) })
        SettingsPage.WALLPAPER_EDITOR -> ({ goTo(SettingsPage.WALLPAPER) })
        else -> onBack
    }
    BackHandler(onBack = back)
    when (page) {
        SettingsPage.ABOUT_DATA -> com.reau.app.ui.AboutDataScreen(
            onBack, onOpenCredits = { goTo(SettingsPage.CREDITS) }, onOpenTerms = { goTo(SettingsPage.TERMS) },
        )
        SettingsPage.HELP -> com.reau.app.ui.HelpScreen(onBack, pod)
        // The wallpaper's editor, full screen over the wallpaper's screen: leaving it (saved or not) goes back to it.
        SettingsPage.WALLPAPER_EDITOR -> com.reau.app.ui.WallpaperEditorScreen(
            onClose = back,
            onSaved = { reach ->
                back()
                android.widget.Toast.makeText(activity, com.reau.app.ui.WallpaperSavedText.of(reach), android.widget.Toast.LENGTH_LONG).show()
            },
        )
        SettingsPage.KEEP_ALIVE -> com.reau.app.ui.KeepAliveRoute(activity, back)
        SettingsPage.CREDITS -> com.reau.app.ui.CreditsScreen(back) { copyAddress(activity, it) }
        SettingsPage.TERMS -> com.reau.app.ui.TermsScreen(gate = false, onAccept = {}, onDecline = {}, onBack = back)
        SettingsPage.LOGS -> com.reau.app.ui.LogViewerScreen(RideDiagnostics.logDir(), onBack) {
            DiagnosticsExport.shareFrom(activity, withRecordings = false)
        }
        else -> PermissionsPage(activity, rows, locationAllowed, functions, pod, goTo, onBack)
    }
}

@androidx.compose.runtime.Composable
private fun PermissionsPage(
    activity: MainActivity,
    rows: List<com.reau.app.settings.AppPermissions.Row>,
    locationAllowed: Boolean,
    functions: com.reau.app.settings.AppPermissions.Functions,
    pod: Boolean,
    goTo: (SettingsPage) -> Unit,
    onBack: () -> Unit,
) {
    com.reau.app.ui.PermissionsScreen(
        rows,
        com.reau.app.ui.PermissionsActions(
            onBack = onBack,
            onOpenAppSettings = { PermissionRows.openAppSettings(activity) },
            onAsk = { ask ->
                when (ask) {
                    is com.reau.app.settings.AppPermissions.Ask.Runtime -> activity.askRuntime(ask.permissions)
                    com.reau.app.settings.AppPermissions.Ask.Battery -> com.reau.app.ui.BatteryWatch.askExemption(activity)
                }
            },
            onAskAll = activity.askRuntime,
            onOpenKeepAlive = { goTo(SettingsPage.KEEP_ALIVE) },
        ),
        locationAllowed = locationAllowed,
        functions = functions,
        pod = pod,
    )
}

/** The permissions page's rows as Android has them now, and Android's page of REau's own permissions. */
private object PermissionRows {
    fun read(context: android.content.Context): List<com.reau.app.settings.AppPermissions.Row> {
        val requested = runCatching {
            context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS).requestedPermissions.orEmpty().toList()
        }.getOrDefault(emptyList())
        val power = context.getSystemService(android.os.PowerManager::class.java)
        val granted = { name: String -> context.checkSelfPermission(name) == PackageManager.PERMISSION_GRANTED }
        val rows = com.reau.app.settings.AppPermissions.rows(
            requested = requested,
            granted = granted,
            batteryExempt = runCatching { power?.isIgnoringBatteryOptimizations(context.packageName) == true }.getOrDefault(false),
            // The Tripper Pod's Bluetooth rows only with the Pod chosen as the panel (every build has them in its manifest); the Dash's rider never sees them.
            podOn = runCatching { SettingsStore.open(context).load().tripperPodInUse() }.getOrDefault(false),
            sdk = Build.VERSION.SDK_INT,
        )
        // Android Auto's microphone through a headset: from Android 17 it needs one of them, with the Dash too.
        val connected = com.reau.app.phone.HelmetMic.readTypes(context).let { (inputs, calls) -> com.reau.app.phone.HelmetMic.needsLink(inputs, calls) }
        val book = headsetBook(context)
        val headset = book.seen(connected)
        headsetDismissed = book.dismissed
        return com.reau.app.settings.HeadsetPermission.addTo(rows, granted, Build.VERSION.SDK_INT, headset, headsetDismissed)
    }

    /** The rider dismissed the notice of the headset's permission ([com.reau.app.settings.HeadsetPermission]). */
    var headsetDismissed by mutableStateOf(false)
        private set

    fun headsetNotice(rows: List<com.reau.app.settings.AppPermissions.Row>, voiceOn: Boolean) =
        com.reau.app.settings.HeadsetPermission.noticeDue(rows, voiceOn, headsetDismissed)

    fun dismissHeadset(context: android.content.Context): List<com.reau.app.settings.AppPermissions.Row> {
        RideDiagnostics.log("ui", "the rider dismissed the notice of the headset's permission")
        headsetBook(context).dismiss()
        headsetDismissed = true
        // Read again at once: the row is now optional, and "Falta N" no longer counts it.
        return read(context)
    }

    private fun headsetBook(context: android.content.Context) =
        com.reau.app.settings.HeadsetBook(context.getSharedPreferences(com.reau.app.settings.HeadsetBook.PREFS, android.content.Context.MODE_PRIVATE))

    fun openAppSettings(context: android.content.Context) {
        val uri = android.net.Uri.fromParts("package", context.packageName, null)
        runCatching {
            context.startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }
}

/** The Android Auto screen with the touch, the mask and the fit (which lives there now) of the settings. */
@androidx.compose.runtime.Composable
internal fun AndroidAutoFromSettings(settings: REauSettings, save: (REauSettings) -> Unit, store: SettingsStore, pod: Boolean, onBack: () -> Unit) {
    // The Tripper Pod's screen is its own: Android Auto's picture to the phone's edges with a thin bar, nothing of the dash's mask, fit or overlays.
    if (pod) return com.reau.app.ui.PodAndroidAutoScreen(onBack, settings.podOrientation, settings.noDashStopMinutes)
    // The screen whose crop is shown: the mask shows its fit, the fit opens on its tab
    val screen = com.reau.app.aa.AaScreens.watch.crop.collectAsStateWithLifecycle().value
    // The fit assistant opens by itself only on a phone that never saved a fit; asked once, as the screen opens.
    val assistantPending = remember { store.fitAssistantPending() }
    // The Tripper Pod mode shows the whole upright frame and nothing of the dash's cut: no mask, no fit and its assistant,
    // no text laid over the picture, and no finger yet.
    val dash = com.reau.app.ui.AaScreenTools.dashTools(settings.tripperPodInUse())
    AndroidAutoScreen(
        onBack = onBack, touch = com.reau.app.ui.AaScreenTools.touch(settings.phoneTouch, dash),
        mask = if (dash) maskOf(settings, save, screen) else null,
        fit = if (dash) com.reau.app.ui.AaScreenFit(
            settings, screen, com.reau.app.ui.FitAssistantAsk(assistantPending, store::fitAssistantSeen), save,
        ) else null,
        stats = if (dash) settings.overlay else null,
        button = if (dash) settings.buttonLook else null,
    )
}

/** The dash's mask on the Android Auto screen follows its switch and the fit saved in the settings. */
private fun maskOf(settings: REauSettings, save: (REauSettings) -> Unit, screen: com.reau.app.aa.AaScreen) =
    AaScreenMask(settings.dashMask, settings.mappingFor(screen), com.reau.app.aa.AaVideo.WIDTH, com.reau.app.aa.AaVideo.HEIGHT, settings.frameSize) {
        save(settings.copy(dashMask = it))
    }
